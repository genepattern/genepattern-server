package org.genepattern.server.auth;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TestPasswordInQueryString {
    @Test
    public void found() {
        assertTrue(DefaultGenePatternAuthentication.passwordInQueryString("username=ted&password=x"));
        assertTrue(DefaultGenePatternAuthentication.passwordInQueryString("password="));
        assertTrue(DefaultGenePatternAuthentication.passwordInQueryString("password"));
        assertTrue(DefaultGenePatternAuthentication.passwordInQueryString("loginForm%3Apassword=x"));
        assertTrue(DefaultGenePatternAuthentication.passwordInQueryString("loginForm:password=x&a=b"));
        assertTrue(DefaultGenePatternAuthentication.passwordInQueryString("pass%77ord=x"));
    }

    @Test
    public void notFound() {
        assertFalse(DefaultGenePatternAuthentication.passwordInQueryString(null));
        assertFalse(DefaultGenePatternAuthentication.passwordInQueryString(""));
        assertFalse(DefaultGenePatternAuthentication.passwordInQueryString("username=ted&redirectTo=/gp/"));
        assertFalse(DefaultGenePatternAuthentication.passwordInQueryString("newpassword=x"));
        assertFalse(DefaultGenePatternAuthentication.passwordInQueryString("x=password"));
    }
}
