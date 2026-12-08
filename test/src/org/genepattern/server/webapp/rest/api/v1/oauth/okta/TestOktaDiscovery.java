/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import static org.genepattern.junitutil.OktaTestSupport.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.security.interfaces.RSAPublicKey;

import org.genepattern.junitutil.OktaTestSupport.FakeHttp;
import org.genepattern.junitutil.OktaTestSupport.TestClock;
import org.junit.Test;

import com.google.gson.JsonObject;

/** The OpenID configuration and JWKS: read once, cached, checked. */
public class TestOktaDiscovery {

    @Test
    public void readsAndCachesTheConfiguration() throws Exception {
        FakeHttp http = fakeOkta();
        TestClock clock = new TestClock();
        OktaDiscovery d = new OktaDiscovery(ISSUER, http, clock);
        OktaDiscovery.Metadata md = d.metadata();
        assertEquals(ISSUER + "/oauth2/v1/authorize", md.authorizationEndpoint);
        assertEquals(ISSUER + "/oauth2/v1/token", md.tokenEndpoint);
        assertEquals(ISSUER + "/oauth2/v1/keys", md.jwksUri);
        assertEquals(ISSUER + "/oauth2/v1/logout", md.endSessionEndpoint);
        d.metadata();
        assertEquals(1, http.count(ISSUER + "/.well-known/openid-configuration"));

        // re-read after a day; if that fails, the cached one is kept
        clock.now += OktaDiscovery.METADATA_MAX_AGE_MILLIS;
        http.responses.put(ISSUER + "/.well-known/openid-configuration", new OktaHttp.Response(503, ""));
        assertEquals(md.tokenEndpoint, d.metadata().tokenEndpoint);
        assertEquals(2, http.count(ISSUER + "/.well-known/openid-configuration"));
    }

    @Test
    public void customAuthorizationServerIssuer() throws Exception {
        String issuer = ISSUER + "/oauth2/default";
        FakeHttp http = new FakeHttp();
        http.responses.put(issuer + "/.well-known/openid-configuration", new OktaHttp.Response(200, discoveryDoc(issuer)));
        assertEquals(issuer + "/oauth2/v1/token", new OktaDiscovery(issuer, http, new TestClock()).metadata().tokenEndpoint);
    }

    @Test
    public void issuerMustMatchExactly() throws Exception {
        FakeHttp http = new FakeHttp();
        http.responses.put(ISSUER + "/.well-known/openid-configuration", new OktaHttp.Response(200, discoveryDoc("https://evil.example")));
        try {
            new OktaDiscovery(ISSUER, http, new TestClock()).metadata();
            fail();
        }
        catch (OktaException e) {
            assertTrue(e.getMessage().contains("names issuer 'https://evil.example'"));
            assertEquals(OktaException.UNAVAILABLE, e.getUserMessage());
        }
    }

    @Test
    public void endpointsMustBeHttps() throws Exception {
        FakeHttp http = new FakeHttp();
        JsonObject doc = new com.google.gson.JsonParser().parse(discoveryDoc(ISSUER)).getAsJsonObject();
        doc.addProperty("token_endpoint", "http://sbp.okta.example/oauth2/v1/token");
        http.responses.put(ISSUER + "/.well-known/openid-configuration", new OktaHttp.Response(200, doc.toString()));
        try {
            new OktaDiscovery(ISSUER, http, new TestClock()).metadata();
            fail();
        }
        catch (OktaException e) {
            assertTrue(e.getMessage().contains("token_endpoint"));
        }
    }

    @Test
    public void issuerMustBeHttps() throws Exception {
        try {
            new OktaDiscovery("http://sbp.okta.example", new FakeHttp(), new TestClock()).metadata();
            fail();
        }
        catch (OktaException e) {
            assertTrue(e.getMessage().contains("non-https"));
        }
    }

    @Test
    public void missingEndSessionIsAllowed() throws Exception {
        FakeHttp http = new FakeHttp();
        JsonObject doc = new com.google.gson.JsonParser().parse(discoveryDoc(ISSUER)).getAsJsonObject();
        doc.remove("end_session_endpoint");
        http.responses.put(ISSUER + "/.well-known/openid-configuration", new OktaHttp.Response(200, doc.toString()));
        assertNull(new OktaDiscovery(ISSUER, http, new TestClock()).metadata().endSessionEndpoint);
    }

    @Test
    public void unreachable() throws Exception {
        try {
            new OktaDiscovery(ISSUER, new FakeHttp(), new TestClock()).metadata();
            fail();
        }
        catch (OktaException e) {
            assertEquals(502, e.getStatus());
            assertEquals(OktaException.UNAVAILABLE, e.getUserMessage());
        }
    }

    @Test
    public void jwksFailureIsRetriedOnTheNextSignIn() throws Exception {
        FakeHttp http = fakeOkta();
        String jwksUrl = ISSUER + "/oauth2/v1/keys";
        OktaHttp.Response good = http.responses.get(jwksUrl);
        http.responses.put(jwksUrl, new OktaHttp.Response(500, ""));
        OktaDiscovery d = new OktaDiscovery(ISSUER, http, new TestClock());
        try {
            d.key(KID);
            fail();
        }
        catch (OktaException e) {
            assertEquals(OktaException.UNAVAILABLE, e.getUserMessage());
        }
        http.responses.put(jwksUrl, good);
        assertNotNull(d.key(KID));
    }

    @Test
    public void jwksSkipsKeysThatArentRsaSigningKeys() throws Exception {
        RSAPublicKey pub = (RSAPublicKey) keyPair().getPublic();
        String one = jwks("k", pub);
        JsonObject o = new com.google.gson.JsonParser().parse(one).getAsJsonObject();
        JsonObject k = o.getAsJsonArray("keys").get(0).getAsJsonObject();

        assertEquals(1, OktaDiscovery.parseJwks(o).size());
        k.addProperty("use", "enc");
        assertEquals(0, OktaDiscovery.parseJwks(o).size());
        k.addProperty("use", "sig");
        k.addProperty("alg", "RS512");
        assertEquals(0, OktaDiscovery.parseJwks(o).size());
        k.addProperty("alg", "RS256");
        k.addProperty("kty", "EC");
        assertEquals(0, OktaDiscovery.parseJwks(o).size());
        k.addProperty("kty", "RSA");
        k.addProperty("n", "AQAB"); // a tiny modulus
        assertEquals(0, OktaDiscovery.parseJwks(o).size());
    }
}
