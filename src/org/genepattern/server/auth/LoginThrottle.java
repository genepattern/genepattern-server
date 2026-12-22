/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/

package org.genepattern.server.auth;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slows password guessing against one account. After {@link #FREE_FAILURES} failed sign-ins in a
 * row, the account refuses passwords for a while: 1 minute, then doubling with each further failure,
 * up to 15 minutes. A successful sign-in clears the count, and a count is forgotten after an hour
 * without failures. The lock is short on purpose, so that a stranger can't keep a user out for long.
 * Kept in memory only: a restart clears it.
 */
public final class LoginThrottle {
    public static final int FREE_FAILURES = 5;
    static final long FIRST_LOCK_MS = 60L * 1000L;
    static final long MAX_LOCK_MS = 15L * 60L * 1000L;
    static final long FORGET_AFTER_MS = 60L * 60L * 1000L;
    private static final int MAX_ENTRIES = 100000;

    private static final LoginThrottle INSTANCE = new LoginThrottle();

    public static LoginThrottle instance() {
        return INSTANCE;
    }

    private static final class Entry {
        int failures;
        long lastFailure;
        long lockedUntil;
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<String, Entry>();

    LoginThrottle() {
    }

    private static String key(final String username) {
        return username == null ? "" : username.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** Milliseconds until the account takes passwords again; 0 if it does now. */
    public long lockedForMillis(final String username, final long now) {
        final Entry e = entries.get(key(username));
        if (e == null) {
            return 0L;
        }
        synchronized (e) {
            return Math.max(0L, e.lockedUntil - now);
        }
    }

    public void recordFailure(final String username, final long now) {
        if (entries.size() > MAX_ENTRIES) {
            prune(now);
        }
        final String k = key(username);
        Entry e = entries.get(k);
        if (e == null) {
            final Entry created = new Entry();
            e = ((ConcurrentHashMap<String, Entry>) entries).putIfAbsent(k, created);
            if (e == null) {
                e = created;
            }
        }
        synchronized (e) {
            if (now - e.lastFailure > FORGET_AFTER_MS) {
                e.failures = 0;
            }
            e.failures++;
            e.lastFailure = now;
            if (e.failures > FREE_FAILURES) {
                final int extra = Math.min(e.failures - FREE_FAILURES - 1, 10);
                e.lockedUntil = now + Math.min(MAX_LOCK_MS, FIRST_LOCK_MS << extra);
            }
        }
    }

    public void recordSuccess(final String username) {
        entries.remove(key(username));
    }

    private void prune(final long now) {
        for (final Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator(); it.hasNext();) {
            final Entry e = it.next().getValue();
            synchronized (e) {
                if (now - e.lastFailure > FORGET_AFTER_MS && e.lockedUntil < now) {
                    it.remove();
                }
            }
        }
    }
}
