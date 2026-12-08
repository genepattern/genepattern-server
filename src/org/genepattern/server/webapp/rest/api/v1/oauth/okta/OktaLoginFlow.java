/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

import org.apache.log4j.Logger;
import org.genepattern.server.config.ServerConfigurationFactory;
import org.genepattern.server.database.HibernateUtil;
import org.genepattern.server.webapp.rest.api.v1.oauth.OAuthPolicy;

import com.google.gson.JsonObject;

/**
 * The Okta sign-in (OpenID Connect authorization code flow with PKCE), without the servlet
 * plumbing: {@link #start} builds the redirect to Okta, {@link #finish} handles the callback.
 */
public class OktaLoginFlow {
    private static final Logger log = Logger.getLogger(OktaLoginFlow.class);

    public static final String ATTR_USERNAME = "okta.username";
    public static final String ATTR_SUB = "okta.sub";
    public static final String ATTR_EMAIL = "okta.email";
    public static final String ATTR_ID_TOKEN = "okta.id_token";

    /** The outcome of a successful sign-in. */
    public static class Result {
        public final String userId;
        public final String returnAddress;

        Result(String userId, String returnAddress) {
            this.userId = userId;
            this.returnAddress = returnAddress;
        }
    }

    private final OktaSettings settings;
    private final OktaDiscovery discovery;
    private final OktaHttp http;
    private final OktaAccountLinker linker;
    private final OktaClock clock;

    public OktaLoginFlow(OktaSettings settings, OktaDiscovery discovery, OktaHttp http, OktaAccountLinker linker, OktaClock clock) {
        this.settings = settings;
        this.discovery = discovery;
        this.http = http;
        this.linker = linker;
        this.clock = clock;
    }

    /** The flow on the running server: shared discovery cache, GenePattern database. */
    public static OktaLoginFlow forServer(OktaSettings s) {
        return new OktaLoginFlow(s, OktaDiscovery.forSettings(s), new OktaHttp(s.httpTimeoutSeconds, s.allowHttp),
                new OktaAccountLinker(new OktaAccountLinker.DatabaseStore(ServerConfigurationFactory.instance(), HibernateUtil.instance())),
                OktaClock.SYSTEM);
    }

    /**
     * Start a sign-in (GET /oauthokta): new state, nonce and PKCE verifier, kept in the session
     * with the return address; returns the authorization request URL to redirect to.
     *
     * An "iss" parameter (an Okta-started sign-in) never chooses the issuer: if it differs from
     * okta.issuer it is logged and ignored.
     */
    public String start(HttpServletRequest request) throws OktaException {
        String iss = request.getParameter("iss");
        if (iss != null && !iss.equals(settings.issuer)) {
            log.warn("Okta: /oauthokta called with iss '" + clean(iss) + "', not okta.issuer; ignoring it");
        }
        OktaDiscovery.Metadata md = discovery.metadata();

        HttpSession session = request.getSession(true);
        String origin = (String) session.getAttribute("origin");
        String returnAddress = ReturnAddress.choose(origin, request.getParameter("forward"), request.getContextPath());

        String state = OAuthPolicy.newToken();
        String nonce = OAuthPolicy.newToken();
        String verifier = OAuthPolicy.newToken(); // 43 base64url characters: a valid PKCE verifier
        OktaPendingLogins.get(session, true).add(new OktaPendingLogins.Pending(state, nonce, verifier, returnAddress, clock.millis()), clock.millis());

        return OAuthPolicy.addParams(md.authorizationEndpoint, OAuthPolicy.params(
                "client_id", settings.clientId,
                "redirect_uri", settings.redirectUri,
                "response_type", "code",
                "response_mode", "query",
                "scope", settings.scopesToRequest(),
                "state", state,
                "nonce", nonce,
                "code_challenge", OAuthPolicy.s256(verifier),
                "code_challenge_method", "S256"), false);
    }

    /**
     * Finish a sign-in (GET /oauthokta/callback): check state, exchange the code, validate the
     * ID token, map the user name, check the group, create or link the account, and start a new
     * session holding the okta.* attributes. Any forward or origin in the callback URL is ignored.
     */
    public Result finish(HttpServletRequest request) throws OktaException {
        // the state is used up here, whatever happens next
        String state = request.getParameter("state");
        HttpSession session = request.getSession(false);
        OktaPendingLogins pendingLogins = OktaPendingLogins.get(session, false);
        OktaPendingLogins.Pending pending = pendingLogins == null ? null : pendingLogins.take(state, clock.millis());

        String error = clean(request.getParameter("error"));
        if (error != null) {
            String description = clean(request.getParameter("error_description"));
            // show Okta's words only for a sign-in this session started, so a crafted link can't put text on the page
            throw new OktaException(403, pending == null ? OktaException.EXPIRED : "Okta did not sign you in: " + (description != null ? description : error),
                    "Okta returned error '" + error + "': " + description + (pending == null ? " (state unknown)" : ""));
        }
        if (pending == null) {
            throw new OktaException(400, OktaException.EXPIRED,
                    state == null ? "callback without state" : session == null ? "callback without a session" : "unknown, used or expired state");
        }
        String code = request.getParameter("code");
        if (code == null || code.length() == 0) {
            throw new OktaException(400, OktaException.NOT_VERIFIED, "callback without code");
        }

        String idToken = exchangeCode(code, pending.verifier);
        OktaIdTokenValidator validator = new OktaIdTokenValidator(settings.issuer, settings.clientId, settings.clockSkewSeconds, discovery, clock);
        OktaIdTokenValidator.Claims claims = validator.validate(idToken, pending.nonce);

        String username = linker.mapUsername(claims, settings);
        linker.checkGroup(claims, settings, username);
        String email = claims.getEmail();
        String userId = linker.link(username, claims.getSub(), email);

        // against session fixation: a new session, carrying nothing over
        try {
            session.invalidate();
        }
        catch (IllegalStateException e) {
            // already invalid
        }
        HttpSession newSession = request.getSession(true);
        newSession.setAttribute(ATTR_USERNAME, userId);
        newSession.setAttribute(ATTR_SUB, claims.getSub());
        if (email != null) newSession.setAttribute(ATTR_EMAIL, email);
        if (settings.singleLogout) newSession.setAttribute(ATTR_ID_TOKEN, idToken);

        log.info("Okta sign-in: user " + userId + ", sub " + claims.getSub());
        return new Result(userId, ReturnAddress.isSafe(pending.returnAddress, request.getContextPath())
                ? pending.returnAddress : ReturnAddress.home(request.getContextPath()));
    }

    /** For logs and the error page: no control characters (no forged log lines), at most 300 characters. */
    static String clean(String s) {
        if (s == null) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length() && i < 300; i++) {
            char c = s.charAt(i);
            sb.append(c < 0x20 || c == 0x7f ? '?' : c);
        }
        return sb.toString();
    }

    /** POST the code to the token endpoint, with the same redirect_uri, the verifier and client authentication. */
    String exchangeCode(String code, String verifier) throws OktaException {
        OktaDiscovery.Metadata md = discovery.metadata();
        String secret = settings.readClientSecret();
        Map<String, String> form = new LinkedHashMap<String, String>();
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("redirect_uri", settings.redirectUri);
        form.put("code_verifier", verifier);
        String basicUser = null;
        String basicPassword = null;
        if (OktaSettings.POST.equals(settings.tokenAuthMethod)) {
            form.put("client_id", settings.clientId);
            form.put("client_secret", secret);
        }
        else {
            basicUser = settings.clientId;
            basicPassword = secret;
        }

        OktaHttp.Response r;
        try {
            r = http.postForm(md.tokenEndpoint, form, basicUser, basicPassword);
        }
        catch (IOException e) {
            throw new OktaException(502, OktaException.UNAVAILABLE, "token request to " + md.tokenEndpoint + " failed: " + e, e);
        }
        JsonObject json = OktaJson.parseObject(r.body);
        if (r.status != 200) {
            throw new OktaException(502, OktaException.NOT_VERIFIED, "token request refused: HTTP " + r.status
                    + ", error '" + OktaJson.getString(json, "error") + "': " + OktaJson.getString(json, "error_description"));
        }
        String idToken = OktaJson.getString(json, "id_token");
        if (idToken == null) {
            throw new OktaException(502, OktaException.NOT_VERIFIED, "token response has no id_token (is openid in okta.scopes?)");
        }
        return idToken;
    }
}
