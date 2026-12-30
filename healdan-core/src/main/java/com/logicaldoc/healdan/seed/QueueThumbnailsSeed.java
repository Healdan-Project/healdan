// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.healdan.preview.FileThumbnails;

/**
 * Queues the current file version of every existing PDF and picture for its
 * thumbnail, as {@link QueueOfficePreviewsSeed} does the Office files for
 * their previews. Nothing made one between the Classic Interface's removal and
 * this step (issue #462). One that has a thumbnail already gets it made again,
 * as the database can't say which do.
 */
@Component
public class QueueThumbnailsSeed implements SeedStep {

	private final JdbcTemplate jdbc;

	@Autowired
	public QueueThumbnailsSeed(DataSource dataSource) {
		this.jdbc = new JdbcTemplate(dataSource);
	}

	@Override
	public String name() {
		return "queue-thumbnails";
	}

	@Override
	public void run() {
		QueueOfficePreviewsSeed.queue(jdbc, FileThumbnails.extensions());
	}
}
