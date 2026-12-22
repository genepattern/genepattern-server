/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/

package org.genepattern.server.auth;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-use links for setting a new password. A token is 32 random bytes, valid for an hour, and
 * only its SHA-256 is kept. Asking again replaces the user's earlier token. A user gets at most one
 * new token every two minutes, so the form can't be used to flood their mailbox. Kept in memory only:
 * a restart cancels outstanding links, which just means asking again.
 */
public final class PasswordResetTokens {
    static final long VALID_MS = 60L * 60L * 1000L;
    static final long MIN_INTERVAL_MS = 2L * 60L * 1000L;
    private static final int MAX_ENTRIES = 10000;

    private static final PasswordResetTokens INSTANCE = new PasswordResetTokens();

    public static PasswordResetTokens instance() {
        return INSTANCE;
    }

    private static final class Entry {
        final String userId;
        final long created;
        Entry(final String userId, final long created) {
            this.userId = userId;
            this.created = created;
        }
    }

    private final SecureRandom random = new SecureRandom();
    /** SHA-256 of the token (hex) -> entry */
    private final Map<String, Entry> byHash = new ConcurrentHashMap<String, Entry>();
    /** user id -> SHA-256 of that user's current token */
    private final Map<String, String> byUser = new ConcurrentHashMap<String, String>();

    PasswordResetTokens() {
    }

    /** A new token for the user, or null if one was issued less than two minutes ago. */
    public synchronized String create(final String userId, final long now) {
        prune(now);
        final String oldHash = byUser.get(userId);
        if (oldHash != null) {
            final Entry old = byHash.get(oldHash);
            if (old != null && now - old.created < MIN_INTERVAL_MS) {
                return null;
            }
            byHash.remove(oldHash);
        }
        if (byHash.size() >= MAX_ENTRIES) {
            return null;
        }
        final byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        final String token = toHex(bytes);
        final String hash = sha256(token);
        byHash.put(hash, new Entry(userId, now));
        byUser.put(userId, hash);
        return token;
    }

    /** The user the token is for, if it is valid; null otherwise. Doesn't use it up. */
    public String peek(final String token, final long now) {
        if (token == null || !token.matches("[0-9a-f]{64}")) {
            return null;
        }
        final Entry e = byHash.get(sha256(token));
        if (e == null || now - e.created > VALID_MS) {
            return null;
        }
        return e.userId;
    }

    /** The user the token is for, using it up; null if it isn't valid. */
    public synchronized String consume(final String token, final long now) {
        final String userId = peek(token, now);
        if (userId != null) {
            final String hash = sha256(token);
            byHash.remove(hash);
            if (hash.equals(byUser.get(userId))) {
                byUser.remove(userId);
            }
        }
        return userId;
    }

    private void prune(final long now) {
        for (final Iterator<Map.Entry<String, Entry>> it = byHash.entrySet().iterator(); it.hasNext();) {
            final Map.Entry<String, Entry> e = it.next();
            if (now - e.getValue().created > VALID_MS) {
                it.remove();
                if (e.getKey().equals(byUser.get(e.getValue().userId))) {
                    byUser.remove(e.getValue().userId);
                }
            }
        }
    }

    private static String sha256(final String s) {
        try {
            return toHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes("US-ASCII")));
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String toHex(final byte[] bytes) {
        final StringBuilder b = new StringBuilder(bytes.length * 2);
        for (final byte x : bytes) {
            b.append(Character.forDigit((x >> 4) & 0xf, 16)).append(Character.forDigit(x & 0xf, 16));
        }
        return b.toString();
    }
}
