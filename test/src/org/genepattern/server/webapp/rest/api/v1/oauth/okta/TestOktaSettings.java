/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import static org.genepattern.junitutil.OktaTestSupport.CLIENT_ID;
import static org.genepattern.junitutil.OktaTestSupport.ISSUER;
import static org.genepattern.junitutil.OktaTestSupport.config;
import static org.genepattern.junitutil.OktaTestSupport.settings;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.genepattern.server.UserAccountManager;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Defaults, the on/off switch and the client secret file. */
public class TestOktaSettings {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void offByDefault() {
        // authentication.class unset: the server's own login, as before
        OktaSettings s = settings(new HashMap<String, String>(), null);
        assertFalse(s.pluginSelected);
        assertFalse(s.isEnabled());
        assertFalse(OktaSettings.isPluginSelected(null));
        assertFalse(OktaSettings.isPluginSelected("org.genepattern.server.webapp.rest.api.v1.oauth.GlobusAuthentication"));
        assertTrue(OktaSettings.isPluginSelected(OktaAuthentication.class.getName()));
    }

    @Test
    public void needsIssuerAndClientId() {
        Map<String, String> m = config();
        assertTrue(settings(m, null).isEnabled());
        m.put(OktaSettings.PROP_ISSUER, "");
        assertFalse(settings(m, null).isEnabled());
        m = config();
        m.remove(OktaSettings.PROP_CLIENT_ID);
        assertFalse(settings(m, null).isEnabled());
        m = config();
        m.remove(UserAccountManager.PROP_AUTHENTICATION_CLASS);
        assertFalse(settings(m, null).isEnabled());
    }

    @Test
    public void defaults() {
        OktaSettings s = settings(config(), new File("/opt/genepattern"));
        assertEquals(ISSUER, s.issuer);
        assertEquals(CLIENT_ID, s.clientId);
        assertEquals("https://ittest4.example.org/gp/oauthokta/callback", s.redirectUri);
        assertEquals(OktaSettings.BASIC, s.tokenAuthMethod);
        assertEquals("openid profile email", s.scopes);
        assertEquals("openid profile email", s.scopesToRequest());
        assertEquals("preferred_username", s.usernameClaim);
        assertEquals("", s.usernameDomain);
        assertEquals("", s.requiredGroup);
        assertEquals("groups", s.groupsClaim);
        assertFalse(s.singleLogout);
        assertEquals("/gp/signedOut.jsp", s.postLogoutPath);
        assertEquals("https://ittest4.example.org/gp/signedOut.jsp", s.postLogoutRedirectUri());
        assertEquals(OktaSettings.LocalLogin.ADMINS, s.localLogin);
        assertEquals(120, s.clockSkewSeconds);
        assertEquals(10, s.httpTimeoutSeconds);
        assertEquals("Sign in with Okta", s.buttonLabel);
        assertFalse(s.allowHttp);
        assertEquals(new File("/opt/genepattern/resources/okta/client-secret"), s.clientSecretFile);
        assertEquals("/gp", s.contextPath());
    }

    @Test
    public void groupsScopeAddedForRequiredGroup() {
        Map<String, String> m = config();
        m.put(OktaSettings.PROP_REQUIRED_GROUP, "genepattern-users");
        assertEquals("openid profile email groups", settings(m, null).scopesToRequest());
        m.put(OktaSettings.PROP_SCOPES, "openid groups email");
        assertEquals("openid groups email", settings(m, null).scopesToRequest());
    }

    @Test
    public void localLogin() {
        Map<String, String> m = config();
        m.put(OktaSettings.PROP_LOCAL_LOGIN, "all");
        assertEquals(OktaSettings.LocalLogin.ALL, settings(m, null).localLogin);
        m.put(OktaSettings.PROP_LOCAL_LOGIN, "NONE");
        assertEquals(OktaSettings.LocalLogin.NONE, settings(m, null).localLogin);
        m.put(OktaSettings.PROP_LOCAL_LOGIN, "everyone");
        assertEquals("a typo is the safe default", OktaSettings.LocalLogin.ADMINS, settings(m, null).localLogin);
    }

    @Test
    public void badValuesFallBackToDefaults() {
        Map<String, String> m = config();
        m.put(OktaSettings.PROP_TOKEN_AUTH_METHOD, "private_key_jwt");
        m.put(OktaSettings.PROP_POST_LOGOUT_URL, "https://evil.example/");
        m.put(OktaSettings.PROP_CLOCK_SKEW, "two minutes");
        OktaSettings s = settings(m, null);
        assertEquals(OktaSettings.BASIC, s.tokenAuthMethod);
        assertEquals("/gp/signedOut.jsp", s.postLogoutPath);
        assertEquals(120, s.clockSkewSeconds);
    }

    @Test
    public void explicitValues() {
        Map<String, String> m = config();
        m.put(OktaSettings.PROP_REDIRECT_URI, "https://gp.example.org/gp/oauthokta/callback");
        m.put(OktaSettings.PROP_TOKEN_AUTH_METHOD, OktaSettings.POST);
        m.put(OktaSettings.PROP_SINGLE_LOGOUT, "true");
        m.put(OktaSettings.PROP_POST_LOGOUT_URL, "/gp/pages/login.jsf");
        m.put(OktaSettings.PROP_CLIENT_SECRET_FILE, "/etc/okta/secret");
        OktaSettings s = settings(m, new File("/opt/genepattern"));
        assertEquals("https://gp.example.org/gp/oauthokta/callback", s.redirectUri);
        assertEquals(OktaSettings.POST, s.tokenAuthMethod);
        assertTrue(s.singleLogout);
        assertEquals("https://ittest4.example.org/gp/pages/login.jsf", s.postLogoutRedirectUri());
        assertEquals(new File("/etc/okta/secret"), s.clientSecretFile);
    }

    @Test
    public void secretFileFolderWithoutGenePatternHome() {
        assertEquals(new File("/opt/genepattern"), OktaSettings.baseDir(new File("/opt/genepattern"), new File("/elsewhere/resources")));
        // GENEPATTERN_HOME not set (servers first installed with 3.9.1 or earlier, the Docker image)
        assertEquals(new File("/opt/genepattern"), OktaSettings.baseDir(null, new File("/opt/genepattern/resources")));
        assertEquals(null, OktaSettings.baseDir(null, null));
    }

    @Test
    public void clientSecretFromFile() throws Exception {
        File home = tmp.newFolder("gphome");
        File dir = new File(home, "resources/okta");
        assertTrue(dir.mkdirs());
        OktaSettings s = settings(config(), home);
        try {
            s.readClientSecret();
            fail("no file yet");
        }
        catch (OktaException e) {
            assertTrue(e.getMessage().contains("can't read the client secret file"));
            assertEquals(500, e.getStatus());
        }

        FileOutputStream out = new FileOutputStream(new File(dir, "client-secret"));
        out.write("not-a-real-secret\n".getBytes(StandardCharsets.UTF_8));
        out.close();
        assertEquals("not-a-real-secret", s.readClientSecret());

        out = new FileOutputStream(new File(dir, "client-secret"));
        out.write("  \n".getBytes(StandardCharsets.UTF_8));
        out.close();
        try {
            s.readClientSecret();
            fail("empty file");
        }
        catch (OktaException e) {
            assertTrue(e.getMessage().contains("is empty"));
        }
    }
}
