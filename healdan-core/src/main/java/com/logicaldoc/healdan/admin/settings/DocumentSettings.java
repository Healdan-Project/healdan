// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import java.util.List;

/**
 * Settings &gt; Documents' values (Admin app Stage 2 spec section 7.5), as {@link DocumentSettingsService} reads and
 * saves them; each field's name is the one a refusal and the record use.
 *
 * @param largestFileMb the largest file an upload takes, in MB, at least 1 ({@code default.upload.maxsize})
 * @param refusedTypes the extensions an upload refuses, in lower case, without dots
 *        ({@code default.upload.disallow}, comma-separated)
 * @param previewLargestMb the largest Office file to preview, in MB, 0 for no limit
 *        ({@code default.gui.preview.maxfilesize})
 * @param copyMaxDocuments Copy To's limit in documents, at least 1 ({@code hd_setting} {@code copy.maxDocuments})
 * @param zipMaxDocuments Download as ZIP's limit in documents, at least 1 ({@code zip.maxDocuments})
 * @param zipMaxBytes Download as ZIP's limit in bytes of files, at least 1 ({@code zip.maxBytes})
 * @param removedDays how many days removed items can still be restored, 1 to 365 ({@code trash.removedDays})
 */
public record DocumentSettings(int largestFileMb, List<String> refusedTypes, int previewLargestMb,
		int copyMaxDocuments, int zipMaxDocuments, long zipMaxBytes, int removedDays) {
}
