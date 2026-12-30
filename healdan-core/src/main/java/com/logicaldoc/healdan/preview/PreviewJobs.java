// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.preview;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.util.spring.Context;

/**
 * The queue of file versions waiting for their PDF conversion (spec section 7.1),
 * or, for a PDF or a picture, for their thumbnail ({@link FileThumbnails}),
 * kept in {@code hd_preview_job}. It works through a {@code JdbcTemplate} on
 * the shared {@code DataSource}, which joins a Spring or Hibernate
 * transaction that is open on the calling thread. So the listener's insert
 * can join the transaction of the document that queues it, and commit or roll
 * back with it, or run on its own when there is none. The worker copes with
 * both: a job whose document it can't see yet, or never will, fails as
 * "document not found" and is retried like any other failure.
 * <p>
 * After a failure the next try comes 1 minute, then 10 minutes, then 1 hour
 * later; after the fourth failure a job is never tried again (spec section 7.2),
 * unless it timed out and the timeout is raised, or its file is replaced.
 */
@Component
public class PreviewJobs {

	/** Failed tries after which a job is given up on */
	public static final int MAX_ATTEMPTS = 4;

	/** Longest stored error message */
	private static final int MAX_ERROR = 4000;

	/** The wait before the next try, by the number of failures so far */
	private static final Duration[] BACKOFF = { Duration.ofMinutes(1), Duration.ofMinutes(10), Duration.ofHours(1) };

	private static final String COLUMNS = "hd_docid, hd_fileversion, hd_attempts, hd_lasterror, hd_created";

	/**
	 * Whether a job makes a thumbnail alone ({@link FileThumbnails#isMadeFrom}), by the file name the worker goes by:
	 * the version's, or the document's while the version has no row yet. False when there is neither.
	 */
	private static final String THUMBNAIL_ONLY = """
			coalesce(lower(substring(coalesce(
			    (select v.ld_filename from ld_version v
			      where v.ld_documentid = hd_docid and v.ld_fileversion = hd_fileversion and v.ld_deleted = 0
			      order by v.ld_date limit 1),
			    (select d.ld_filename from ld_document d where d.ld_id = hd_docid)) from '\\.([^.]*)$')) in (%s), false)"""
			.formatted(FileThumbnails.extensions().stream().sorted().map(e -> "'" + e + "'")
					.collect(Collectors.joining(",")));

	private final JdbcTemplate jdbc;

	@Autowired
	public PreviewJobs(DataSource dataSource) {
		this.jdbc = new JdbcTemplate(dataSource);
	}

	/**
	 * @return the bean
	 */
	public static PreviewJobs get() {
		return Context.get(PreviewJobs.class);
	}

	/**
	 * Queues a file version, due at once. A job already queued stays as it is:
	 * the insert does nothing on a duplicate key, so a transaction it joins goes on.
	 *
	 * @param docId the document
	 * @param fileVersion the file version
	 * @param now the current time
	 */
	public void add(long docId, String fileVersion, Instant now) {
		jdbc.update(
				"insert into hd_preview_job (hd_docid, hd_fileversion, hd_attempts, hd_nexttry, hd_created) values (?, ?, 0, ?, ?) "
						+ "on conflict (hd_docid, hd_fileversion) do nothing",
				docId, fileVersion, Timestamp.from(now), Timestamp.from(now));
	}

	/**
	 * Queues a file version whose content has changed, due at once. A job
	 * already queued starts over: its failures were about the old content.
	 *
	 * @param docId the document
	 * @param fileVersion the file version
	 * @param now the current time
	 */
	public void requeue(long docId, String fileVersion, Instant now) {
		int updated = jdbc.update(
				"update hd_preview_job set hd_attempts = 0, hd_nexttry = ?, hd_lasterror = null, hd_created = ? where hd_docid = ? and hd_fileversion = ?",
				Timestamp.from(now), Timestamp.from(now), docId, fileVersion);
		if (updated == 0)
			add(docId, fileVersion, now);
	}

	/**
	 * Gives one more try to each given-up job whose last try timed out under a
	 * shorter timeout than {@code timeout}: an admin raised it so that they
	 * convert.
	 *
	 * @param timeout the timeout now in force, in seconds
	 * @param now the current time
	 * @return how many jobs were given a try
	 */
	public int retryTimedOut(int timeout, Instant now) {
		List<PreviewJob> givenUp = jdbc.query("select " + COLUMNS
				+ " from hd_preview_job where hd_attempts >= ? and hd_lasterror like '%timed out%'", (rs, i) -> job(rs),
				MAX_ATTEMPTS);
		int retried = 0;
		for (PreviewJob job : givenUp)
			if (!job.timesOutAt(timeout))
				retried += jdbc.update(
						"update hd_preview_job set hd_attempts = ?, hd_nexttry = ? where hd_docid = ? and hd_fileversion = ?",
						MAX_ATTEMPTS - 1, Timestamp.from(now), job.docId(), job.fileVersion());
		return retried;
	}

	/**
	 * @param now the current time
	 * @param limit the most jobs to return
	 * @return the jobs that may be tried now, newest first, so that a new
	 *         upload's preview doesn't wait behind a backfill of thousands
	 */
	public List<PreviewJob> due(Instant now, int limit) {
		return jdbc.query("select " + COLUMNS
				+ " from hd_preview_job where hd_attempts < ? and hd_nexttry <= ? order by hd_created desc, hd_docid desc limit ?",
				(rs, i) -> job(rs), MAX_ATTEMPTS, Timestamp.from(now), limit);
	}

	/**
	 * @param now the current time
	 * @param limit the most jobs to return
	 * @param thumbnails true for the jobs that make a PDF's or a picture's thumbnail alone, false for all the others
	 * @return the jobs of that kind that may be tried now, newest first
	 */
	public List<PreviewJob> due(Instant now, int limit, boolean thumbnails) {
		return jdbc.query("select " + COLUMNS + " from hd_preview_job where hd_attempts < ? and hd_nexttry <= ? and "
				+ THUMBNAIL_ONLY + " = ? order by hd_created desc, hd_docid desc limit ?", (rs, i) -> job(rs),
				MAX_ATTEMPTS, Timestamp.from(now), thumbnails, limit);
	}

	/**
	 * Removes a job the worker has read, unless its file was replaced since:
	 * {@link #requeue} has then started it over, for the new content.
	 *
	 * @param job the job, as it was read
	 */
	public void done(PreviewJob job) {
		jdbc.update("delete from hd_preview_job where hd_docid = ? and hd_fileversion = ? and hd_created = ?",
				job.docId(), job.fileVersion(), job.created());
	}

	/**
	 * Removes a job, whatever its state
	 *
	 * @param docId the document
	 * @param fileVersion the file version
	 */
	public void done(long docId, String fileVersion) {
		jdbc.update("delete from hd_preview_job where hd_docid = ? and hd_fileversion = ?", docId, fileVersion);
	}

	/**
	 * Records a failed try and schedules the next one
	 *
	 * @param docId the document
	 * @param fileVersion the file version
	 * @param error what went wrong, cut to 4000 characters
	 * @param now the current time
	 */
	public void failed(long docId, String fileVersion, String error, Instant now) {
		Optional<PreviewJob> job = find(docId, fileVersion);
		if (job.isEmpty())
			return;
		int attempts = job.get().attempts() + 1;
		Instant next = attempts <= BACKOFF.length ? now.plus(BACKOFF[attempts - 1]) : now;
		jdbc.update(
				"update hd_preview_job set hd_attempts = ?, hd_nexttry = ?, hd_lasterror = ? where hd_docid = ? and hd_fileversion = ?",
				attempts, Timestamp.from(next), truncate(error), docId, fileVersion);
	}

	private static String truncate(String error) {
		return error != null && error.length() > MAX_ERROR ? error.substring(0, MAX_ERROR) : error;
	}

	/**
	 * Puts a job off without counting a failed try, for a failure that says
	 * nothing about the file, such as LibreOffice missing
	 *
	 * @param docId the document
	 * @param fileVersion the file version
	 * @param error what went wrong, cut to 4000 characters
	 * @param nextTry when to try again
	 */
	public void postpone(long docId, String fileVersion, String error, Instant nextTry) {
		jdbc.update("update hd_preview_job set hd_nexttry = ?, hd_lasterror = ? where hd_docid = ? and hd_fileversion = ?",
				Timestamp.from(nextTry), truncate(error), docId, fileVersion);
	}

	/**
	 * @return how many jobs wait for a try, those backing off after a failure included
	 */
	public long countWaiting() {
		return jdbc.queryForObject("select count(*) from hd_preview_job where hd_attempts < ?", Long.class,
				MAX_ATTEMPTS);
	}

	/**
	 * @return how many jobs were given up on after their last try, until their file is replaced or, for a timeout,
	 *         the timeout is raised
	 */
	public long countGivenUp() {
		return jdbc.queryForObject("select count(*) from hd_preview_job where hd_attempts >= ?", Long.class,
				MAX_ATTEMPTS);
	}

	/**
	 * How many of a matter's previews were given up on, as {@link #countGivenUp()} counts them, narrowed to the jobs
	 * of the live documents (not deleted, not shortcuts) stamped with the matter's client and matter numbers (the
	 * Admin app's matter page, spec section 8.3).
	 *
	 * @param clientNumber the client's number
	 * @param matterNumber the matter's number
	 * @return how many jobs were given up on
	 */
	public long countGivenUpIn(long clientNumber, long matterNumber) {
		return jdbc.queryForObject("""
				select count(*)
				  from hd_preview_job j
				  join ld_document d on d.ld_id = j.hd_docid and d.ld_deleted = 0 and d.ld_docref is null
				  join ld_document_ext c on c.ld_docid = d.ld_id and c.ld_name = ? and c.ld_stringvalue = ?
				  join ld_document_ext m on m.ld_docid = d.ld_id and m.ld_name = ? and m.ld_stringvalue = ?
				 where j.hd_attempts >= ?""", Long.class, HealdanConstants.ATTR_CLIENT, Long.toString(clientNumber),
				HealdanConstants.ATTR_MATTER, Long.toString(matterNumber), MAX_ATTEMPTS);
	}

	/**
	 * @param docId the document
	 * @param fileVersion the file version
	 * @return the job, if queued
	 */
	public Optional<PreviewJob> find(long docId, String fileVersion) {
		return jdbc.query("select " + COLUMNS + " from hd_preview_job where hd_docid = ? and hd_fileversion = ?",
				(rs, i) -> job(rs), docId, fileVersion).stream().findFirst();
	}

	private static PreviewJob job(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new PreviewJob(rs.getLong("hd_docid"), rs.getString("hd_fileversion"), rs.getInt("hd_attempts"),
				rs.getString("hd_lasterror"), rs.getObject("hd_created", LocalDateTime.class));
	}
}
