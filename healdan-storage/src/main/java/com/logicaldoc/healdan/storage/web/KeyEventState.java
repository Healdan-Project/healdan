// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.storage.web;

import java.util.Date;

import com.logicaldoc.healdan.storage.StorageEvent;

/**
 * One showing or entering of a storage backend's recovery key, as {@link StorageAdmin#keyEvents} answers it
 * (question 8)
 */
final class KeyEventState {

	private long backendId;

	/** {@link StorageEvent#KEY_SHOWN} or {@link StorageEvent#KEY_ENTERED} */
	private String event;

	private Date date;

	private long userId;

	/** The administrator's username, as it was then */
	private String userName;

	long getBackendId() {
		return backendId;
	}

	void setBackendId(long backendId) {
		this.backendId = backendId;
	}

	String getEvent() {
		return event;
	}

	void setEvent(String event) {
		this.event = event;
	}

	Date getDate() {
		return date;
	}

	void setDate(Date date) {
		this.date = date;
	}

	long getUserId() {
		return userId;
	}

	void setUserId(long userId) {
		this.userId = userId;
	}

	String getUserName() {
		return userName;
	}

	void setUserName(String userName) {
		this.userName = userName;
	}
}
