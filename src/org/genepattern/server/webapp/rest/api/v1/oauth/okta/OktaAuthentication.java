/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.io.IOException;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.apache.log4j.Logger;
import org.genepattern.server.UserAccountManager;
import org.genepattern.server.auth.AuthenticationException;
import org.genepattern.server.auth.DefaultGenePatternAuthentication;
import org.genepattern.server.config.GpContext;
import org.genepattern.server.config.ServerConfigurationFactory;
import org.genepattern.server.webapp.OAuthManager;
import org.genepattern.server.webapp.jsf.AuthorizationHelper;
import org.genepattern.server.webapp.rest.api.v1.oauth.OAuthPolicy;

/**
 * Sign in to the GenePattern web UI with Okta (OpenID Connect). Switch on with
 * <pre>
 *   authentication.class: org.genepattern.server.webapp.rest.api.v1.oauth.okta.OktaAuthentication
 * </pre>
 * plus the okta.* settings ({@link OktaSettings}). Modelled on GlobusAuthentication: the
 * callback servlet puts okta.username in the session, and this plugin treats such a session as
 * logged in.
 *
 * Password sign-in (login form, REST basic auth, the OAuth2 password grant) follows
 * okta.local.login: all, admins (GenePattern admin accounts only; the default) or none. It also
 * needs require.password=true: without it GenePattern accepts a user name with no password, so
 * with Okta on, password sign-in is refused altogether.
 */
public class OktaAuthentication extends DefaultGenePatternAuthentication {
    private static final Logger log = Logger.getLogger(OktaAuthentication.class);

    static final String ACCESS_COOKIE = "GenePatternAccess";
    public static final String NO_SELF_REGISTRATION = "Accounts on this server are created by signing in with Okta.";

    /**
     * Is this server's authentication plugin Okta? Then there is no self-registration (the web
     * page or /rest/v1/oauth2/register): otherwise anyone could register a colleague's user name
     * first, and it would be linked to the colleague's Okta account at their first sign-in.
     */
    public static boolean isActive() {
        return UserAccountManager.instance().getAuthentication() instanceof OktaAuthentication;
    }

    protected OktaSettings settings() {
        return OktaSettings.fromConfig();
    }

    /** Is this user a GenePattern admin? Protected for tests. */
    protected boolean isAdmin(String userId) {
        return AuthorizationHelper.adminServer(userId);
    }

    /** require.password. Protected for tests. */
    protected boolean passwordRequired() {
        return ServerConfigurationFactory.instance().isPasswordRequired(GpContext.getServerContext());
    }

    /** The GenePattern password check. Protected for tests. */
    protected boolean checkPassword(String user, byte[] password) throws AuthenticationException {
        return super.authenticate(user, password);
    }

    @Override
    public String authenticate(HttpServletRequest request, HttpServletResponse response) throws AuthenticationException {
        HttpSession session = request.getSession(false);
        String oktaUser = session == null ? null : (String) session.getAttribute(OktaLoginFlow.ATTR_USERNAME);
        if (oktaUser != null) {
            return oktaUser;
        }
        // the login form, subject to okta.local.login (see authenticate(user, password))
        return super.authenticate(request, response);
    }

    @Override
    public boolean authenticate(String user, byte[] password) throws AuthenticationException {
        OktaSettings.LocalLogin rule = settings().localLogin;
        if (rule == OktaSettings.LocalLogin.NONE) {
            throw new AuthenticationException(AuthenticationException.Type.INVALID_CREDENTIALS, "Password sign-in is switched off; sign in with Okta");
        }
        if (!passwordRequired()) {
            // fail closed: with require.password=false any user name would get in without a password
            log.warn("Okta: password sign-in refused for " + user + ": require.password is false (set it to true to allow okta.local.login)");
            throw new AuthenticationException(AuthenticationException.Type.INVALID_CREDENTIALS, "Password sign-in needs require.password=true; sign in with Okta");
        }
        boolean ok = checkPassword(user, password);
        if (ok && rule == OktaSettings.LocalLogin.ADMINS && !isAdmin(user)) {
            log.info("Okta: password sign-in refused for non-admin user " + user + " (okta.local.login: admins)");
            throw new AuthenticationException(AuthenticationException.Type.INVALID_CREDENTIALS, "Only admin accounts can sign in with a password; sign in with Okta");
        }
        return ok;
    }

    /**
     * Runs before LoginManager.logout invalidates the session: clears the okta.* attributes,
     * invalidates the GenePatternAccess cookie token, and sets the redirectTo request attribute
     * (honoured by LoginManager.logout) to the signed-out page, or with okta.single.logout to
     * Okta's end_session_endpoint.
     */
    @Override
    public void logout(String userid, HttpServletRequest request, HttpServletResponse response) {
        String idToken = null;
        HttpSession session = request.getSession(false);
        if (session != null) {
            idToken = (String) session.getAttribute(OktaLoginFlow.ATTR_ID_TOKEN);
            session.removeAttribute(OktaLoginFlow.ATTR_USERNAME);
            session.removeAttribute(OktaLoginFlow.ATTR_SUB);
            session.removeAttribute(OktaLoginFlow.ATTR_EMAIL);
            session.removeAttribute(OktaLoginFlow.ATTR_ID_TOKEN);
            session.removeAttribute(OktaPendingLogins.SESSION_KEY);
        }
        invalidateAccessCookie(request, response);
        request.setAttribute("redirectTo", logoutRedirect(settings(), idToken));
        super.logout(userid, request, response);
    }

    /** Where the browser goes after sign-out. */
    String logoutRedirect(OktaSettings s, String idToken) {
        if (s.singleLogout && idToken != null && s.isEnabled()) {
            try {
                OktaDiscovery.Metadata md = discovery(s).metadata();
                if (md.endSessionEndpoint != null) {
                    return OAuthPolicy.addParams(md.endSessionEndpoint, OAuthPolicy.params(
                            "id_token_hint", idToken,
                            "post_logout_redirect_uri", s.postLogoutRedirectUri()), false);
                }
                log.warn("Okta: okta.single.logout is on, but the issuer has no end_session_endpoint");
            }
            catch (OktaException e) {
                log.warn("Okta: single logout skipped: " + e.getMessage());
            }
        }
        return s.postLogoutPath;
    }

    protected OktaDiscovery discovery(OktaSettings s) {
        return OktaDiscovery.forSettings(s);
    }

    private static void invalidateAccessCookie(HttpServletRequest request, HttpServletResponse response) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie c : cookies) {
                if (ACCESS_COOKIE.equals(c.getName()) && c.getValue() != null && c.getValue().length() > 0) {
                    OAuthManager.instance().invalidateToken(c.getValue());
                }
            }
        }
        Cookie cookie = new Cookie(ACCESS_COOKIE, "");
        cookie.setPath("/");
        cookie.setMaxAge(0);
        response.addCookie(cookie);
    }

    /** The login page, which has the Okta button. */
    @Override
    public void requestAuthentication(HttpServletRequest request, HttpServletResponse response) throws IOException {
        super.requestAuthentication(request, response);
    }
}
