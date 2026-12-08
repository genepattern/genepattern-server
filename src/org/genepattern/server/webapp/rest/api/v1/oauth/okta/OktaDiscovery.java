/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

import org.apache.commons.codec.binary.Base64;
import org.apache.log4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * The issuer's OpenID configuration ({issuer}/.well-known/openid-configuration) and its JWKS
 * signing keys, fetched through {@link OktaHttp} on first use and cached.
 *
 * The configuration is re-read after a day. The JWKS is re-read after an hour, so keys Okta has
 * removed stop being trusted, and when a token names an unknown kid. JWKS fetches happen at most
 * once every 5 minutes, and a failed re-read keeps the cached copy and waits 5 minutes before
 * trying again, so an Okta outage doesn't make every sign-in wait for a timeout. Only RSA
 * signing keys of at least 2048 bits are kept.
 */
public class OktaDiscovery implements OktaIdTokenValidator.KeySource {
    private static final Logger log = Logger.getLogger(OktaDiscovery.class);

    static final long JWKS_MIN_REFRESH_MILLIS = 5L * 60 * 1000;
    static final long JWKS_MAX_AGE_MILLIS = 60L * 60 * 1000;
    static final long METADATA_MAX_AGE_MILLIS = 24L * 60 * 60 * 1000;
    static final long RETRY_MILLIS = 5L * 60 * 1000;
    static final Pattern BASE64URL = Pattern.compile("^[A-Za-z0-9_-]+$");

    /** The endpoints from the OpenID configuration. */
    public static class Metadata {
        public final String issuer;
        public final String authorizationEndpoint;
        public final String tokenEndpoint;
        public final String jwksUri;
        /** null if the issuer has none */
        public final String endSessionEndpoint;

        Metadata(String issuer, String authorizationEndpoint, String tokenEndpoint, String jwksUri, String endSessionEndpoint) {
            this.issuer = issuer;
            this.authorizationEndpoint = authorizationEndpoint;
            this.tokenEndpoint = tokenEndpoint;
            this.jwksUri = jwksUri;
            this.endSessionEndpoint = endSessionEndpoint;
        }
    }

    private static final Map<String, OktaDiscovery> INSTANCES = new HashMap<String, OktaDiscovery>();

    /** The shared, cached instance for these settings. */
    public static synchronized OktaDiscovery forSettings(OktaSettings s) {
        String key = s.issuer + "|" + s.httpTimeoutSeconds + "|" + s.allowHttp;
        OktaDiscovery d = INSTANCES.get(key);
        if (d == null) {
            d = new OktaDiscovery(s.issuer, new OktaHttp(s.httpTimeoutSeconds, s.allowHttp), OktaClock.SYSTEM);
            INSTANCES.put(key, d);
        }
        return d;
    }

    private final String issuer;
    private final OktaHttp http;
    private final OktaClock clock;

    private Metadata metadata;
    private long metadataTime;      // last successful read
    private long metadataAttempt;   // last attempt
    private Map<String, RSAPublicKey> keys;
    private long jwksTime;          // last successful read
    private long jwksAttempt;       // last attempt

    public OktaDiscovery(String issuer, OktaHttp http, OktaClock clock) {
        this.issuer = issuer;
        this.http = http;
        this.clock = clock;
    }

    public String discoveryUrl() {
        String base = issuer.endsWith("/") ? issuer.substring(0, issuer.length() - 1) : issuer;
        return base + "/.well-known/openid-configuration";
    }

    public synchronized Metadata metadata() throws OktaException {
        long now = clock.millis();
        if (metadata != null && (now - metadataTime < METADATA_MAX_AGE_MILLIS || now - metadataAttempt < RETRY_MILLIS)) return metadata;
        metadataAttempt = now;
        try {
            metadata = fetchMetadata();
            metadataTime = now;
        }
        catch (OktaException e) {
            if (metadata == null) throw e;
            log.warn("Okta: re-reading the OpenID configuration failed, using the cached one for 5 more minutes: " + e.getMessage());
        }
        return metadata;
    }

    private Metadata fetchMetadata() throws OktaException {
        String url = discoveryUrl();
        JsonObject o = getJson(url);
        String iss = OktaJson.getString(o, "issuer");
        if (!issuer.equals(iss)) {
            throw new OktaException(502, OktaException.UNAVAILABLE,
                    "the OpenID configuration at " + url + " names issuer '" + iss + "', not okta.issuer '" + issuer + "'");
        }
        String authz = requiredUrl(o, "authorization_endpoint", url);
        String token = requiredUrl(o, "token_endpoint", url);
        String jwks = requiredUrl(o, "jwks_uri", url);
        String endSession = OktaJson.getString(o, "end_session_endpoint");
        if (endSession != null) {
            try {
                http.checkUrl(endSession);
            }
            catch (IOException e) {
                log.warn("Okta: ignoring end_session_endpoint: " + e.getMessage());
                endSession = null;
            }
        }
        return new Metadata(iss, authz, token, jwks, endSession);
    }

    private String requiredUrl(JsonObject o, String name, String from) throws OktaException {
        String value = OktaJson.getString(o, name);
        if (value == null || value.length() == 0) {
            throw new OktaException(502, OktaException.UNAVAILABLE, "the OpenID configuration at " + from + " has no " + name);
        }
        try {
            http.checkUrl(value);
        }
        catch (IOException e) {
            throw new OktaException(502, OktaException.UNAVAILABLE, name + ": " + e.getMessage());
        }
        return value;
    }

    /** The signing key with this kid, re-reading the JWKS when it's old or the kid is unknown. */
    public synchronized RSAPublicKey key(String kid) throws OktaException {
        long now = clock.millis();
        if (keys == null) {
            refreshKeys(now); // nothing cached: a failure is an error
        }
        else if (now - jwksTime >= JWKS_MAX_AGE_MILLIS) {
            tryRefreshKeys(now, "the cached JWKS is over an hour old");
        }
        RSAPublicKey key = keys.get(kid);
        if (key == null) {
            tryRefreshKeys(now, "ID token names unknown key '" + kid + "'");
            key = keys.get(kid);
        }
        if (key == null) {
            throw OktaException.invalidToken("no signing key with kid '" + kid + "' in the issuer's JWKS");
        }
        return key;
    }

    /** On failure the old keys are kept; with none yet, the next call fetches again. */
    private void refreshKeys(long now) throws OktaException {
        jwksAttempt = now;
        keys = parseJwks(getJson(metadata().jwksUri));
        jwksTime = now;
    }

    /** Re-read the JWKS unless it was tried in the last 5 minutes; on failure keep the cached keys. */
    private void tryRefreshKeys(long now, String why) {
        if (now - jwksAttempt < JWKS_MIN_REFRESH_MILLIS) return;
        log.info("Okta: re-reading the JWKS: " + why);
        try {
            refreshKeys(now);
        }
        catch (OktaException e) {
            log.warn("Okta: re-reading the JWKS failed, keeping the cached keys for 5 more minutes: " + e.getMessage());
        }
    }

    /** RSA signing keys by kid; keys for other uses or algorithms, or under 2048 bits, are skipped. */
    static Map<String, RSAPublicKey> parseJwks(JsonObject jwks) {
        Map<String, RSAPublicKey> map = new HashMap<String, RSAPublicKey>();
        JsonElement keysElement = jwks == null ? null : jwks.get("keys");
        if (keysElement == null || !keysElement.isJsonArray()) return map;
        JsonArray array = keysElement.getAsJsonArray();
        for (int i = 0; i < array.size(); i++) {
            if (!array.get(i).isJsonObject()) continue;
            JsonObject k = array.get(i).getAsJsonObject();
            String kid = OktaJson.getString(k, "kid");
            String use = OktaJson.getString(k, "use");
            String alg = OktaJson.getString(k, "alg");
            String n = OktaJson.getString(k, "n");
            String e = OktaJson.getString(k, "e");
            if (kid == null || !"RSA".equals(OktaJson.getString(k, "kty"))) continue;
            if (use != null && !use.equals("sig")) continue;
            if (alg != null && !alg.equals("RS256")) continue;
            if (n == null || e == null || !BASE64URL.matcher(n).matches() || !BASE64URL.matcher(e).matches()) continue;
            try {
                RSAPublicKey key = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(
                        new RSAPublicKeySpec(new BigInteger(1, Base64.decodeBase64(n)), new BigInteger(1, Base64.decodeBase64(e))));
                if (key.getModulus().bitLength() < 2048) {
                    log.warn("Okta: skipping JWKS key '" + kid + "': under 2048 bits");
                    continue;
                }
                map.put(kid, key);
            }
            catch (GeneralSecurityException ex) {
                log.warn("Okta: skipping JWKS key '" + kid + "': " + ex.getMessage());
            }
        }
        return map;
    }

    private JsonObject getJson(String url) throws OktaException {
        OktaHttp.Response r;
        try {
            r = http.get(url);
        }
        catch (IOException e) {
            throw new OktaException(502, OktaException.UNAVAILABLE, "GET " + url + " failed: " + e, e);
        }
        if (r.status != 200) {
            throw new OktaException(502, OktaException.UNAVAILABLE, "GET " + url + " returned HTTP " + r.status);
        }
        JsonObject o = OktaJson.parseObject(r.body);
        if (o == null) {
            throw new OktaException(502, OktaException.UNAVAILABLE, "GET " + url + " did not return a JSON object");
        }
        return o;
    }
}
