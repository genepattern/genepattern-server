/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

/**
 * Where to send the browser after an Okta sign-in: only ever a path on this server.
 *
 * In order: the session's "origin" as it was when the sign-in started (set by
 * AuthenticationFilter, or by /rest/v1/oauth2/auth for OAuth clients); only if there is no origin,
 * a "forward" parameter given to /oauthokta in the same request; otherwise the home page. An origin
 * or forward that isn't a safe path is replaced by the home page; a bad origin never falls back to
 * forward.
 */
public class ReturnAddress {
    private ReturnAddress() {
    }

    public static String home(String contextPath) {
        return contextPath + "/pages/index.jsf";
    }

    public static String choose(String origin, String forward, String contextPath) {
        if (origin != null && origin.length() > 0) {
            return isSafe(origin, contextPath) ? origin : home(contextPath);
        }
        if (forward != null && forward.length() > 0) {
            return isSafe(forward, contextPath) ? forward : home(contextPath);
        }
        return home(contextPath);
    }

    /** A path under the context path, such as /gp/pages/index.jsf?lsid=..., and nothing else. */
    public static boolean isSafe(String address, String contextPath) {
        if (!isSameServerPath(address)) return false;
        return address.startsWith(contextPath + "/");
    }

    /**
     * A path on this server: starts with a single "/", and has no backslash and no control
     * characters (CR, LF, ...). So no scheme, no host and no protocol-relative "//host".
     */
    public static boolean isSameServerPath(String address) {
        if (address == null || !address.startsWith("/") || address.startsWith("//")) return false;
        for (int i = 0; i < address.length(); i++) {
            char c = address.charAt(i);
            if (c < 0x20 || c == 0x7f || c == '\\') return false;
        }
        return true;
    }
}
