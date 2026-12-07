// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * The answer to {@code GET /v1/zip/plan}: what {@code GET /v1/zip} would put
 * in the archive (user app gaps spec section 8.2).
 *
 * @param name the archive's name: the folder's, for one folder alone, else
 *        {@code Documents.zip}
 * @param documents how many documents go in
 * @param bytes the size of their files, as recorded
 * @param leftOut how many things are left out: documents the caller can't
 *        read or download or that are protected by a password, folders the
 *        caller can't read, search folders, folder aliases and shortcuts;
 *        what is inside a folder left out isn't counted
 */
public record ZipPlanView(String name, int documents, long bytes, int leftOut) {
}
