/*******************************************************************************
 * Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth;

import com.google.common.base.Strings;
import org.apache.log4j.Logger;
import org.apache.oltu.oauth2.as.issuer.MD5Generator;
import org.apache.oltu.oauth2.as.issuer.OAuthIssuer;
import org.apache.oltu.oauth2.as.issuer.OAuthIssuerImpl;
import org.apache.oltu.oauth2.as.request.OAuthAuthzRequest;
import org.apache.oltu.oauth2.as.response.OAuthASResponse;
import org.apache.oltu.oauth2.common.OAuth;
import org.apache.oltu.oauth2.common.error.OAuthError;
import org.apache.oltu.oauth2.common.exception.OAuthProblemException;
import org.apache.oltu.oauth2.common.exception.OAuthSystemException;
import org.apache.oltu.oauth2.common.message.OAuthResponse;
import org.apache.oltu.oauth2.common.message.types.GrantType;
import org.apache.oltu.oauth2.common.message.types.ParameterStyle;
import org.apache.oltu.oauth2.common.message.types.ResponseType;
import org.apache.oltu.oauth2.common.utils.OAuthUtils;
import org.apache.oltu.oauth2.ext.dynamicreg.server.request.JSONHttpServletRequestWrapper;
import org.apache.oltu.oauth2.ext.dynamicreg.server.request.OAuthServerRegistrationRequest;
import org.apache.oltu.oauth2.ext.dynamicreg.server.response.OAuthServerRegistrationResponse;
import org.apache.oltu.oauth2.rs.request.OAuthAccessResourceRequest;
import org.genepattern.server.UserAccountManager;
import org.genepattern.server.auth.AuthenticationException;
import org.genepattern.server.config.GpConfig;
import org.genepattern.server.config.GpContext;
import org.genepattern.server.config.ServerConfigurationFactory;
import org.genepattern.server.database.HibernateUtil;
import org.genepattern.server.recaptcha.ReCaptchaException;
import org.genepattern.server.recaptcha.ReCaptchaSession;
import org.genepattern.server.webapp.LoginManager;
import org.genepattern.server.webapp.OAuthManager;
import org.genepattern.server.webapp.jsf.ForgotPasswordBean;
import org.genepattern.server.webapp.jsf.RegistrationBean;
import org.genepattern.server.webapp.rest.api.v1.oauth.okta.OktaAuthentication;
import org.json.JSONException;
import org.json.JSONObject;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpServletResponseWrapper;
import javax.ws.rs.*;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.Cookie;
import javax.ws.rs.core.MultivaluedMap;
import javax.ws.rs.core.NewCookie;
import javax.ws.rs.core.Response;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Date;
import java.util.Map;
import java.util.Set;

/**
 * Resource for OAuth2 endpoints
 *
 * @author Thorin Tabor
 */
@Path("/v1/oauth2")
public class AuthResource {
    final static private Logger log = Logger.getLogger(AuthResource.class);

    final static public long TOKEN_EXPIRY_TIME = 86400l; // Default is 1 day
    final static public long CODE_EXPIRY_TIME = 300l; // Default is 5 minutes
    final static public String OAUTH_EMAIL = "email";

    /**
     * Invalidates the current authentication token and forces a logout
     *
     * @param request
     * @return
     */
    @GET
    @Path("/logout")
    public Response authorize(@Context HttpServletRequest request, @Context HttpServletResponse response) throws IOException {
        // Get the access token
        javax.servlet.http.Cookie[] cookies = request.getCookies();
        String token = null;
        if (cookies != null) {
            for (javax.servlet.http.Cookie cookie : cookies) {
                if (cookie.getName().equals("GenePatternAccess")) {
                    token = cookie.getValue();
                }
            }
        }

        // Invalidate token
        if (token != null) OAuthManager.instance().invalidateToken(token);

        // Invalidate the access cookie
        javax.servlet.http.Cookie cookie = new javax.servlet.http.Cookie("GenePatternAccess", "");
        cookie.setPath("/");
        cookie.setMaxAge(0);
        response.addCookie(cookie);

        // Logout
        LoginManager.instance().logout(request, response, false);

        // Return the response
        return Response.status(200).entity("{'result': true}").build();
    }

    /**
     * Settings for the authorization server; tests replace this.
     */
    static OAuthPolicy.Settings settingsForTest = null;

    private static OAuthPolicy.Settings settings() {
        return settingsForTest != null ? settingsForTest : OAuthPolicy.Settings.fromConfig();
    }

    /**
     * Authorization endpoint (RFC 6749 section 4.1, with PKCE, RFC 7636). An OAuth client (ex:
     * GenePattern Notebook, an MCP client) sends the user's browser here to get access to the
     * user's account.
     *
     * The user must be logged in to GenePattern: if not, they are sent to the login page and
     * come back here afterwards. The code or token is always issued for the logged-in user.
     * (Before this change the user was taken from the "scope" parameter without a login, so
     * anyone could get a token for any account.) "scope" is accepted and ignored.
     *
     * GET parameters:
     *      response_type:  "code" (authorization code flow). "token" (implicit flow) only if
     *                      oauth.implicit.grant.enabled=true.
     *      client_id:      the client's ID (ex: GenePattern_Notebook)
     *      redirect_uri:   where to send the browser afterwards, with ?code=...&state=... added.
     *                      Must be allowed by oauth.redirect.uris or be a loopback address
     *                      (see {@link OAuthPolicy}).
     *      state:          optional, returned unchanged
     *      code_challenge, code_challenge_method:
     *                      PKCE: code_challenge = base64url(SHA-256(code_verifier)), method "S256".
     *                      Required unless oauth.pkce.required=false.
     *
     * A missing client_id or a missing or disallowed redirect_uri gets a 400 error page and no
     * redirect. Other errors are sent to redirect_uri as ?error=...&error_description=...
     */
    @GET
    @Path("/auth")
    public Response authorizationRequest(@Context HttpServletRequest request, @Context HttpServletResponse servletResponse) throws URISyntaxException, IOException {
        OAuthPolicy.Settings settings = settings();
        String responseType = request.getParameter(OAuth.OAUTH_RESPONSE_TYPE);
        String clientID = request.getParameter(OAuth.OAUTH_CLIENT_ID);
        String redirectURI = request.getParameter(OAuth.OAUTH_REDIRECT_URI);
        String state = request.getParameter(OAuth.OAUTH_STATE);

        // Check client_id and redirect_uri before anything else: never redirect to an unchecked URI
        if (Strings.isNullOrEmpty(clientID)) {
            return plainError(400, "client_id is required");
        }
        if (!OAuthPolicy.isAllowedRedirectUri(redirectURI, settings)) {
            log.warn("OAuth2 auth refused, redirect_uri not allowed | CLIENT: " + clientID + " | REDIRECT: " + redirectURI);
            return plainError(400, "redirect_uri is missing or not allowed by this GenePattern server");
        }

        // The user must be logged in; if not, log in and come back here
        String user = LoginManager.instance().getUserIdFromSession(request);
        if (user == null) {
            return requestLogin(request, servletResponse);
        }

        if (ResponseType.CODE.toString().equals(responseType)) {
            String challenge = request.getParameter("code_challenge");
            String method = request.getParameter("code_challenge_method");
            if (challenge == null) {
                if (settings.pkceRequired) {
                    return errorRedirect(redirectURI, OAuthError.CodeResponse.INVALID_REQUEST, "code_challenge (PKCE, S256) is required", state, false);
                }
            }
            else if (!"S256".equals(method) || !OAuthPolicy.isValidS256Challenge(challenge)) {
                return errorRedirect(redirectURI, OAuthError.CodeResponse.INVALID_REQUEST, "code_challenge_method must be S256, with a valid code_challenge", state, false);
            }

            String code = OAuthPolicy.newToken();
            OAuthManager.instance().createCodeSession(user, code, clientID, redirectURI, challenge, OAuthManager.calcExpiry(CODE_EXPIRY_TIME));
            log.info("OAuth2 authorization code issued | USERNAME: " + user + " | CLIENT: " + clientID);
            return redirect(OAuthPolicy.addParams(redirectURI, OAuthPolicy.params("code", code, "state", state), false));
        }

        if (ResponseType.TOKEN.toString().equals(responseType)) {
            if (!settings.implicitEnabled) {
                return errorRedirect(redirectURI, OAuthError.CodeResponse.UNSUPPORTED_RESPONSE_TYPE, "the implicit flow is disabled; use response_type=code with PKCE", state, true);
            }
            String token = OAuthPolicy.newToken();
            OAuthManager.instance().createTokenSession(user, token, clientID, OAuthManager.calcExpiry(TOKEN_EXPIRY_TIME));
            log.info("OAuth2 implicit token issued | USERNAME: " + user + " | CLIENT: " + clientID);
            return redirect(OAuthPolicy.addParams(redirectURI, OAuthPolicy.params(
                    "access_token", token, "token_type", "Bearer", "expires_in", String.valueOf(TOKEN_EXPIRY_TIME), "state", state), true));
        }

        return errorRedirect(redirectURI, OAuthError.CodeResponse.UNSUPPORTED_RESPONSE_TYPE, "response_type must be code", state, false);
    }

    /**
     * Send the browser to the login page (as configured by the authentication plugin), and back
     * to this request after login. Protected so tests can replace it.
     */
    protected Response requestLogin(HttpServletRequest request, HttpServletResponse servletResponse) throws IOException, URISyntaxException {
        String targetURL = request.getRequestURI();
        if (request.getQueryString() != null) targetURL += "?" + request.getQueryString();
        request.getSession().setAttribute("origin", targetURL);

        // the plugin redirects with sendRedirect; capture the location instead of committing the response
        final String[] location = new String[1];
        HttpServletResponseWrapper capture = new HttpServletResponseWrapper(servletResponse) {
            @Override
            public void sendRedirect(String loc) {
                location[0] = loc;
            }
        };
        UserAccountManager.instance().getAuthentication().requestAuthentication(request, capture);
        if (location[0] == null) {
            return plainError(401, "Log in to GenePattern first");
        }
        return redirect(location[0]);
    }

    private static Response redirect(String location) throws URISyntaxException {
        return Response.status(HttpServletResponse.SC_MOVED_TEMPORARILY).location(new URI(location))
                .header("Cache-Control", "no-store").build();
    }

    private static Response errorRedirect(String redirectURI, String error, String description, String state, boolean inFragment) throws URISyntaxException {
        log.info("OAuth2 auth error | " + error + ": " + description);
        return redirect(OAuthPolicy.addParams(redirectURI, OAuthPolicy.params(
                "error", error, "error_description", description, "state", state), inFragment));
    }

    private static Response plainError(int status, String message) {
        return Response.status(status).type("text/plain").entity(message).build();
    }

    /**
     * Token endpoint (RFC 6749 sections 4.1.3 and 4.3). Parameters in the POST body
     * (application/x-www-form-urlencoded); query parameters are also accepted for older clients.
     * (Before this change only query parameters worked, so passwords ended up in URLs.)
     *
     *      grant_type:
     *          authorization_code: exchange a code from /auth. Also requires client_id and
     *              redirect_uri (the same values as in the /auth request) and code_verifier
     *              (PKCE) if the /auth request had a code_challenge. The token is issued for the
     *              user who authorized the code. A code can be used once, within 5 minutes.
     *          password: username and password of a GenePattern account.
     *          refresh_token: not implemented.
     *      code, code_verifier, client_id, redirect_uri:  for authorization_code
     *      username, password:                            for password
     *
     * Returns {"access_token": ..., "token_type": "Bearer", "expires_in": 86400}.
     */
    @POST
    @Path("/token")
    @Consumes("application/x-www-form-urlencoded")
    @Produces("application/json")
    public Response requestToken(@Context HttpServletRequest request, MultivaluedMap<String, String> form) throws OAuthSystemException {
        Params p = new Params(request, form);
        String grantType = p.get(OAuth.OAUTH_GRANT_TYPE);
        String clientID = p.get(OAuth.OAUTH_CLIENT_ID);
        String username;

        if (GrantType.AUTHORIZATION_CODE.toString().equals(grantType)) {
            OAuthManager.OAuthSession code = OAuthManager.instance().consumeCode(p.get(OAuth.OAUTH_CODE));
            if (code == null) {
                return tokenError(OAuthError.TokenResponse.INVALID_GRANT, "invalid or expired authorization code");
            }
            if (!code.getClientID().equals(clientID)) {
                return tokenError(OAuthError.TokenResponse.INVALID_GRANT, "client_id does not match the authorization request");
            }
            if (code.getRedirectUri() != null && !code.getRedirectUri().equals(p.get(OAuth.OAUTH_REDIRECT_URI))) {
                return tokenError(OAuthError.TokenResponse.INVALID_GRANT, "redirect_uri does not match the authorization request");
            }
            if (code.getCodeChallenge() != null && !OAuthPolicy.verifyPkce(p.get("code_verifier"), code.getCodeChallenge())) {
                return tokenError(OAuthError.TokenResponse.INVALID_GRANT, "code_verifier does not match the code_challenge");
            }
            // the user who authorized the code; never a username sent with this request
            username = code.getUsername();
        }
        else if (GrantType.PASSWORD.toString().equals(grantType)) {
            username = p.get(OAuth.OAUTH_USERNAME);
            String password = p.get(OAuth.OAUTH_PASSWORD);
            if (username == null || password == null) {
                return tokenError(OAuthError.TokenResponse.INVALID_REQUEST, "username and password are required");
            }
            try {
                // through the authentication plugin, as REST basic auth does, so its rules apply
                // (the default plugin checks the GenePattern database, exactly as before)
                if (!UserAccountManager.instance().getAuthentication().authenticate(username, password.getBytes())) {
                    return tokenError(OAuthError.TokenResponse.INVALID_GRANT, "invalid username or password");
                }
            }
            catch (AuthenticationException e) {
                return tokenError(OAuthError.TokenResponse.INVALID_GRANT, "invalid username or password");
            }
        }
        else if (GrantType.REFRESH_TOKEN.toString().equals(grantType)) {
            return tokenError(OAuthError.TokenResponse.UNSUPPORTED_GRANT_TYPE, "refresh_token grant_type is not implemented");
        }
        else {
            return tokenError(OAuthError.TokenResponse.UNSUPPORTED_GRANT_TYPE, "unknown grant_type");
        }

        log.info("Successful OAuth2 login | " +
                "GRANT: " + grantType + " | " +
                "USERNAME: " + username + " | " +
                "CLIENT: " + clientID
        );
        return tokenResponse(username, clientID);
    }

    /**
     * Token request parameters: from the form body (RFC 6749), else from the query string (older
     * clients such as genepattern-mcp's get-token.py). The servlet request's getParameter() does
     * not see the form body here, because Jersey reads it.
     */
    static class Params {
        private final HttpServletRequest request;
        private final MultivaluedMap<String, String> form;

        Params(HttpServletRequest request, MultivaluedMap<String, String> form) {
            this.request = request;
            this.form = form;
        }

        String get(String name) {
            String value = form == null ? null : form.getFirst(name);
            return value != null ? value : request.getParameter(name);
        }
    }

    private static Response tokenError(String error, String description) {
        JSONObject json = new JSONObject();
        try {
            json.put("error", error);
            json.put("error_description", description);
        }
        catch (JSONException e) {
            log.error(e);
        }
        return Response.status(HttpServletResponse.SC_BAD_REQUEST).type("application/json")
                .header("Cache-Control", "no-store").entity(json.toString()).build();
    }

    private Response tokenResponse(String username, String clientID) {
        String token = OAuthPolicy.newToken();
        OAuthManager.instance().createTokenSession(username, token, clientID, OAuthManager.calcExpiry(TOKEN_EXPIRY_TIME));

        JSONObject json = new JSONObject();
        try {
            json.put("access_token", token);
            json.put("token_type", "Bearer");
            json.put("expires_in", TOKEN_EXPIRY_TIME);
        }
        catch (JSONException e) {
            log.error(e);
        }
        return Response.ok().type("application/json").header("Cache-Control", "no-store")
                .entity(json.toString()).cookie(generateAccessCookie(token)).build();
    }

    private NewCookie generateAccessCookie(String token) {
        return new NewCookie(new Cookie("GenePatternAccess", token, "/", null));
    }

    @PUT
    @Path("/forgot-password")
    @Produces("application/json")
    public Response forgotPassword(@Context HttpServletRequest request, String body) throws OAuthSystemException {
        String usernameOrEmail = null;
        String message = null;

        // Parse the request body as JSON
        try {
            JSONObject json = new JSONObject(body);
            usernameOrEmail = json.getString("usernameOrEmail");
            if (usernameOrEmail == null) throw new JSONException("null value for usernameOrEmail");
        }
        catch (JSONException e) {
            JSONObject messageJson = new JSONObject();
            try {
                messageJson.put("message", "Unable to pase the request body as JSON or missing the usernameOrEmail parameter.");
            }
            catch (JSONException e1) {} // "message" key is never null, so this will never happen

            return Response.serverError().entity(messageJson.toString()).build();
        }

        // Instantiate the ForgotPasswordBean to email a new password
        ForgotPasswordBean bean = new ForgotPasswordBean();
        bean.setUsername(usernameOrEmail);
        String status = bean.resetPassword();

        // Parse the status and set a message for the user
        if ("success".equals(status)) message = ForgotPasswordBean.GENERIC_MESSAGE;
        else message = "Unable to send email. Contact the GenePattern server administrator for help.";

        // Create the JSON object to return
        JSONObject object = new JSONObject();
        try {
            object.put("message", message);
        }
        catch (JSONException e) {
            log.error("Error producing JSON object for AuthResource.forgotPassword()");
        }
        return Response.ok().entity(object.toString()).build();
    }

    /**
     * This endpoint allows clients to register and obtain client_id and client_secret's.
     * This would allow us to track which clients are using the REST API through OAuth2.
     *
     * @param request
     * @return
     * @throws OAuthSystemException
     */
    @POST
    @Path("/register")
    @Consumes("application/json")
    @Produces("application/json")
    public Response register(@Context HttpServletRequest request) throws OAuthSystemException {
        if (OktaAuthentication.isActive()) {
            log.info("OAuth2 register refused: accounts are created by signing in with Okta");
            OAuthResponse res = OAuthASResponse.errorResponse(HttpServletResponse.SC_FORBIDDEN).error(OAuthProblemException.error(OktaAuthentication.NO_SELF_REGISTRATION)).buildJSONMessage();
            return Response.status(res.getResponseStatus()).entity(res.getBody()).build();
        }
        if (!ServerConfigurationFactory.instance().isCreateAccountAllowed(GpContext.getServerContext())) {
            log.info("OAuth2 register refused: create.account.allowed is false");
            OAuthResponse res = OAuthASResponse.errorResponse(HttpServletResponse.SC_FORBIDDEN).error(OAuthProblemException.error("new accounts are not allowed on this server")).buildJSONMessage();
            return Response.status(res.getResponseStatus()).entity(res.getBody()).build();
        }
        JSONHttpServletRequestWrapper request2 = new JSONHttpServletRequestWrapper(request);

        String username = request2.getParameter(OAuth.OAUTH_USERNAME);
        String password = request2.getParameter(OAuth.OAUTH_PASSWORD);
        String clientID = request2.getParameter(OAuth.OAUTH_CLIENT_ID);
        String email = request2.getParameter(AuthResource.OAUTH_EMAIL);
        String recaptcha_token = request2.getParameter(ReCaptchaSession.G_RECAPTCHA_RESPONSE);

        // Verify parameters
        boolean validationError = false;
        String errorMessage = null;
        if (username == null || "".equals(username)) {
            errorMessage = "missing or invalid username";
            validationError = true;
        }
        else if (password == null || "".equals(password)) {
            errorMessage = "missing or invalid password";
            validationError = true;
        }
        else if (email == null || "".equals(email)) {
            errorMessage = "missing or invalid email";
            validationError = true;
        }
        else if (clientID == null || "".equals(clientID)) {
            errorMessage = "missing or invalid client ID";
            validationError = true;
        }

        ReCaptchaSession recaptcha = ReCaptchaSession.init(ServerConfigurationFactory.instance(), GpContext.getServerContext());
        if (recaptcha.isEnabled() && recaptcha.isRequiredForRest()) {
            try {
                recaptcha.verifyReCaptcha(recaptcha_token);
            }
            catch (ReCaptchaException e) {
                errorMessage = "missing or invalid recaptcha token";
                validationError = true;
            }
        }

        // Return error response
        if (validationError) {
            OAuthResponse res = OAuthASResponse.errorResponse(HttpServletResponse.SC_BAD_REQUEST).error(OAuthProblemException.error(errorMessage)).buildJSONMessage();
            return Response.status(res.getResponseStatus()).entity(res.getBody()).build();
        }

        try {
            // Register the new user
            registerUserHelper(request, username, password, email);
        }
        catch (AuthenticationException e) {
            // Return registration error response
            log.info("OAuth2 register attempted, error encountered when registering the new user");
            OAuthResponse res = OAuthASResponse.errorResponse(HttpServletResponse.SC_BAD_REQUEST).error(OAuthProblemException.error(e.getMessage())).buildJSONMessage();
            return Response.status(res.getResponseStatus()).entity(res.getBody()).build();
        }

        // Log the new user in and return the token
        return tokenResponse(username, clientID);
    }

    private void registerUserHelper(HttpServletRequest request, String username, String password, String email) throws AuthenticationException {
        GpConfig gpConfig = ServerConfigurationFactory.instance();

        UserAccountManager.createUser(gpConfig, HibernateUtil.instance(), username, password, email);
        LoginManager.instance().addUserIdToSession(request, username);
    }
}
