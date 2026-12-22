package org.genepattern.server.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TestLoginThrottle {
    @Test
    public void locksAfterFreeFailuresAndDoubles() {
        final LoginThrottle t = new LoginThrottle();
        final long now = 1000000L;
        for (int i = 0; i < LoginThrottle.FREE_FAILURES; i++) {
            t.recordFailure("Ted", now);
        }
        assertEquals(0L, t.lockedForMillis("ted", now));
        t.recordFailure("ted", now);
        assertEquals(LoginThrottle.FIRST_LOCK_MS, t.lockedForMillis("TED", now));
        t.recordFailure("ted", now);
        assertEquals(2 * LoginThrottle.FIRST_LOCK_MS, t.lockedForMillis("ted", now));
        for (int i = 0; i < 20; i++) {
            t.recordFailure("ted", now);
        }
        assertEquals(LoginThrottle.MAX_LOCK_MS, t.lockedForMillis("ted", now));
        assertEquals(0L, t.lockedForMillis("ted", now + LoginThrottle.MAX_LOCK_MS));
        assertEquals(0L, t.lockedForMillis("someone_else", now));
    }

    @Test
    public void successClearsAndOldFailuresAreForgotten() {
        final LoginThrottle t = new LoginThrottle();
        for (int i = 0; i < 10; i++) {
            t.recordFailure("a", 0L);
        }
        assertTrue(t.lockedForMillis("a", 0L) > 0);
        t.recordSuccess("a");
        assertEquals(0L, t.lockedForMillis("a", 0L));

        for (int i = 0; i < LoginThrottle.FREE_FAILURES; i++) {
            t.recordFailure("b", 0L);
        }
        t.recordFailure("b", LoginThrottle.FORGET_AFTER_MS + 1); // an hour later: counts from 1 again
        assertEquals(0L, t.lockedForMillis("b", LoginThrottle.FORGET_AFTER_MS + 1));
    }
}
