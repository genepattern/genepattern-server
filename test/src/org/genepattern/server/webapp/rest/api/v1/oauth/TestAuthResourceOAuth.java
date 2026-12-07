/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Matchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import javax.ws.rs.core.MultivaluedHashMap;
import javax.ws.rs.core.MultivaluedMap;
import javax.ws.rs.core.Response;

import org.genepattern.server.webapp.OAuthManager;
import org.genepattern.util.GPConstants;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

/**
 * The OAuth2 authorization and token endpoints: the code is always issued for the logged-in
 * user, redirect URIs are checked, PKCE is enforced, and a code works once.
 */
public class TestAuthResourceOAuth {
    private static final String CB = "http://127.0.0.1:53682/callback";
    private static final String VERIFIER = "dBjftJeZ4CVP-mA4MW9VmgAmCvfnZ4L4-ps9i-ed7kQ";
    private static final String CHALLENGE = "sE1OEszduxxh6gPnWZWLfZjmE_g6WGLxnVxddTdCZEA";

    /** AuthResource with the login redirect replaced (it needs the server's auth plugin) */
    static class TestableAuthResource extends AuthResource {
        int loginRequests = 0;
        @Override
        protected Response requestLogin(HttpServletRequest request, HttpServletResponse servletResponse) throws URISyntaxException {
            loginRequests++;
            return Response.status(302).location(new java.net.URI("/gp/pages/login.jsf")).build();
        }
    }

    private TestableAuthResource resource;

    @Before
    public void setUp() {
        AuthResource.settingsForTest = new OAuthPolicy.Settings(Collections.<String>emptyList(), true, true, false);
        resource = new TestableAuthResource();
    }

    @After
    public void tearDown() {
        AuthResource.settingsForTest = null;
    }

    private static HttpServletRequest request(String sessionUser, String... keysAndValues) {
        final Map<String, String> params = new HashMap<String, String>();
        for (int i = 0; i + 1 < keysAndValues.length; i += 2) params.put(keysAndValues[i], keysAndValues[i + 1]);
        HttpServletRequest req = mock(HttpServletRequest.class);
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute(GPConstants.USERID)).thenReturn(sessionUser);
        when(req.getSession()).thenReturn(session);
        when(req.getParameter(anyString())).thenAnswer(new Answer<String>() {
            public String answer(InvocationOnMock invocation) {
                return params.get((String) invocation.getArguments()[0]);
            }
        });
        return req;
    }

    private Response auth(String sessionUser, String... keysAndValues) throws Exception {
        return resource.authorizationRequest(request(sessionUser, keysAndValues), mock(HttpServletResponse.class));
    }

    private static Map<String, String> query(Response r, boolean fragment) throws Exception {
        String loc = r.getLocation().toString();
        int i = loc.indexOf(fragment ? '#' : '?');
        Map<String, String> map = new HashMap<String, String>();
        if (i < 0) return map;
        for (String kv : loc.substring(i + 1).split("&")) {
            String[] p = kv.split("=", 2);
            map.put(p[0], URLDecoder.decode(p[1], "UTF-8"));
        }
        return map;
    }

    private String codeFor(String sessionUser) throws Exception {
        Response r = auth(sessionUser, "response_type", "code", "client_id", "mcp", "redirect_uri", CB,
                "state", "xyz", "scope", "admin", "code_challenge", CHALLENGE, "code_challenge_method", "S256");
        assertEquals(302, r.getStatus());
        Map<String, String> q = query(r, false);
        assertEquals("xyz", q.get("state"));
        assertNotNull(q.get("code"));
        return q.get("code");
    }

    /** token request with the parameters in the form body (as RFC 6749 says) */
    private Response token(String... keysAndValues) throws Exception {
        MultivaluedMap<String, String> form = new MultivaluedHashMap<String, String>();
        for (int i = 0; i + 1 < keysAndValues.length; i += 2) form.add(keysAndValues[i], keysAndValues[i + 1]);
        return resource.requestToken(request(null), form);
    }

    /** token request with the parameters in the query string (older clients) */
    private Response tokenFromQuery(String... keysAndValues) throws Exception {
        return resource.requestToken(request(null, keysAndValues), new MultivaluedHashMap<String, String>());
    }

    private static String error(Response r) throws Exception {
        return new JSONObject((String) r.getEntity()).getString("error");
    }

    @Test
    public void notLoggedIn_sentToLogin_noCode() throws Exception {
        Response r = auth(null, "response_type", "code", "client_id", "mcp", "redirect_uri", CB,
                "scope", "admin", "code_challenge", CHALLENGE, "code_challenge_method", "S256");
        assertEquals(1, resource.loginRequests);
        assertEquals("/gp/pages/login.jsf", r.getLocation().toString());
    }

    @Test
    public void disallowedRedirect_400_noRedirect_evenBeforeLogin() throws Exception {
        Response r = auth(null, "response_type", "code", "client_id", "mcp", "redirect_uri", "https://evil.example.com/cb");
        assertEquals(400, r.getStatus());
        assertNull(r.getLocation());
        assertEquals(0, resource.loginRequests);
        r = auth("alice", "response_type", "token", "client_id", "mcp", "redirect_uri", "https://evil.example.com/cb", "scope", "admin");
        assertEquals(400, r.getStatus());
        assertNull(r.getLocation());
    }

    @Test
    public void missingClientId_400() throws Exception {
        assertEquals(400, auth("alice", "response_type", "code", "redirect_uri", CB).getStatus());
    }

    @Test
    public void codeIsForTheLoggedInUser_notTheScopeOrUsernameParameter() throws Exception {
        String code = codeFor("alice");
        Response r = token("grant_type", "authorization_code", "code", code, "client_id", "mcp",
                "redirect_uri", CB, "code_verifier", VERIFIER, "username", "admin");
        assertEquals(200, r.getStatus());
        JSONObject json = new JSONObject((String) r.getEntity());
        assertEquals("Bearer", json.getString("token_type"));
        assertEquals("alice", OAuthManager.instance().getUsernameFromToken(json.getString("access_token")));
    }

    @Test
    public void codeWorksOnce() throws Exception {
        String code = codeFor("alice");
        String[] exchange = {"grant_type", "authorization_code", "code", code, "client_id", "mcp", "redirect_uri", CB, "code_verifier", VERIFIER};
        assertEquals(200, token(exchange).getStatus());
        Response again = token(exchange);
        assertEquals(400, again.getStatus());
        assertEquals("invalid_grant", error(again));
    }

    @Test
    public void wrongVerifier_refused_andCodeIsUsedUp() throws Exception {
        String code = codeFor("alice");
        Response r = token("grant_type", "authorization_code", "code", code, "client_id", "mcp", "redirect_uri", CB,
                "code_verifier", "x" + VERIFIER.substring(1));
        assertEquals("invalid_grant", error(r));
        r = token("grant_type", "authorization_code", "code", code, "client_id", "mcp", "redirect_uri", CB, "code_verifier", VERIFIER);
        assertEquals("invalid_grant", error(r));
    }

    @Test
    public void redirectOrClientMismatch_refused() throws Exception {
        Response r = token("grant_type", "authorization_code", "code", codeFor("alice"), "client_id", "mcp",
                "redirect_uri", "http://127.0.0.1:1/other", "code_verifier", VERIFIER);
        assertEquals("invalid_grant", error(r));
        r = token("grant_type", "authorization_code", "code", codeFor("alice"), "client_id", "other",
                "redirect_uri", CB, "code_verifier", VERIFIER);
        assertEquals("invalid_grant", error(r));
    }

    @Test
    public void pkceRequired() throws Exception {
        Response r = auth("alice", "response_type", "code", "client_id", "mcp", "redirect_uri", CB, "state", "s");
        Map<String, String> q = query(r, false);
        assertEquals("invalid_request", q.get("error"));
        assertEquals("s", q.get("state"));
        assertNull(q.get("code"));
        r = auth("alice", "response_type", "code", "client_id", "mcp", "redirect_uri", CB,
                "code_challenge", VERIFIER, "code_challenge_method", "plain");
        assertEquals("invalid_request", query(r, false).get("error"));
    }

    @Test
    public void pkceOptionalWhenConfigured() throws Exception {
        AuthResource.settingsForTest = new OAuthPolicy.Settings(Collections.<String>emptyList(), true, false, false);
        Response r = auth("alice", "response_type", "code", "client_id", "nb", "redirect_uri", CB);
        String code = query(r, false).get("code");
        assertNotNull(code);
        r = token("grant_type", "authorization_code", "code", code, "client_id", "nb", "redirect_uri", CB);
        assertEquals(200, r.getStatus());
    }

    @Test
    public void implicitFlowOffByDefault() throws Exception {
        Response r = auth("alice", "response_type", "token", "client_id", "mcp", "redirect_uri", CB, "scope", "admin");
        assertEquals("unsupported_response_type", query(r, true).get("error"));
        assertNull(query(r, true).get("access_token"));
    }

    @Test
    public void implicitFlowWhenEnabled_tokenForLoggedInUser_inFragment() throws Exception {
        AuthResource.settingsForTest = new OAuthPolicy.Settings(Collections.<String>emptyList(), true, true, true);
        Response r = auth("alice", "response_type", "token", "client_id", "mcp", "redirect_uri", CB, "scope", "admin");
        String token = query(r, true).get("access_token");
        assertEquals("alice", OAuthManager.instance().getUsernameFromToken(token));
        assertTrue(query(r, false).isEmpty() || !query(r, false).containsKey("access_token"));
    }

    @Test
    public void queryParametersStillAccepted() throws Exception {
        String code = codeFor("alice");
        Response r = tokenFromQuery("grant_type", "authorization_code", "code", code, "client_id", "mcp",
                "redirect_uri", CB, "code_verifier", VERIFIER);
        assertEquals(200, r.getStatus());
        assertEquals("invalid_request", error(tokenFromQuery("grant_type", "password", "username", "alice")));
    }

    @Test
    public void passwordGrantNeedsBothFields() throws Exception {
        Response r = token("grant_type", "password", "username", "alice");
        assertEquals("invalid_request", error(r));
    }

    @Test
    public void unknownGrant() throws Exception {
        assertEquals("unsupported_grant_type", error(token("grant_type", "client_credentials")));
        assertEquals("unsupported_grant_type", error(token("grant_type", "refresh_token")));
    }
}
