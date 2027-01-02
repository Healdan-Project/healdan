// SPDX-FileCopyrightText: 2027 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

import org.apache.commons.lang3.StringUtils;

import com.logicaldoc.core.security.user.User;

/**
 * Whether an account has an email address that an alert can go to:
 * {@link Session}'s and {@link LoginThrottle}'s, and {@code healdan-core}'s and
 * {@code healdan-storage}'s. The one LogicalDOC ships {@code admin} with
 * doesn't count: it's at a real domain outside the firm, so an alert sent there
 * tells a stranger, and nobody at the firm.
 * <p>
 * Healdan addition: lives in its own file so upstream merges don't touch it.
 */
public final class HealdanAddresses {

    /** The address {@code logicaldoc-core.sql} gives {@code admin} */
    public static final String SHIPPED = "admin@admin.net";

    private HealdanAddresses() {
    }

    /**
     * @param user the account an alert is for
     *
     * @return true if it has no address, or still the shipped one
     */
    public static boolean hasNone(User user) {
        String address = StringUtils.trimToEmpty(user.getEmail());
        return StringUtils.isBlank(address) || SHIPPED.equalsIgnoreCase(address);
    }
}
