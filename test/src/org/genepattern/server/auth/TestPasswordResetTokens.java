package org.genepattern.server.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TestPasswordResetTokens {
    @Test
    public void singleUse() {
        final PasswordResetTokens t = new PasswordResetTokens();
        final String token = t.create("ted", 0L);
        assertTrue(token.matches("[0-9a-f]{64}"));
        assertEquals("ted", t.peek(token, 1L));
        assertEquals("ted", t.consume(token, 2L));
        assertNull(t.consume(token, 3L));
        assertNull(t.peek(token, 3L));
    }

    @Test
    public void expires() {
        final PasswordResetTokens t = new PasswordResetTokens();
        final String token = t.create("ted", 0L);
        assertNull(t.consume(token, PasswordResetTokens.VALID_MS + 1));
    }

    @Test
    public void rateLimitedAndReplaced() {
        final PasswordResetTokens t = new PasswordResetTokens();
        final String first = t.create("ted", 0L);
        assertNull(t.create("ted", PasswordResetTokens.MIN_INTERVAL_MS - 1));
        final String second = t.create("ted", PasswordResetTokens.MIN_INTERVAL_MS);
        assertNotNull(second);
        assertNull(t.peek(first, PasswordResetTokens.MIN_INTERVAL_MS)); // the old link no longer works
        assertEquals("ted", t.peek(second, PasswordResetTokens.MIN_INTERVAL_MS));
    }

    @Test
    public void rejectsJunk() {
        final PasswordResetTokens t = new PasswordResetTokens();
        assertNull(t.peek(null, 0L));
        assertNull(t.peek("", 0L));
        assertNull(t.peek("zz", 0L));
        assertNull(t.consume("0000000000000000000000000000000000000000000000000000000000000000", 0L));
    }
}
