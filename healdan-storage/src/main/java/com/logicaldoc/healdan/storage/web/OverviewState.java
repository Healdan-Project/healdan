// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.storage.web;

import com.logicaldoc.healdan.admin.storage.StorageRecords.StoreBackendInfo;

/**
 * What {@link StorageAdmin#overview} answers: the backends, the Stores, the files with no Store, and the settings,
 * which {@code StorageAdministrationImpl} turns into the Admin app's records
 */
final class OverviewState {

	/** Whether CE keeps its files through Healdan's storage backends */
	private boolean on;

	/** The backends, Original first */
	private BackendState[] backends = new BackendState[0];

	/** The Stores, by name */
	private StoreBackendInfo[] stores = new StoreBackendInfo[0];

	/** How many files with no Store wait to move, as a document saved before it had a folder */
	private long otherWaiting;

	/** Their size in bytes */
	private long otherWaitingSize;

	/** How many files with no Store the mover gave up on */
	private long otherStuck;

	/** The holding period, in days */
	private int holdDays;

	/** The read cache's size, in GB */
	private int cacheGb;

	/** How many files move at once */
	private int transfers;

	boolean isOn() {
		return on;
	}

	void setOn(boolean on) {
		this.on = on;
	}

	BackendState[] getBackends() {
		return backends;
	}

	void setBackends(BackendState[] backends) {
		this.backends = backends;
	}

	StoreBackendInfo[] getStores() {
		return stores;
	}

	void setStores(StoreBackendInfo[] stores) {
		this.stores = stores;
	}

	long getOtherWaiting() {
		return otherWaiting;
	}

	void setOtherWaiting(long otherWaiting) {
		this.otherWaiting = otherWaiting;
	}

	long getOtherWaitingSize() {
		return otherWaitingSize;
	}

	void setOtherWaitingSize(long otherWaitingSize) {
		this.otherWaitingSize = otherWaitingSize;
	}

	long getOtherStuck() {
		return otherStuck;
	}

	void setOtherStuck(long otherStuck) {
		this.otherStuck = otherStuck;
	}

	int getHoldDays() {
		return holdDays;
	}

	void setHoldDays(int holdDays) {
		this.holdDays = holdDays;
	}

	int getCacheGb() {
		return cacheGb;
	}

	void setCacheGb(int cacheGb) {
		this.cacheGb = cacheGb;
	}

	int getTransfers() {
		return transfers;
	}

	void setTransfers(int transfers) {
		this.transfers = transfers;
	}
}
