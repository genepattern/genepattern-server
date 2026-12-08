/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import static org.genepattern.junitutil.OktaTestSupport.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import javax.servlet.http.HttpServletResponse;

import org.genepattern.junitutil.OktaTestSupport.Browser;
import org.genepattern.junitutil.OktaTestSupport.FakeHttp;
import org.genepattern.junitutil.OktaTestSupport.TestClock;
import org.genepattern.server.auth.AuthenticationException;
import org.junit.Before;
import org.junit.Test;

/** The plugin: Okta sessions, okta.local.login, and sign-out. */
public class TestOktaAuthentication {
    private Map<String, String> config;
    private FakeHttp http;
    private Set<String> admins;
    private Set<String> checkedPasswords;
    private boolean passwordRequired = true;
    private OktaAuthentication plugin;

    @Before
    public void setUp() throws Exception {
        config = config();
        http = fakeOkta();
        admins = new HashSet<String>();
        admins.add("admin");
        checkedPasswords = new HashSet<String>();
        plugin = new OktaAuthentication() {
            @Override
            protected OktaSettings settings() {
                return currentSettings();
            }

            @Override
            protected boolean passwordRequired() {
                return passwordRequired;
            }

            @Override
            protected boolean isAdmin(String userId) {
                return admins.contains(userId);
            }

            @Override
            protected boolean checkPassword(String user, byte[] password) throws AuthenticationException {
                checkedPasswords.add(user);
                if (!"right".equals(new String(password))) {
                    throw new AuthenticationException(AuthenticationException.Type.INVALID_CREDENTIALS, "wrong password");
                }
                return true;
            }

            @Override
            protected OktaDiscovery discovery(OktaSettings s) {
                return new OktaDiscovery(s.issuer, http, new TestClock());
            }
        };
    }

    private OktaSettings currentSettings() {
        return settings(config, null);
    }

    private void refused(String user, String password) {
        try {
            plugin.authenticate(user, password.getBytes());
            fail(user + " should be refused");
        }
        catch (AuthenticationException e) {
            assertEquals(AuthenticationException.Type.INVALID_CREDENTIALS, e.getType());
        }
    }

    @Test
    public void oktaSessionIsLoggedIn() throws Exception {
        Browser b = new Browser();
        b.newSession().setAttribute(OktaLoginFlow.ATTR_USERNAME, "jdoe");
        assertEquals("jdoe", plugin.authenticate(b.request(), mock(HttpServletResponse.class)));
    }

    @Test
    public void localLoginAdminsByDefault() throws Exception {
        assertTrue(plugin.authenticate("admin", "right".getBytes()));
        refused("admin", "wrong");
        refused("jdoe", "right");
        refused("jdoe", "wrong");
    }

    @Test
    public void localLoginAll() throws Exception {
        config.put(OktaSettings.PROP_LOCAL_LOGIN, "all");
        assertTrue(plugin.authenticate("admin", "right".getBytes()));
        assertTrue(plugin.authenticate("jdoe", "right".getBytes()));
        refused("jdoe", "wrong");
    }

    @Test
    public void localLoginNone() throws Exception {
        config.put(OktaSettings.PROP_LOCAL_LOGIN, "none");
        refused("admin", "right");
        refused("jdoe", "right");
        assertTrue("passwords aren't even checked", checkedPasswords.isEmpty());
    }

    @Test
    public void noPasswordSignInWithoutRequirePassword() throws Exception {
        // require.password=false would let a bare user name in: refused whatever okta.local.login says
        passwordRequired = false;
        refused("admin", "right");
        config.put(OktaSettings.PROP_LOCAL_LOGIN, "all");
        refused("jdoe", "right");
        assertTrue("passwords aren't even checked", checkedPasswords.isEmpty());
    }

    @Test
    public void loginFormFollowsTheSameRule() throws Exception {
        // the login form posts username and password; no Okta session
        Browser b = new Browser();
        b.params.put("username", "jdoe");
        b.params.put("password", "right");
        try {
            plugin.authenticate(b.request(), mock(HttpServletResponse.class));
            fail();
        }
        catch (AuthenticationException e) {
            assertEquals(AuthenticationException.Type.INVALID_CREDENTIALS, e.getType());
        }
    }

    @Test
    public void signOutToSignedOutPage() throws Exception {
        Browser b = new Browser();
        b.newSession().setAttribute(OktaLoginFlow.ATTR_USERNAME, "jdoe");
        b.attributes.put(OktaLoginFlow.ATTR_SUB, "00uJDOE");
        b.attributes.put(OktaLoginFlow.ATTR_ID_TOKEN, "id.token.value");
        plugin.logout("jdoe", b.request(), mock(HttpServletResponse.class));
        assertEquals("/gp/signedOut.jsp", b.requestAttributes.get("redirectTo"));
        assertNull(b.attributes.get(OktaLoginFlow.ATTR_USERNAME));
        assertNull(b.attributes.get(OktaLoginFlow.ATTR_SUB));
        assertNull(b.attributes.get(OktaLoginFlow.ATTR_ID_TOKEN));
    }

    @Test
    public void singleLogout() throws Exception {
        config.put(OktaSettings.PROP_SINGLE_LOGOUT, "true");
        Browser b = new Browser();
        b.newSession().setAttribute(OktaLoginFlow.ATTR_USERNAME, "jdoe");
        b.attributes.put(OktaLoginFlow.ATTR_ID_TOKEN, "id.token.value");
        plugin.logout("jdoe", b.request(), mock(HttpServletResponse.class));
        String to = (String) b.requestAttributes.get("redirectTo");
        assertTrue(to, to.startsWith(ISSUER + "/oauth2/v1/logout?"));
        Map<String, String> q = query(to);
        assertEquals("id.token.value", q.get("id_token_hint"));
        // from GenePatternURL, never from the request (which came in on http://10.1.2.3:8080)
        assertEquals("https://ittest4.example.org/gp/signedOut.jsp", q.get("post_logout_redirect_uri"));
    }

    @Test
    public void singleLogoutWithoutIdTokenIsLocal() throws Exception {
        // e.g. an admin who signed in with a password
        config.put(OktaSettings.PROP_SINGLE_LOGOUT, "true");
        Browser b = new Browser();
        b.newSession();
        plugin.logout("admin", b.request(), mock(HttpServletResponse.class));
        assertEquals("/gp/signedOut.jsp", b.requestAttributes.get("redirectTo"));
    }

    @Test
    public void singleLogoutFallsBackWhenOktaIsUnreachable() throws Exception {
        config.put(OktaSettings.PROP_SINGLE_LOGOUT, "true");
        http.responses.clear();
        Browser b = new Browser();
        b.newSession().setAttribute(OktaLoginFlow.ATTR_ID_TOKEN, "id.token.value");
        plugin.logout("jdoe", b.request(), mock(HttpServletResponse.class));
        assertEquals("/gp/signedOut.jsp", b.requestAttributes.get("redirectTo"));
    }
}
