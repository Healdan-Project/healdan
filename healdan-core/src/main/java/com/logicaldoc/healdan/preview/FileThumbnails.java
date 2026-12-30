// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.preview;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.thumbnail.ThumbnailBuilder;
import com.logicaldoc.core.document.thumbnail.ThumbnailManager;
import com.logicaldoc.core.security.TenantDAO;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * Makes the thumbnails of PDFs and pictures from the file itself, with CE's
 * builders (Poppler and ImageMagick). CE made them the first time its
 * {@code /thumbnail} was asked for one, which went with the Classic Interface
 * (issue #462), so {@link PreviewWorker} makes them as files are filed. An
 * Office file's comes from its PDF conversion ({@link OfficeThumbnailBuilder}).
 * <p>
 * It doesn't go through CE's {@code ThumbnailManager.createTumbnail}, which
 * logs a failure and returns, so that the worker couldn't tell a storage
 * outage from a thumbnail made, and which picks the builder by the current
 * file's type, not the version's.
 */
public final class FileThumbnails {

	private static final String PDF = "pdf";

	/**
	 * PDF, and the pictures CE has a builder for, except HEIC: the image's
	 * ImageMagick has no decoder for the ones phones take
	 */
	private static final Set<String> EXTENSIONS = Set.of(PDF, "jpg", "jpeg", "jfif", "webp", "gif", "png", "bmp",
			"tif", "tiff", "psd");

	/** Less free space than this in the temporary folder, and a failed drawing is put down to the full disk */
	private static final long MIN_SPACE = 50L * 1024 * 1024;

	private static final String DISK_FULL = "No space left on device";

	/**
	 * What the messages of a fault of the server hold: the system's for a full disk and a program that can't be run,
	 * CE's {@code Exec}'s for one that allowed-commands.txt lacks, and {@code PopplerConverter}'s for one not set
	 */
	private static final List<String> SERVER_FAULTS = List.of(DISK_FULL, "Cannot run program",
			"Add it to allowed-commands.txt", "is not configured");

	private FileThumbnails() {
	}

	/** @return the extensions of the files whose thumbnail is made from the file itself, in lower case */
	public static Set<String> extensions() {
		return EXTENSIONS;
	}

	/**
	 * @param fileName the file name
	 * @return true for a PDF or a picture, whose thumbnail is made from the file itself
	 */
	public static boolean isMadeFrom(String fileName) {
		return EXTENSIONS.contains(extensionOf(fileName));
	}

	private static String extensionOf(String fileName) {
		return fileName == null ? "" : FilenameUtils.getExtension(fileName).toLowerCase(Locale.ROOT);
	}

	/**
	 * @param failure why {@link #make} failed
	 * @return true if the server is at fault, not the file, so that no other thumbnail can be made either: the disk is
	 *         full, or a program is missing or not allowed
	 */
	static boolean isServersFault(Throwable failure) {
		return ExceptionUtils.getThrowableList(failure).stream().map(Throwable::getMessage)
				.anyMatch(message -> message != null && SERVER_FAULTS.stream().anyMatch(message::contains));
	}

	/**
	 * Makes a file version's thumbnail and stores it where CE does, over any
	 * that's there.
	 *
	 * @param document the document
	 * @param fileVersion the file version
	 * @param fileName the name of that version's file
	 * @throws IOException if the file can't be read or drawn, or the thumbnail can't be stored
	 */
	static void make(Document document, String fileVersion, String fileName) throws Exception {
		String extension = extensionOf(fileName);
		ThumbnailBuilder builder = ThumbnailManager.get().getBuilder(extension);
		if (builder == null)
			throw new IOException("Nothing makes the thumbnail of a .%s file".formatted(extension));

		ContextProperties config = Context.get().getConfig();
		String tenant = TenantDAO.get().getTenantName(document.getTenantId());
		int size = config.getInt(tenant + ".gui.thumbnail.size", 200);
		int quality = config.getInt(tenant + ".gui.thumbnail.quality", 93);

		StoreResource file = StoreResource.builder().docId(document.getId()).fileVersion(fileVersion).build();
		StoreResource thumbnail = StoreResource.builder().docId(document.getId()).fileVersion(fileVersion)
				.suffixThumbnail().build();

		// A folder of its own, as ImageMagick and Poppler can leave files beside the one they're asked for
		File work = Files.createTempDirectory("thumbnail").toFile();
		try {
			File src = new File(work, "src." + extension);
			File dest = new File(work, "thumb.png");
			Store.get().writeToFile(file, src);
			// ImageMagick's [0] is the first page or frame: without it, every page of a scan is drawn
			File drawn = PDF.equals(extension) ? src : new File(src.getPath() + "[0]");
			try {
				builder.buildThumbnail(null, document, fileVersion, drawn, dest, size, quality);
			} catch (IOException e) {
				// The programs' own complaint isn't passed on: all that shows is an empty thumbnail
				if (work.getUsableSpace() < MIN_SPACE)
					throw new IOException(DISK_FULL, e);
				throw e;
			}
			Store.get().store(dest, thumbnail);
		} finally {
			FileUtils.deleteQuietly(work);
		}
	}
}
