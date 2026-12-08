/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.junitutil;

import static org.mockito.Matchers.any;
import static org.mockito.Matchers.anyBoolean;
import static org.mockito.Matchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

import org.apache.commons.codec.binary.Base64;
import org.genepattern.server.UserAccountManager;
import org.genepattern.server.auth.AuthenticationException;
import org.genepattern.server.webapp.rest.api.v1.oauth.okta.OktaAccountLinker;
import org.genepattern.server.webapp.rest.api.v1.oauth.okta.OktaAuthentication;
import org.genepattern.server.webapp.rest.api.v1.oauth.okta.OktaClock;
import org.genepattern.server.webapp.rest.api.v1.oauth.okta.OktaHttp;
import org.genepattern.server.webapp.rest.api.v1.oauth.okta.OktaSettings;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/** Test RSA keys, hand-made ID tokens, a fake Okta, a fake account store and mock sessions. */
public class OktaTestSupport {
    public static final String ISSUER = "https://sbp.okta.example";
    public static final String CLIENT_ID = "0oaTESTCLIENT";
    public static final String GP_URL = "https://ittest4.example.org/gp/";
    public static final String KID = "key-1";
    public static final long NOW = 1800000000000L; // fixed test time, ms

    private static KeyPair keyPair;
    private static KeyPair otherKeyPair;

    public static synchronized KeyPair keyPair() throws Exception {
        if (keyPair == null) keyPair = newKeyPair();
        return keyPair;
    }

    public static synchronized KeyPair otherKeyPair() throws Exception {
        if (otherKeyPair == null) otherKeyPair = newKeyPair();
        return otherKeyPair;
    }

    private static KeyPair newKeyPair() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return g.generateKeyPair();
    }

    /** A settable clock */
    public static class TestClock implements OktaClock {
        public long now = NOW;

        public long millis() {
            return now;
        }
    }

    // ---- tokens ----

    public static String b64(String s) {
        return Base64.encodeBase64URLSafeString(s.getBytes(StandardCharsets.UTF_8));
    }

    public static JsonObject header(String alg, String kid) {
        JsonObject h = new JsonObject();
        if (alg != null) h.addProperty("alg", alg);
        if (kid != null) h.addProperty("kid", kid);
        return h;
    }

    /** Valid claims for NOW, nonce "n-1", user jdoe@sbpdiscovery.org */
    public static JsonObject claims() {
        JsonObject c = new JsonObject();
        c.addProperty("iss", ISSUER);
        c.addProperty("aud", CLIENT_ID);
        c.addProperty("sub", "00uJDOE");
        c.addProperty("iat", NOW / 1000 - 10);
        c.addProperty("exp", NOW / 1000 + 3600);
        c.addProperty("nonce", "n-1");
        c.addProperty("preferred_username", "jdoe@sbpdiscovery.org");
        c.addProperty("email", "jdoe@sbpdiscovery.org");
        JsonArray groups = new JsonArray();
        groups.add(new JsonPrimitive("Everyone"));
        groups.add(new JsonPrimitive("genepattern-users"));
        c.add("groups", groups);
        return c;
    }

    public static String sign(JsonObject header, JsonObject claims, PrivateKey key) throws Exception {
        String input = b64(header.toString()) + "." + b64(claims.toString());
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(key);
        s.update(input.getBytes(StandardCharsets.US_ASCII));
        return input + "." + Base64.encodeBase64URLSafeString(s.sign());
    }

    public static String token(JsonObject claims) throws Exception {
        return sign(header("RS256", KID), claims, keyPair().getPrivate());
    }

    public static String jwks(String kid, RSAPublicKey key) {
        JsonObject k = new JsonObject();
        k.addProperty("kty", "RSA");
        k.addProperty("alg", "RS256");
        k.addProperty("use", "sig");
        k.addProperty("kid", kid);
        k.addProperty("n", Base64.encodeBase64URLSafeString(unsigned(key.getModulus().toByteArray())));
        k.addProperty("e", Base64.encodeBase64URLSafeString(unsigned(key.getPublicExponent().toByteArray())));
        JsonArray a = new JsonArray();
        a.add(k);
        JsonObject o = new JsonObject();
        o.add("keys", a);
        return o.toString();
    }

    private static byte[] unsigned(byte[] b) {
        if (b.length > 1 && b[0] == 0) {
            byte[] c = new byte[b.length - 1];
            System.arraycopy(b, 1, c, 0, c.length);
            return c;
        }
        return b;
    }

    public static String discoveryDoc(String issuer) {
        JsonObject o = new JsonObject();
        o.addProperty("issuer", issuer);
        o.addProperty("authorization_endpoint", issuer + "/oauth2/v1/authorize");
        o.addProperty("token_endpoint", issuer + "/oauth2/v1/token");
        o.addProperty("jwks_uri", issuer + "/oauth2/v1/keys");
        o.addProperty("end_session_endpoint", issuer + "/oauth2/v1/logout");
        return o.toString();
    }

    // ---- fake Okta ----

    /** OktaHttp answering from a map of URL to response, and recording every request. */
    public static class FakeHttp extends OktaHttp {
        public final Map<String, Response> responses = new HashMap<String, Response>();
        public final List<String> gets = new ArrayList<String>();
        public String postUrl;
        public Map<String, String> postForm;
        public String basicUser;
        public String basicPassword;

        public FakeHttp() {
            super(10, false);
        }

        @Override
        public Response get(String url) throws IOException {
            checkUrl(url);
            gets.add(url);
            Response r = responses.get(url);
            if (r == null) throw new IOException("no route to " + url);
            return r;
        }

        @Override
        public Response postForm(String url, Map<String, String> form, String basicUser, String basicPassword) throws IOException {
            checkUrl(url);
            this.postUrl = url;
            this.postForm = form;
            this.basicUser = basicUser;
            this.basicPassword = basicPassword;
            Response r = responses.get(url);
            if (r == null) throw new IOException("no route to " + url);
            return r;
        }

        public int count(String url) {
            int n = 0;
            for (String g : gets) {
                if (g.equals(url)) n++;
            }
            return n;
        }
    }

    /** A fake Okta at ISSUER, signing with keyPair() as KID. */
    public static FakeHttp fakeOkta() throws Exception {
        FakeHttp http = new FakeHttp();
        http.responses.put(ISSUER + "/.well-known/openid-configuration", new OktaHttp.Response(200, discoveryDoc(ISSUER)));
        http.responses.put(ISSUER + "/oauth2/v1/keys", new OktaHttp.Response(200, jwks(KID, (RSAPublicKey) keyPair().getPublic())));
        return http;
    }

    public static void tokenResponse(FakeHttp http, String idToken) {
        JsonObject o = new JsonObject();
        o.addProperty("access_token", "at-not-used");
        o.addProperty("token_type", "Bearer");
        o.addProperty("id_token", idToken);
        http.responses.put(ISSUER + "/oauth2/v1/token", new OktaHttp.Response(200, o.toString()));
    }

    // ---- settings ----

    public static Map<String, String> config() {
        Map<String, String> m = new HashMap<String, String>();
        m.put(UserAccountManager.PROP_AUTHENTICATION_CLASS, OktaAuthentication.class.getName());
        m.put(OktaSettings.PROP_ISSUER, ISSUER);
        m.put(OktaSettings.PROP_CLIENT_ID, CLIENT_ID);
        return m;
    }

    public static OktaSettings settings(final Map<String, String> m, File gpHome) {
        return new OktaSettings(new OktaSettings.Source() {
            public String get(String key) {
                return m.get(key);
            }
        }, GP_URL, gpHome);
    }

    // ---- accounts ----

    /** Accounts in memory; validates user names with GenePattern's real rules. */
    public static class FakeStore implements OktaAccountLinker.AccountStore {
        public final Map<String, Map<String, String>> users = new HashMap<String, Map<String, String>>();
        public final Map<String, String> emails = new HashMap<String, String>();
        public final Map<String, String> passwords = new HashMap<String, String>();
        public int commits = 0;

        public void commit() {
            commits++;
        }

        public void add(String userId) {
            users.put(userId, new HashMap<String, String>());
        }

        public String findUserId(String username) {
            for (String id : users.keySet()) {
                if (id.equalsIgnoreCase(username)) return id;
            }
            return null;
        }

        public String getProperty(String userId, String key) {
            return users.get(userId).get(key);
        }

        public void setProperty(String userId, String key, String value) {
            users.get(userId).put(key, value);
        }

        public void createUser(String userId, String password, String email) throws AuthenticationException {
            if (findUserId(userId) != null) throw new AuthenticationException(AuthenticationException.Type.INVALID_USERNAME, "exists");
            add(userId);
            emails.put(userId, email);
            passwords.put(userId, password);
        }

        public void validateUsername(String username) throws AuthenticationException {
            UserAccountManager.validateUsername(null, username);
        }
    }

    // ---- servlet mocks ----

    /** Mock sessions backed by maps; getSession(true) after invalidate() makes a new one. */
    public static class Browser {
        public final Map<String, String> params = new HashMap<String, String>();
        public final Map<String, Object> requestAttributes = new HashMap<String, Object>();
        public HttpSession session;
        public Map<String, Object> attributes;
        public boolean invalidated;
        public int sessionsCreated = 0;

        public HttpSession newSession() {
            final Map<String, Object> attrs = new HashMap<String, Object>();
            final HttpSession s = mock(HttpSession.class);
            when(s.getAttribute(anyString())).thenAnswer(new Answer<Object>() {
                public Object answer(InvocationOnMock i) {
                    return attrs.get(i.getArguments()[0]);
                }
            });
            doAnswer(new Answer<Object>() {
                public Object answer(InvocationOnMock i) {
                    attrs.put((String) i.getArguments()[0], i.getArguments()[1]);
                    return null;
                }
            }).when(s).setAttribute(anyString(), any());
            doAnswer(new Answer<Object>() {
                public Object answer(InvocationOnMock i) {
                    attrs.remove(i.getArguments()[0]);
                    return null;
                }
            }).when(s).removeAttribute(anyString());
            doAnswer(new Answer<Object>() {
                public Object answer(InvocationOnMock i) {
                    attrs.clear();
                    if (session == s) {
                        session = null;
                        invalidated = true;
                    }
                    return null;
                }
            }).when(s).invalidate();
            session = s;
            attributes = attrs;
            sessionsCreated++;
            return s;
        }

        /** A request on a host and port other than GenePatternURL's, as Tomcat sees it behind Caddy. */
        public HttpServletRequest request() {
            HttpServletRequest req = mock(HttpServletRequest.class);
            when(req.getContextPath()).thenReturn("/gp");
            when(req.getServerName()).thenReturn("10.1.2.3");
            when(req.getServerPort()).thenReturn(8080);
            when(req.getScheme()).thenReturn("http");
            when(req.getRequestURL()).thenReturn(new StringBuffer("http://10.1.2.3:8080/gp/oauthokta"));
            when(req.getParameter(anyString())).thenAnswer(new Answer<String>() {
                public String answer(InvocationOnMock i) {
                    return params.get(i.getArguments()[0]);
                }
            });
            when(req.getSession()).thenAnswer(new Answer<HttpSession>() {
                public HttpSession answer(InvocationOnMock i) {
                    return session != null ? session : newSession();
                }
            });
            when(req.getSession(anyBoolean())).thenAnswer(new Answer<HttpSession>() {
                public HttpSession answer(InvocationOnMock i) {
                    boolean create = (Boolean) i.getArguments()[0];
                    if (session == null && create) return newSession();
                    return session;
                }
            });
            doAnswer(new Answer<Object>() {
                public Object answer(InvocationOnMock i) {
                    requestAttributes.put((String) i.getArguments()[0], i.getArguments()[1]);
                    return null;
                }
            }).when(req).setAttribute(anyString(), any());
            return req;
        }
    }

    /** Query parameters of a URL, decoded. */
    public static Map<String, String> query(String url) throws Exception {
        Map<String, String> map = new HashMap<String, String>();
        int i = url.indexOf('?');
        if (i < 0) return map;
        for (String kv : url.substring(i + 1).split("&")) {
            String[] p = kv.split("=", 2);
            map.put(p[0], java.net.URLDecoder.decode(p.length > 1 ? p[1] : "", "UTF-8"));
        }
        return map;
    }
}
