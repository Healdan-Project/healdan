// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.preview;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;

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
			builder.buildThumbnail(null, document, fileVersion, drawn, dest, size, quality);
			Store.get().store(dest, thumbnail);
		} finally {
			FileUtils.deleteQuietly(work);
		}
	}
}
