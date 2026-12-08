/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Where the browser goes after sign-in: only a path on this server. */
public class TestReturnAddress {
    private static final String HOME = "/gp/pages/index.jsf";

    @Test
    public void originFirst() {
        String deepLink = "/gp/pages/index.jsf?lsid=ConvertLineEndings";
        assertEquals(deepLink, ReturnAddress.choose(deepLink, null, "/gp"));
        assertEquals(deepLink, ReturnAddress.choose(deepLink, "/gp/pages/other.jsf", "/gp"));
        String oauth = "/gp/rest/v1/oauth2/auth?response_type=code&client_id=mcp&redirect_uri=http://127.0.0.1:53682/callback&state=x";
        assertEquals(oauth, ReturnAddress.choose(oauth, null, "/gp"));
    }

    @Test
    public void forwardOnlyWithoutOrigin() {
        assertEquals("/gp/pages/other.jsf", ReturnAddress.choose(null, "/gp/pages/other.jsf", "/gp"));
        assertEquals("/gp/pages/other.jsf", ReturnAddress.choose("", "/gp/pages/other.jsf", "/gp"));
    }

    @Test
    public void homeOtherwise() {
        assertEquals(HOME, ReturnAddress.choose(null, null, "/gp"));
    }

    @Test
    public void unsafeAddressesGoHome() {
        String[] bad = {
                "https://evil.example/", "//evil.example/", "/\\evil.example", "/gp/\\evil", "http:/gp/x",
                "/gp", "/gpx/pages/index.jsf", "/other/app", "javascript:alert(1)",
                "/gp/pages/index.jsf\r\nSet-Cookie: x=y", "/gp/a\nb", "/gp/a\u0000", "gp/pages/index.jsf", " /gp/pages/index.jsf"
        };
        for (String b : bad) {
            assertFalse(b, ReturnAddress.isSafe(b, "/gp"));
            assertEquals(b, HOME, ReturnAddress.choose(b, null, "/gp"));
            assertEquals(b, HOME, ReturnAddress.choose(null, b, "/gp"));
        }
    }

    @Test
    public void badOriginDoesntFallBackToForward() {
        assertEquals(HOME, ReturnAddress.choose("https://evil.example/", "/gp/pages/other.jsf", "/gp"));
    }

    @Test
    public void safe() {
        assertTrue(ReturnAddress.isSafe("/gp/", "/gp"));
        assertTrue(ReturnAddress.isSafe("/gp/pages/index.jsf?lsid=urn:lsid:broad.mit.edu:x:1", "/gp"));
        assertTrue(ReturnAddress.isSameServerPath("/gp/signedOut.jsp"));
        assertFalse(ReturnAddress.isSameServerPath("https://ittest4.burnham.org/gp/signedOut.jsp"));
        assertFalse(ReturnAddress.isSameServerPath(null));
    }
}
