/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import static org.genepattern.junitutil.OktaTestSupport.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.genepattern.junitutil.OktaTestSupport.Browser;
import org.genepattern.junitutil.OktaTestSupport.FakeHttp;
import org.genepattern.junitutil.OktaTestSupport.FakeStore;
import org.genepattern.junitutil.OktaTestSupport.TestClock;
import org.genepattern.server.webapp.rest.api.v1.oauth.OAuthPolicy;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.JsonObject;

/** The whole sign-in, against a fake Okta: authorization request, callback, token request, account, session. */
public class TestOktaLoginFlow {
    private static final String SECRET = "test-secret-not-real";
    private static final String AUTHORIZE = ISSUER + "/oauth2/v1/authorize";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Map<String, String> config;
    private FakeHttp http;
    private FakeStore store;
    private TestClock clock;
    private Browser browser;

    @Before
    public void setUp() throws Exception {
        File secret = tmp.newFile("client-secret");
        FileOutputStream out = new FileOutputStream(secret);
        out.write((SECRET + "\n").getBytes(StandardCharsets.UTF_8));
        out.close();
        config = config();
        config.put(OktaSettings.PROP_CLIENT_SECRET_FILE, secret.getAbsolutePath());
        http = fakeOkta();
        store = new FakeStore();
        clock = new TestClock();
        browser = new Browser();
    }

    private OktaDiscovery discovery;

    /** a flow with the current settings; the discovery cache is shared, as on the server */
    private OktaLoginFlow flow() {
        if (discovery == null) discovery = new OktaDiscovery(ISSUER, http, clock);
        return new OktaLoginFlow(settings(config, null), discovery, http, new OktaAccountLinker(store), clock);
    }

    /** GET /oauthokta with these parameters; returns the authorization request's parameters. */
    private Map<String, String> start(String... params) throws Exception {
        browser.params.clear();
        for (int i = 0; i + 1 < params.length; i += 2) browser.params.put(params[i], params[i + 1]);
        String location = flow().start(browser.request());
        assertTrue(location, location.startsWith(AUTHORIZE + "?"));
        return query(location);
    }

    /** Okta's redirect back with code and state, signing the given claims (nonce from the request). */
    private OktaLoginFlow.Result callback(Map<String, String> authz, JsonObject claims, String... extraParams) throws Exception {
        claims.addProperty("nonce", authz.get("nonce"));
        tokenResponse(http, token(claims));
        browser.params.clear();
        browser.params.put("code", "auth-code-1");
        browser.params.put("state", authz.get("state"));
        for (int i = 0; i + 1 < extraParams.length; i += 2) browser.params.put(extraParams[i], extraParams[i + 1]);
        return flow().finish(browser.request());
    }

    private OktaException callbackRefused(Map<String, String> authz, JsonObject claims) throws Exception {
        try {
            callback(authz, claims);
            fail("expected refusal");
            return null;
        }
        catch (OktaException e) {
            return e;
        }
    }

    @Test
    public void authorizationRequest() throws Exception {
        Map<String, String> q = start();
        assertEquals(CLIENT_ID, q.get("client_id"));
        assertEquals("code", q.get("response_type"));
        assertEquals("query", q.get("response_mode"));
        // from GenePatternURL, not from the request (which came in on http://10.1.2.3:8080)
        assertEquals("https://ittest4.example.org/gp/oauthokta/callback", q.get("redirect_uri"));
        assertEquals("openid profile email", q.get("scope"));
        assertEquals("S256", q.get("code_challenge_method"));
        assertEquals(43, q.get("state").length());
        assertEquals(43, q.get("nonce").length());
        assertTrue(OAuthPolicy.isValidS256Challenge(q.get("code_challenge")));
        assertFalse(q.get("state").equals(q.get("nonce")));

        // the verifier kept in the session matches the challenge
        OktaPendingLogins pl = (OktaPendingLogins) browser.attributes.get(OktaPendingLogins.SESSION_KEY);
        OktaPendingLogins.Pending p = pl.take(q.get("state"), clock.now);
        assertTrue(OAuthPolicy.verifyPkce(p.verifier, q.get("code_challenge")));
        assertEquals(q.get("nonce"), p.nonce);
    }

    @Test
    public void groupsScopeWhenAGroupIsRequired() throws Exception {
        config.put(OktaSettings.PROP_REQUIRED_GROUP, "genepattern-users");
        assertEquals("openid profile email groups", start().get("scope"));
    }

    @Test
    public void oktaStartedSignIn() throws Exception {
        // iss matching, different or absent: always a normal sign-in with okta.issuer
        assertNotNull(start("iss", ISSUER).get("state"));
        assertNotNull(start("iss", "https://evil.okta.example").get("state"));
        assertNotNull(start().get("state"));
        assertEquals(1, http.count(ISSUER + "/.well-known/openid-configuration"));
        assertEquals(0, http.count("https://evil.okta.example/.well-known/openid-configuration"));
    }

    @Test
    public void fullSignIn() throws Exception {
        browser.newSession().setAttribute("origin", "/gp/pages/index.jsf?lsid=ConvertLineEndings");
        Map<String, String> authz = start();
        Object firstSession = browser.session;

        OktaLoginFlow.Result r = callback(authz, claims());
        assertEquals("jdoe@sbpdiscovery.org", r.userId);
        assertEquals("/gp/pages/index.jsf?lsid=ConvertLineEndings", r.returnAddress);

        // token request: same redirect_uri, the verifier, client_secret_basic
        assertEquals(ISSUER + "/oauth2/v1/token", http.postUrl);
        assertEquals("authorization_code", http.postForm.get("grant_type"));
        assertEquals("auth-code-1", http.postForm.get("code"));
        assertEquals("https://ittest4.example.org/gp/oauthokta/callback", http.postForm.get("redirect_uri"));
        assertTrue(OAuthPolicy.verifyPkce(http.postForm.get("code_verifier"), authz.get("code_challenge")));
        assertEquals(CLIENT_ID, http.basicUser);
        assertEquals(SECRET, http.basicPassword);
        assertNull(http.postForm.get("client_secret"));

        // a new session with the okta attributes, and nothing from the old one
        assertTrue(browser.session != firstSession);
        assertEquals("jdoe@sbpdiscovery.org", browser.attributes.get(OktaLoginFlow.ATTR_USERNAME));
        assertEquals("00uJDOE", browser.attributes.get(OktaLoginFlow.ATTR_SUB));
        assertEquals("jdoe@sbpdiscovery.org", browser.attributes.get(OktaLoginFlow.ATTR_EMAIL));
        assertNull("id_token kept only for single logout", browser.attributes.get(OktaLoginFlow.ATTR_ID_TOKEN));
        assertNull(browser.attributes.get("origin"));
        assertNull(browser.attributes.get(OktaPendingLogins.SESSION_KEY));

        // and the account
        assertEquals("00uJDOE", store.getProperty("jdoe@sbpdiscovery.org", OktaAccountLinker.PROP_SUB));
    }

    @Test
    public void clientSecretPost() throws Exception {
        config.put(OktaSettings.PROP_TOKEN_AUTH_METHOD, OktaSettings.POST);
        callback(start(), claims());
        assertNull(http.basicUser);
        assertEquals(CLIENT_ID, http.postForm.get("client_id"));
        assertEquals(SECRET, http.postForm.get("client_secret"));
    }

    @Test
    public void idTokenKeptForSingleLogout() throws Exception {
        config.put(OktaSettings.PROP_SINGLE_LOGOUT, "true");
        callback(start(), claims());
        assertNotNull(browser.attributes.get(OktaLoginFlow.ATTR_ID_TOKEN));
    }

    @Test
    public void usernameDomainAndGroup() throws Exception {
        config.put(OktaSettings.PROP_USERNAME_DOMAIN, "sbpdiscovery.org");
        config.put(OktaSettings.PROP_REQUIRED_GROUP, "genepattern-users");
        assertEquals("jdoe", callback(start(), claims()).userId);

        config.put(OktaSettings.PROP_REQUIRED_GROUP, "genepattern-class");
        OktaException e = callbackRefused(start(), claims());
        assertEquals(OktaAccountLinker.NOT_IN_GROUP, e.getUserMessage());
    }

    @Test
    public void accountLinkedToAnotherOktaUserIsRefused() throws Exception {
        store.add("jdoe@sbpdiscovery.org");
        store.setProperty("jdoe@sbpdiscovery.org", OktaAccountLinker.PROP_SUB, "00uSOMEONEELSE");
        OktaException e = callbackRefused(start(), claims());
        assertEquals(OktaAccountLinker.LINKED_TO_OTHER, e.getUserMessage());
        assertNull(browser.attributes.get(OktaLoginFlow.ATTR_USERNAME));
    }

    @Test
    public void stateMissing() throws Exception {
        start();
        browser.params.clear();
        browser.params.put("code", "c");
        expectExpired();
    }

    @Test
    public void stateUnknown() throws Exception {
        start();
        browser.params.clear();
        browser.params.put("code", "c");
        browser.params.put("state", "not-a-state-we-issued");
        expectExpired();
    }

    @Test
    public void stateReused() throws Exception {
        Map<String, String> authz = start();
        callback(authz, claims());
        // the same callback URL again (the new session doesn't have it either way)
        browser.params.put("state", authz.get("state"));
        expectExpired();
    }

    @Test
    public void stateUsedUpEvenWhenTheSignInFails() throws Exception {
        Map<String, String> authz = start();
        JsonObject bad = claims();
        bad.addProperty("aud", "someone-else");
        callbackRefused(authz, bad);
        browser.params.put("state", authz.get("state"));
        expectExpired();
    }

    @Test
    public void stateExpired() throws Exception {
        Map<String, String> authz = start();
        clock.now += OktaPendingLogins.MAX_AGE_MILLIS + 1;
        OktaException e = callbackRefused(authz, claims());
        assertEquals(OktaException.EXPIRED, e.getUserMessage());
    }

    @Test
    public void noSession() throws Exception {
        Map<String, String> authz = start();
        browser.session = null;
        OktaException e = callbackRefused(authz, claims());
        assertEquals(OktaException.EXPIRED, e.getUserMessage());
    }

    private void expectExpired() {
        try {
            flow().finish(browser.request());
            fail();
        }
        catch (OktaException e) {
            assertEquals(400, e.getStatus());
            assertEquals(OktaException.EXPIRED, e.getUserMessage());
        }
    }

    @Test
    public void errorFromOkta() throws Exception {
        Map<String, String> authz = start();
        browser.params.clear();
        browser.params.put("state", authz.get("state"));
        browser.params.put("error", "access_denied");
        browser.params.put("error_description", "User is not assigned to the client application.");
        try {
            flow().finish(browser.request());
            fail();
        }
        catch (OktaException e) {
            assertEquals("Okta did not sign you in: User is not assigned to the client application.", e.getUserMessage());
        }
        // and a crafted error link without our state shows no text from the link
        browser.params.put("state", "forged");
        try {
            flow().finish(browser.request());
            fail();
        }
        catch (OktaException e) {
            assertEquals(OktaException.EXPIRED, e.getUserMessage());
        }
    }

    @Test
    public void tokenRequestRefused() throws Exception {
        Map<String, String> authz = start();
        http.responses.put(ISSUER + "/oauth2/v1/token", new OktaHttp.Response(400, "{\"error\":\"invalid_grant\",\"error_description\":\"bad code\"}"));
        browser.params.clear();
        browser.params.put("code", "c");
        browser.params.put("state", authz.get("state"));
        try {
            flow().finish(browser.request());
            fail();
        }
        catch (OktaException e) {
            assertTrue(e.getMessage().contains("invalid_grant"));
            assertFalse("no code in the log", e.getMessage().contains("code=c"));
        }
    }

    @Test
    public void nonceFromAnotherSignInRefused() throws Exception {
        Map<String, String> tab1 = start();
        Map<String, String> tab2 = start();
        JsonObject c = claims();
        c.addProperty("nonce", tab1.get("nonce"));
        tokenResponse(http, token(c));
        browser.params.clear();
        browser.params.put("code", "c");
        browser.params.put("state", tab2.get("state"));
        try {
            flow().finish(browser.request());
            fail();
        }
        catch (OktaException e) {
            assertTrue(e.getMessage().contains("nonce"));
        }
    }

    // ---- return address: the acceptance tests ----

    @Test
    public void returnsToDeepLink() throws Exception {
        browser.newSession().setAttribute("origin", "/gp/pages/index.jsf?lsid=ConvertLineEndings");
        assertEquals("/gp/pages/index.jsf?lsid=ConvertLineEndings", callback(start(), claims()).returnAddress);
    }

    @Test
    public void returnsToOAuthAuthorizationRequest() throws Exception {
        String auth = "/gp/rest/v1/oauth2/auth?response_type=code&client_id=mcp&redirect_uri=http://127.0.0.1:53682/callback"
                + "&code_challenge=sE1OEszduxxh6gPnWZWLfZjmE_g6WGLxnVxddTdCZEA&code_challenge_method=S256&state=abc";
        browser.newSession().setAttribute("origin", auth);
        assertEquals(auth, callback(start(), claims()).returnAddress);
    }

    @Test
    public void staleForwardNeverWins() throws Exception {
        browser.newSession().setAttribute("origin", "/gp/pages/index.jsf?lsid=ConvertLineEndings");
        // an abandoned sign-in with a forward
        start("forward", "/gp/pages/other.jsf");
        Map<String, String> authz = start();
        // and forward= / origin= added to the callback URL by hand
        OktaLoginFlow.Result r = callback(authz, claims(), "forward", "/gp/pages/other.jsf", "origin", "/gp/pages/other.jsf");
        assertEquals("/gp/pages/index.jsf?lsid=ConvertLineEndings", r.returnAddress);
    }

    @Test
    public void forwardUsedOnlyWithoutOrigin() throws Exception {
        assertEquals("/gp/pages/other.jsf", callback(start("forward", "/gp/pages/other.jsf"), claims()).returnAddress);
    }

    @Test
    public void forwardInCallbackIgnored() throws Exception {
        assertEquals("/gp/pages/index.jsf", callback(start(), claims(), "forward", "/gp/pages/other.jsf").returnAddress);
    }

    @Test
    public void offSiteAddressesGoHome() throws Exception {
        for (String evil : new String[] { "https://evil.example/", "//evil.example/", "/\\evil.example" }) {
            browser = new Browser();
            browser.newSession().setAttribute("origin", evil);
            assertEquals(evil, "/gp/pages/index.jsf", callback(start(), claims()).returnAddress);

            browser = new Browser();
            assertEquals(evil, "/gp/pages/index.jsf", callback(start("forward", evil), claims()).returnAddress);
        }
    }
}
