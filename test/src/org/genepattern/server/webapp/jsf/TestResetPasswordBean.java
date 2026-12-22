package org.genepattern.server.webapp.jsf;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class TestResetPasswordBean {
    @Test
    public void problemWith() {
        assertNotNull(ResetPasswordBean.problemWith(null, null));
        assertNotNull(ResetPasswordBean.problemWith("short", "short"));
        assertNotNull(ResetPasswordBean.problemWith("longenough1", "longenough2"));
        assertNull(ResetPasswordBean.problemWith("longenough1", "longenough1"));
    }
}
