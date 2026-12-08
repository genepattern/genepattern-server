/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import static org.genepattern.junitutil.OktaTestSupport.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.apache.commons.codec.binary.Base64;
import org.genepattern.junitutil.OktaTestSupport.FakeHttp;
import org.genepattern.junitutil.OktaTestSupport.TestClock;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/** One test per ID token check. */
public class TestOktaIdTokenValidator {
    private FakeHttp http;
    private TestClock clock;
    private OktaDiscovery discovery;
    private OktaIdTokenValidator validator;

    @Before
    public void setUp() throws Exception {
        http = fakeOkta();
        clock = new TestClock();
        discovery = new OktaDiscovery(ISSUER, http, clock);
        validator = new OktaIdTokenValidator(ISSUER, CLIENT_ID, 120, discovery, clock);
    }

    private void refused(String token, String reason) {
        try {
            validator.validate(token, "n-1");
            fail("expected refusal: " + reason);
        }
        catch (OktaException e) {
            assertTrue("'" + e.getMessage() + "' should mention '" + reason + "'", e.getMessage().contains(reason));
            assertEquals(OktaException.NOT_VERIFIED, e.getUserMessage());
        }
    }

    @Test
    public void validToken() throws Exception {
        OktaIdTokenValidator.Claims c = validator.validate(token(claims()), "n-1");
        assertEquals("00uJDOE", c.getSub());
        assertEquals("jdoe@sbpdiscovery.org", c.getEmail());
        assertEquals("jdoe@sbpdiscovery.org", c.getString("preferred_username"));
        assertTrue(c.getStringList("groups").contains("genepattern-users"));
    }

    @Test
    public void badSignature() throws Exception {
        String t = token(claims());
        JsonObject other = claims();
        other.addProperty("sub", "00uMALLORY");
        String[] p = t.split("\\.");
        refused(p[0] + "." + b64(other.toString()) + "." + p[2], "bad signature");
    }

    @Test
    public void signedWithAnotherKey() throws Exception {
        refused(sign(header("RS256", KID), claims(), otherKeyPair().getPrivate()), "bad signature");
    }

    @Test
    public void unknownKidRefetchesJwksOnce() throws Exception {
        String jwksUrl = ISSUER + "/oauth2/v1/keys";
        validator.validate(token(claims()), "n-1");
        assertEquals(1, http.count(jwksUrl));

        // Okta rotated its key, but more than 5 minutes ago we fetched: one re-fetch finds it
        clock.now += OktaDiscovery.JWKS_MIN_REFRESH_MILLIS;
        http.responses.put(jwksUrl, new OktaHttp.Response(200, jwks("key-2", (RSAPublicKey) otherKeyPair().getPublic())));
        validator.validate(sign(header("RS256", "key-2"), claims(), otherKeyPair().getPrivate()), "n-1");
        assertEquals(2, http.count(jwksUrl));

        // an unknown kid within 5 minutes of the last fetch: no new fetch, refused
        refused(sign(header("RS256", "key-3"), claims(), otherKeyPair().getPrivate()), "no signing key with kid 'key-3'");
        assertEquals(2, http.count(jwksUrl));
    }

    @Test
    public void algNone() throws Exception {
        refused(b64(header("none", KID).toString()) + "." + b64(claims().toString()) + ".", "not base64url");
        refused(b64(header("none", KID).toString()) + "." + b64(claims().toString()) + ".c2ln", "alg 'none' is not RS256");
    }

    @Test
    public void algHS256WithPublicKeyAsSecret() throws Exception {
        // the classic attack: HMAC "signed" with the public key bytes
        String input = b64(header("HS256", KID).toString()) + "." + b64(claims().toString());
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(keyPair().getPublic().getEncoded(), "HmacSHA256"));
        String sig = Base64.encodeBase64URLSafeString(mac.doFinal(input.getBytes(StandardCharsets.US_ASCII)));
        refused(input + "." + sig, "alg 'HS256' is not RS256");
    }

    @Test
    public void otherAlgs() throws Exception {
        refused(sign(header("RS512", KID), claims(), keyPair().getPrivate()), "alg 'RS512' is not RS256");
        refused(sign(header(null, KID), claims(), keyPair().getPrivate()), "alg 'null' is not RS256");
    }

    @Test
    public void noKid() throws Exception {
        refused(sign(header("RS256", null), claims(), keyPair().getPrivate()), "no kid");
    }

    @Test
    public void critHeader() throws Exception {
        JsonObject h = header("RS256", KID);
        JsonArray crit = new JsonArray();
        crit.add(new JsonPrimitive("exp"));
        h.add("crit", crit);
        refused(sign(h, claims(), keyPair().getPrivate()), "crit");
    }

    @Test
    public void malformed() throws Exception {
        refused("abc.def", "not three parts");
        refused("a.b.c.d.e", "not three parts");
        refused(token(claims()) + "=", "not base64url");
        refused("e30.e30.e30", "alg 'null'");
    }

    @Test
    public void wrongIssuer() throws Exception {
        JsonObject c = claims();
        c.addProperty("iss", ISSUER + "/");
        refused(token(c), "iss");
        c.addProperty("iss", "https://evil.okta.example");
        refused(token(c), "iss");
        c.remove("iss");
        refused(token(c), "iss");
    }

    @Test
    public void wrongAudience() throws Exception {
        JsonObject c = claims();
        c.addProperty("aud", "someone-else");
        refused(token(c), "aud");
        c.remove("aud");
        refused(token(c), "aud");
    }

    @Test
    public void multipleAudiencesNeedAzp() throws Exception {
        JsonObject c = claims();
        JsonArray aud = new JsonArray();
        aud.add(new JsonPrimitive(CLIENT_ID));
        aud.add(new JsonPrimitive("another-api"));
        c.add("aud", aud);
        refused(token(c), "several audiences and no azp");

        c.addProperty("azp", "another-api");
        refused(token(c), "azp");

        c.addProperty("azp", CLIENT_ID);
        validator.validate(token(c), "n-1");
    }

    @Test
    public void azpMustBeUs() throws Exception {
        JsonObject c = claims();
        c.addProperty("azp", "another-client");
        refused(token(c), "azp");
    }

    @Test
    public void expired() throws Exception {
        JsonObject c = claims();
        c.addProperty("exp", NOW / 1000 - 121);
        refused(token(c), "expired");
        // within the allowed clock skew
        c.addProperty("exp", NOW / 1000 - 60);
        validator.validate(token(c), "n-1");
        c.remove("exp");
        refused(token(c), "no exp");
    }

    @Test
    public void issuedInTheFuture() throws Exception {
        JsonObject c = claims();
        c.addProperty("iat", NOW / 1000 + 121);
        refused(token(c), "iat is in the future");
        c.addProperty("iat", NOW / 1000 + 60);
        validator.validate(token(c), "n-1");
        c.remove("iat");
        refused(token(c), "no iat");
    }

    @Test
    public void wrongNonce() throws Exception {
        try {
            validator.validate(token(claims()), "n-2");
            fail();
        }
        catch (OktaException e) {
            assertTrue(e.getMessage().contains("nonce"));
        }
        JsonObject c = claims();
        c.remove("nonce");
        refused(token(c), "nonce");
    }

    @Test
    public void noSub() throws Exception {
        JsonObject c = claims();
        c.remove("sub");
        refused(token(c), "no sub");
        c.addProperty("sub", "");
        refused(token(c), "no sub");
    }

    @Test
    public void numberWhereStringExpected() throws Exception {
        JsonObject c = claims();
        c.addProperty("iss", 42);
        refused(token(c), "iss");
    }
}
