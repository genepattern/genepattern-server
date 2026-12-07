/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.apache.commons.codec.binary.Base64;
import org.apache.log4j.Logger;
import org.genepattern.server.config.GpConfig;
import org.genepattern.server.config.GpContext;
import org.genepattern.server.config.ServerConfigurationFactory;

/**
 * (Java 7 compatible: build.xml compiles with source/target 1.7, so commons-codec rather than java.util.Base64.)
 *
 * Rules for the OAuth2 authorization server in {@link AuthResource}: which redirect URIs are
 * allowed, PKCE (RFC 7636) verification, and token generation.
 *
 * Settings (config_custom.yaml default.properties, or genepattern.properties):
 * <pre>
 *   oauth.redirect.uris            comma-separated redirect URIs allowed exactly as given (default: none)
 *   oauth.allow.loopback.redirect  allow http://127.0.0.1, http://[::1] and http://localhost on any port and
 *                                  path, for apps running on the user's computer (RFC 8252) (default: true)
 *   oauth.pkce.required            require PKCE (S256) for the authorization code flow (default: true)
 *   oauth.implicit.grant.enabled   allow response_type=token (the implicit flow) (default: false)
 * </pre>
 */
public class OAuthPolicy {
    private static final Logger log = Logger.getLogger(OAuthPolicy.class);

    public static final String PROP_REDIRECT_URIS = "oauth.redirect.uris";
    public static final String PROP_ALLOW_LOOPBACK = "oauth.allow.loopback.redirect";
    public static final String PROP_PKCE_REQUIRED = "oauth.pkce.required";
    public static final String PROP_IMPLICIT_ENABLED = "oauth.implicit.grant.enabled";

    private static final SecureRandom RANDOM = new SecureRandom();
    // RFC 7636: code_verifier is 43-128 characters from the unreserved set
    private static final Pattern VERIFIER = Pattern.compile("^[A-Za-z0-9\\-._~]{43,128}$");
    // an S256 code_challenge is a base64url SHA-256 hash without padding: 43 characters
    private static final Pattern S256_CHALLENGE = Pattern.compile("^[A-Za-z0-9\\-_]{43}$");

    /** The settings above, as read from the server configuration. */
    public static class Settings {
        public final List<String> redirectUris;
        public final boolean allowLoopback;
        public final boolean pkceRequired;
        public final boolean implicitEnabled;

        public Settings(List<String> redirectUris, boolean allowLoopback, boolean pkceRequired, boolean implicitEnabled) {
            this.redirectUris = redirectUris == null ? Collections.<String>emptyList() : redirectUris;
            this.allowLoopback = allowLoopback;
            this.pkceRequired = pkceRequired;
            this.implicitEnabled = implicitEnabled;
        }

        public static Settings fromConfig() {
            GpConfig gpConfig = ServerConfigurationFactory.instance();
            GpContext context = GpContext.getServerContext();
            List<String> uris = new ArrayList<String>();
            String list = gpConfig.getGPProperty(context, PROP_REDIRECT_URIS, "");
            for (String uri : list.split(",")) {
                if (uri.trim().length() > 0) uris.add(uri.trim());
            }
            return new Settings(uris,
                    gpConfig.getGPBooleanProperty(context, PROP_ALLOW_LOOPBACK, true),
                    gpConfig.getGPBooleanProperty(context, PROP_PKCE_REQUIRED, true),
                    gpConfig.getGPBooleanProperty(context, PROP_IMPLICIT_ENABLED, false));
        }
    }

    /**
     * Is this redirect URI allowed? Either listed exactly in oauth.redirect.uris, or (when
     * loopback redirects are allowed) http on 127.0.0.1, [::1] or localhost, any port and path.
     * URIs with a fragment, user info or a non-http(s) scheme are never allowed.
     */
    public static boolean isAllowedRedirectUri(String redirectUri, Settings settings) {
        if (redirectUri == null || redirectUri.length() == 0) return false;
        URI uri;
        try {
            uri = new URI(redirectUri);
        }
        catch (URISyntaxException e) {
            return false;
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) return false;
        if (uri.getRawFragment() != null || uri.getRawUserInfo() != null || uri.getHost() == null) return false;

        if (settings.redirectUris.contains(redirectUri)) return true;

        if (settings.allowLoopback && scheme.equalsIgnoreCase("http")) {
            String host = uri.getHost().toLowerCase();
            return host.equals("127.0.0.1") || host.equals("[::1]") || host.equals("::1") || host.equals("localhost");
        }
        return false;
    }

    /** Is this a well-formed S256 code_challenge? */
    public static boolean isValidS256Challenge(String challenge) {
        return challenge != null && S256_CHALLENGE.matcher(challenge).matches();
    }

    /** The S256 code_challenge for a code_verifier: base64url(SHA-256(verifier)) without padding. */
    public static String s256(String verifier) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.encodeBase64URLSafeString(hash);
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /** Does the code_verifier match the S256 code_challenge? */
    public static boolean verifyPkce(String verifier, String challenge) {
        if (verifier == null || challenge == null || !VERIFIER.matcher(verifier).matches()) return false;
        return MessageDigest.isEqual(s256(verifier).getBytes(StandardCharsets.US_ASCII),
                challenge.getBytes(StandardCharsets.US_ASCII));
    }

    /** A new random access token or authorization code: 256 bits, base64url. */
    public static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.encodeBase64URLSafeString(bytes);
    }

    /**
     * Add parameters to a redirect URI, in its query string (keeping any query it already has)
     * or, if inFragment, as its fragment. Null values are left out.
     */
    public static String addParams(String redirectUri, Map<String, String> params, boolean inFragment) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (e.getValue() == null) continue;
            if (sb.length() > 0) sb.append('&');
            sb.append(encode(e.getKey())).append('=').append(encode(e.getValue()));
        }
        if (inFragment) return redirectUri + "#" + sb;
        return redirectUri + (redirectUri.indexOf('?') >= 0 ? "&" : "?") + sb;
    }

    public static Map<String, String> params(String... keysAndValues) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        for (int i = 0; i + 1 < keysAndValues.length; i += 2) map.put(keysAndValues[i], keysAndValues[i + 1]);
        return map;
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        }
        catch (UnsupportedEncodingException e) {
            log.error(e);
            return s;
        }
    }
}
