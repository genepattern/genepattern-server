/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class TestOAuthPolicy {
    private static final OAuthPolicy.Settings LOOPBACK_ONLY =
            new OAuthPolicy.Settings(Collections.<String>emptyList(), true, true, false);
    private static final OAuthPolicy.Settings REGISTERED_ONLY =
            new OAuthPolicy.Settings(Arrays.asList("https://notebook.example.org/hub/oauth_callback"), false, true, false);

    @Test
    public void loopbackRedirectsAllowed() {
        assertTrue(OAuthPolicy.isAllowedRedirectUri("http://127.0.0.1:53682/callback", LOOPBACK_ONLY));
        assertTrue(OAuthPolicy.isAllowedRedirectUri("http://localhost:8080/oauth/callback?x=1", LOOPBACK_ONLY));
        assertTrue(OAuthPolicy.isAllowedRedirectUri("http://[::1]:9000/cb", LOOPBACK_ONLY));
        assertTrue(OAuthPolicy.isAllowedRedirectUri("http://LOCALHOST/cb", LOOPBACK_ONLY));
    }

    @Test
    public void otherRedirectsRefused() {
        assertFalse(OAuthPolicy.isAllowedRedirectUri("https://evil.example.com/cb", LOOPBACK_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri("http://localhost.evil.com/cb", LOOPBACK_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri("http://127.0.0.1.nip.io/cb", LOOPBACK_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri("http://user@127.0.0.1/cb", LOOPBACK_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri("http://127.0.0.1/cb#frag", LOOPBACK_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri("javascript:alert(1)", LOOPBACK_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri("/relative/cb", LOOPBACK_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri("", LOOPBACK_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri(null, LOOPBACK_ONLY));
        // https loopback is not in the loopback rule (RFC 8252 uses http)
        assertFalse(OAuthPolicy.isAllowedRedirectUri("https://127.0.0.1/cb", LOOPBACK_ONLY));
    }

    @Test
    public void registeredRedirectsMustMatchExactly() {
        assertTrue(OAuthPolicy.isAllowedRedirectUri("https://notebook.example.org/hub/oauth_callback", REGISTERED_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri("https://notebook.example.org/hub/oauth_callback/../evil", REGISTERED_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri("https://notebook.example.org/hub/oauth_callback?x=1", REGISTERED_ONLY));
        assertFalse(OAuthPolicy.isAllowedRedirectUri("http://127.0.0.1:8000/cb", REGISTERED_ONLY));
    }

    @Test
    public void pkceS256() {
        // pair computed independently with Python's hashlib
        String verifier = "dBjftJeZ4CVP-mA4MW9VmgAmCvfnZ4L4-ps9i-ed7kQ";
        String challenge = "sE1OEszduxxh6gPnWZWLfZjmE_g6WGLxnVxddTdCZEA";
        assertEquals(challenge, OAuthPolicy.s256(verifier));
        assertTrue(OAuthPolicy.isValidS256Challenge(challenge));
        assertTrue(OAuthPolicy.verifyPkce(verifier, challenge));
        assertFalse(OAuthPolicy.verifyPkce(verifier + "x", challenge));
        assertFalse(OAuthPolicy.verifyPkce("tooshort", OAuthPolicy.s256("tooshort")));
        assertFalse(OAuthPolicy.verifyPkce(null, challenge));
        assertFalse(OAuthPolicy.isValidS256Challenge("plain-text-challenge"));
    }

    @Test
    public void newTokensAreLongAndUnique() {
        String a = OAuthPolicy.newToken();
        String b = OAuthPolicy.newToken();
        assertEquals(43, a.length());
        assertNotEquals(a, b);
        assertTrue(a.matches("[A-Za-z0-9_-]+"));
    }

    @Test
    public void addParams() {
        assertEquals("http://127.0.0.1/cb?code=a%2Bb&state=s+1",
                OAuthPolicy.addParams("http://127.0.0.1/cb", OAuthPolicy.params("code", "a+b", "state", "s 1"), false));
        assertEquals("http://127.0.0.1/cb?x=1&code=c",
                OAuthPolicy.addParams("http://127.0.0.1/cb?x=1", OAuthPolicy.params("code", "c", "state", null), false));
        assertEquals("http://127.0.0.1/cb#access_token=t",
                OAuthPolicy.addParams("http://127.0.0.1/cb", OAuthPolicy.params("access_token", "t"), true));
    }
}
