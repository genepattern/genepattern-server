package org.genepattern.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.Test;

public class TestEncryptionUtilPbkdf2 {
    @Test
    public void hashAndVerify() throws Exception {
        final byte[] h = EncryptionUtil.hashPassword("correct horse");
        assertEquals(255, h.length);
        assertTrue(new String(h, "US-ASCII").startsWith(EncryptionUtil.PBKDF2_PREFIX));
        assertTrue(EncryptionUtil.verifyPassword("correct horse", h));
        assertFalse(EncryptionUtil.verifyPassword("correct horsE", h));
        assertFalse(EncryptionUtil.verifyPassword("", h));
        assertFalse(EncryptionUtil.needsRehash(h));
    }

    @Test
    public void salted() throws Exception {
        assertFalse(Arrays.equals(EncryptionUtil.hashPassword("same"), EncryptionUtil.hashPassword("same")));
    }

    @Test
    public void legacyMd5StillWorksAndNeedsRehash() throws Exception {
        final byte[] legacy = EncryptionUtil.encrypt("old password");
        assertTrue(EncryptionUtil.verifyPassword("old password", legacy));
        assertFalse(EncryptionUtil.verifyPassword("other", legacy));
        assertTrue(EncryptionUtil.needsRehash(legacy));
    }

    @Test
    public void emptyPasswordKeepsLegacyForm() throws Exception {
        final byte[] empty = EncryptionUtil.hashPassword(null);
        assertTrue(EncryptionUtil.isEmpty(empty));
        assertTrue(EncryptionUtil.isEmpty(EncryptionUtil.hashPassword("")));
        assertFalse(EncryptionUtil.needsRehash(empty));
        assertFalse(EncryptionUtil.isEmpty(EncryptionUtil.hashPassword("x")));
    }

    @Test
    public void lockedAndBrokenValues() throws Exception {
        assertFalse(EncryptionUtil.verifyPassword("", new byte[1])); // UsersResource locks accounts this way
        assertFalse(EncryptionUtil.verifyPassword("x", null));
        assertFalse(EncryptionUtil.verifyPassword("x", "pbkdf2_sha1$abc$$".getBytes("US-ASCII")));
        assertFalse(EncryptionUtil.verifyPassword("x", "pbkdf2_sha1$999999999$AAAA$AAAA".getBytes("US-ASCII")));
    }

    @Test
    public void pipelineKeysAreRandom() throws Exception {
        final org.genepattern.server.user.User u = new org.genepattern.server.user.User();
        u.setUserId("test_user");
        u.setPassword(EncryptionUtil.hashPassword("pw"));
        final String k1 = EncryptionUtil.getInstance().pushPipelineUserKey(u);
        final String k2 = EncryptionUtil.getInstance().pushPipelineUserKey(u);
        assertTrue(k1.matches("[0-9a-f]{64}"));
        assertFalse(k1.equals(k2));
        assertTrue(Arrays.equals(u.getPassword(), EncryptionUtil.getInstance().getPipelineUserEncryptedPassword(k1)));
        EncryptionUtil.getInstance().removePipelineUserKey(k1);
        EncryptionUtil.getInstance().removePipelineUserKey(k2);
    }
}
