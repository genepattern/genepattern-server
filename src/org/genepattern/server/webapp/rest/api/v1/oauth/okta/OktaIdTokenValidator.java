/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.util.List;

import org.apache.commons.codec.binary.Base64;

import com.google.gson.JsonObject;

/**
 * Every check on an Okta ID token, with the JDK only (RS256 with SHA256withRSA), gson and
 * commons-codec, so it compiles and runs on Java 7. All checks are required:
 * <ul>
 *   <li>three base64url parts; the header's alg is exactly RS256 (none, HS* and anything else are
 *       refused), it names a kid, and has no crit extensions; jku/x5u/jwk in the header are never used</li>
 *   <li>the signature verifies with the issuer's JWKS key for that kid</li>
 *   <li>iss equals okta.issuer exactly</li>
 *   <li>aud contains okta.client.id; with more than one audience, azp equals it (and azp, if
 *       present, always equals it)</li>
 *   <li>exp is in the future and iat not in the future, each within okta.clock.skew.seconds</li>
 *   <li>nonce equals the pending sign-in's nonce</li>
 *   <li>sub is present</li>
 * </ul>
 * Identity comes from the validated ID token only.
 */
public class OktaIdTokenValidator {

    /** Where the signing keys come from: {@link OktaDiscovery}, or a test. */
    public interface KeySource {
        PublicKey key(String kid) throws OktaException;
    }

    /** The claims of a validated ID token. */
    public static class Claims {
        private final JsonObject json;

        Claims(JsonObject json) {
            this.json = json;
        }

        public String getString(String name) {
            return OktaJson.getString(json, name);
        }

        public List<String> getStringList(String name) {
            return OktaJson.getStringList(json, name);
        }

        public String getSub() {
            return getString("sub");
        }

        public String getEmail() {
            return getString("email");
        }
    }

    private final String issuer;
    private final String clientId;
    private final long skewMillis;
    private final KeySource keys;
    private final OktaClock clock;

    public OktaIdTokenValidator(String issuer, String clientId, int skewSeconds, KeySource keys, OktaClock clock) {
        this.issuer = issuer;
        this.clientId = clientId;
        this.skewMillis = skewSeconds * 1000L;
        this.keys = keys;
        this.clock = clock;
    }

    public Claims validate(String idToken, String expectedNonce) throws OktaException {
        if (idToken == null || idToken.length() > 64 * 1024) throw OktaException.invalidToken("missing or too large");
        String[] parts = idToken.split("\\.", -1);
        if (parts.length != 3) throw OktaException.invalidToken("not three parts (a JWE or malformed token)");
        for (String p : parts) {
            if (!OktaDiscovery.BASE64URL.matcher(p).matches()) throw OktaException.invalidToken("a part is empty or not base64url");
        }

        JsonObject header = OktaJson.parseObject(decode(parts[0]));
        if (header == null) throw OktaException.invalidToken("header is not a JSON object");
        String alg = OktaJson.getString(header, "alg");
        if (!"RS256".equals(alg)) throw OktaException.invalidToken("alg '" + alg + "' is not RS256");
        if (header.has("crit")) throw OktaException.invalidToken("header has crit extensions");
        String kid = OktaJson.getString(header, "kid");
        if (kid == null || kid.length() == 0) throw OktaException.invalidToken("header has no kid");

        PublicKey key = keys.key(kid);
        try {
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(key);
            sig.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!sig.verify(Base64.decodeBase64(parts[2]))) throw OktaException.invalidToken("bad signature");
        }
        catch (GeneralSecurityException e) {
            throw OktaException.invalidToken("bad signature (" + e.getClass().getSimpleName() + ")");
        }

        JsonObject claims = OktaJson.parseObject(decode(parts[1]));
        if (claims == null) throw OktaException.invalidToken("payload is not a JSON object");

        String iss = OktaJson.getString(claims, "iss");
        if (!issuer.equals(iss)) throw OktaException.invalidToken("iss '" + iss + "' is not okta.issuer '" + issuer + "'");

        List<String> aud = OktaJson.getStringList(claims, "aud");
        if (!aud.contains(clientId)) throw OktaException.invalidToken("aud " + aud + " does not contain the client ID");
        String azp = OktaJson.getString(claims, "azp");
        if (aud.size() > 1 && azp == null) throw OktaException.invalidToken("several audiences and no azp");
        if (azp != null && !azp.equals(clientId)) throw OktaException.invalidToken("azp '" + azp + "' is not the client ID");

        long now = clock.millis();
        Long exp = OktaJson.getLong(claims, "exp");
        if (exp == null) throw OktaException.invalidToken("no exp");
        if (exp * 1000L + skewMillis <= now) throw OktaException.invalidToken("expired");
        Long iat = OktaJson.getLong(claims, "iat");
        if (iat == null) throw OktaException.invalidToken("no iat");
        if (iat * 1000L - skewMillis > now) throw OktaException.invalidToken("iat is in the future");

        String nonce = OktaJson.getString(claims, "nonce");
        if (nonce == null || expectedNonce == null
                || !MessageDigest.isEqual(nonce.getBytes(StandardCharsets.UTF_8), expectedNonce.getBytes(StandardCharsets.UTF_8))) {
            throw OktaException.invalidToken("nonce does not match the sign-in request");
        }

        String sub = OktaJson.getString(claims, "sub");
        if (sub == null || sub.length() == 0) throw OktaException.invalidToken("no sub");

        return new Claims(claims);
    }

    private static String decode(String base64url) {
        return new String(Base64.decodeBase64(base64url), StandardCharsets.UTF_8);
    }
}
