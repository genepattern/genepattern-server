package org.genepattern.server.webapp;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TestAuthenticationFilterPages {
    @Test
    public void matchesPage() {
        assertTrue(AuthenticationFilter.matchesPage("/pages/login.jsf", "login.jsf"));
        assertTrue(AuthenticationFilter.matchesPage("/getTaskDoc.jsp", "getTaskDoc.jsp"));
        assertTrue(AuthenticationFilter.matchesPage("/module/doc/abc", "/module/doc"));
        assertTrue(AuthenticationFilter.matchesPage("/module/doc", "/module/doc"));
        // the servlet path has no ;params, so these are the real pages and need a sign-in
        assertFalse(AuthenticationFilter.matchesPage("/pages/index.jsf", "about.jsf"));
        assertFalse(AuthenticationFilter.matchesPage("/jobResults/1/x.txt", "login.jsf"));
        assertFalse(AuthenticationFilter.matchesPage("/pages/notlogin.jsf", "login.jsf"));
        assertFalse(AuthenticationFilter.matchesPage("/module/docs", "/module/doc"));
        assertFalse(AuthenticationFilter.matchesPage("/x", ""));
        assertFalse(AuthenticationFilter.matchesPage(null, "login.jsf"));
    }
}
