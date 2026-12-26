// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * How a secret key is stored: a session's ({@link Session}), an API key's
 * ({@code ApiKey}) and the name of an API key's failure counter
 * ({@link HealdanThrottle}).
 * <p>
 * Upstream hashes these with {@code PasswordEncoder} since 9.3.2, as it does
 * passwords. That hash is salted and slow by design, so a key can only be found
 * by trying each stored one in turn: a request with any {@code X-API-KEY}
 * header, signed out or not, would cost a slow hash for every session that has
 * a key. A key is long and random, so it can't be guessed from a fast hash as a
 * password can, and Healdan keeps the one upstream used before.
 */
public final class HealdanKeys {

    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    private HealdanKeys() {
    }

    /**
     * @param key a key in readable form
     *
     * @return its SHA-256, as 64 upper-case hexadecimal digits
     */
    public static String hash(String key) {
        try {
            return HEX.formatHex(
                    MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // Every Java has it
            throw new IllegalStateException(e);
        }
    }
}
