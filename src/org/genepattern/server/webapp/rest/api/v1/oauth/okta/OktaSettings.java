/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

import org.apache.log4j.Logger;
import org.genepattern.server.UserAccountManager;
import org.genepattern.server.config.GpConfig;
import org.genepattern.server.config.GpContext;
import org.genepattern.server.config.ServerConfigurationFactory;

/**
 * The okta.* settings (config_custom.yaml default.properties), with their defaults.
 *
 * Okta sign-in is on only when authentication.class is OktaAuthentication and okta.issuer and
 * okta.client.id are set. The client secret is never a setting: okta.client.secret.file names a
 * file that holds only the secret.
 */
public class OktaSettings {
    private static final Logger log = Logger.getLogger(OktaSettings.class);

    public static final String AUTH_CLASS_SUFFIX = "OktaAuthentication";

    public static final String PROP_ISSUER = "okta.issuer";
    public static final String PROP_CLIENT_ID = "okta.client.id";
    public static final String PROP_CLIENT_SECRET_FILE = "okta.client.secret.file";
    public static final String PROP_REDIRECT_URI = "okta.redirect.uri";
    public static final String PROP_TOKEN_AUTH_METHOD = "okta.token.auth.method";
    public static final String PROP_SCOPES = "okta.scopes";
    public static final String PROP_USERNAME_CLAIM = "okta.username.claim";
    public static final String PROP_USERNAME_DOMAIN = "okta.username.domain";
    public static final String PROP_REQUIRED_GROUP = "okta.required.group";
    public static final String PROP_GROUPS_CLAIM = "okta.groups.claim";
    public static final String PROP_SINGLE_LOGOUT = "okta.single.logout";
    public static final String PROP_POST_LOGOUT_URL = "okta.post.logout.url";
    public static final String PROP_LOCAL_LOGIN = "okta.local.login";
    public static final String PROP_CLOCK_SKEW = "okta.clock.skew.seconds";
    public static final String PROP_HTTP_TIMEOUT = "okta.http.timeout.seconds";
    public static final String PROP_BUTTON_LABEL = "okta.button.label";
    /** Test only (a mock provider without TLS): allow http:// issuer and endpoints. Default false. */
    public static final String PROP_ALLOW_HTTP = "okta.allow.http";

    public static final String DEFAULT_CLIENT_SECRET_FILE = "resources/okta/client-secret";
    public static final String BASIC = "client_secret_basic";
    public static final String POST = "client_secret_post";

    /** Who may still sign in with a GenePattern password. */
    public enum LocalLogin {
        ALL, ADMINS, NONE;

        static LocalLogin parse(String value) {
            if (value == null || value.trim().length() == 0) return ADMINS;
            String v = value.trim();
            for (LocalLogin l : values()) {
                if (l.name().equalsIgnoreCase(v)) return l;
            }
            log.error(PROP_LOCAL_LOGIN + ": '" + value + "' is not admins, all or none; using admins");
            return ADMINS;
        }
    }

    /** Where the settings come from: the server configuration, or a map in tests. */
    public interface Source {
        String get(String key);
    }

    public final boolean pluginSelected;
    public final String issuer;
    public final String clientId;
    public final File clientSecretFile;
    public final String redirectUri;
    public final String tokenAuthMethod;
    public final String scopes;
    public final String usernameClaim;
    public final String usernameDomain;
    public final String requiredGroup;
    public final String groupsClaim;
    public final boolean singleLogout;
    /** a path on this server, such as /gp/signedOut.jsp */
    public final String postLogoutPath;
    public final LocalLogin localLogin;
    public final int clockSkewSeconds;
    public final int httpTimeoutSeconds;
    public final String buttonLabel;
    public final boolean allowHttp;
    /** GenePatternURL with a trailing slash, such as https://ittest4.burnham.org/gp/ */
    public final String gpUrl;

    public static OktaSettings fromConfig() {
        final GpConfig gpConfig = ServerConfigurationFactory.instance();
        final GpContext context = GpContext.getServerContext();
        Source source = new Source() {
            public String get(String key) {
                return gpConfig.getGPProperty(context, key);
            }
        };
        String gpUrl = gpConfig.getGenePatternURL() == null ? null : gpConfig.getGenePatternURL().toString();
        return new OktaSettings(source, gpUrl, baseDir(gpConfig.getGpHomeDir(), gpConfig.getResourcesDir()));
    }

    /**
     * The folder a relative okta.client.secret.file is in: GENEPATTERN_HOME, or, on servers that
     * don't set it (those first installed with 3.9.1 or earlier, such as the Docker image), the
     * folder holding the resources folder (/opt/genepattern in the container).
     */
    static File baseDir(File gpHomeDir, File resourcesDir) {
        if (gpHomeDir != null) return gpHomeDir;
        return resourcesDir == null ? null : resourcesDir.getAbsoluteFile().getParentFile();
    }

    /** Is authentication.class the Okta plugin? (by class name, as LoginBean does for Globus) */
    public static boolean isPluginSelected(String authenticationClass) {
        return authenticationClass != null && authenticationClass.trim().endsWith(AUTH_CLASS_SUFFIX);
    }

    public OktaSettings(Source s, String genePatternUrl, File gpHomeDir) {
        this.pluginSelected = isPluginSelected(s.get(UserAccountManager.PROP_AUTHENTICATION_CLASS));
        this.issuer = trim(s.get(PROP_ISSUER));
        this.clientId = trim(s.get(PROP_CLIENT_ID));
        this.gpUrl = withSlash(genePatternUrl);

        String secretPath = orDefault(s.get(PROP_CLIENT_SECRET_FILE), DEFAULT_CLIENT_SECRET_FILE);
        File f = new File(secretPath);
        if (!f.isAbsolute() && gpHomeDir != null) f = new File(gpHomeDir, secretPath);
        this.clientSecretFile = f;

        this.redirectUri = orDefault(s.get(PROP_REDIRECT_URI), gpUrl + "oauthokta/callback");
        String method = orDefault(s.get(PROP_TOKEN_AUTH_METHOD), BASIC);
        if (!method.equals(BASIC) && !method.equals(POST)) {
            log.error(PROP_TOKEN_AUTH_METHOD + ": '" + method + "' is not " + BASIC + " or " + POST + "; using " + BASIC);
            method = BASIC;
        }
        this.tokenAuthMethod = method;
        this.scopes = orDefault(s.get(PROP_SCOPES), "openid profile email");
        this.usernameClaim = orDefault(s.get(PROP_USERNAME_CLAIM), "preferred_username");
        String domain = trim(s.get(PROP_USERNAME_DOMAIN));
        if (domain.startsWith("@")) domain = domain.substring(1);
        this.usernameDomain = domain;
        this.requiredGroup = trim(s.get(PROP_REQUIRED_GROUP));
        this.groupsClaim = orDefault(s.get(PROP_GROUPS_CLAIM), "groups");
        this.singleLogout = Boolean.parseBoolean(trim(s.get(PROP_SINGLE_LOGOUT)));

        String defaultPostLogout = contextPath() + "/signedOut.jsp";
        String postLogout = orDefault(s.get(PROP_POST_LOGOUT_URL), defaultPostLogout);
        if (!ReturnAddress.isSameServerPath(postLogout)) {
            log.error(PROP_POST_LOGOUT_URL + ": '" + postLogout + "' is not a path on this server, such as " + defaultPostLogout + "; using that");
            postLogout = defaultPostLogout;
        }
        this.postLogoutPath = postLogout;
        this.localLogin = LocalLogin.parse(s.get(PROP_LOCAL_LOGIN));
        this.clockSkewSeconds = intValue(s.get(PROP_CLOCK_SKEW), 120, PROP_CLOCK_SKEW);
        this.httpTimeoutSeconds = intValue(s.get(PROP_HTTP_TIMEOUT), 10, PROP_HTTP_TIMEOUT);
        this.buttonLabel = orDefault(s.get(PROP_BUTTON_LABEL), "Sign in with Okta");
        this.allowHttp = Boolean.parseBoolean(trim(s.get(PROP_ALLOW_HTTP)));
    }

    /** Okta sign-in is selected and configured. */
    public boolean isEnabled() {
        return pluginSelected && issuer.length() > 0 && clientId.length() > 0;
    }

    /** okta.scopes, plus groups when okta.required.group is set. */
    public String scopesToRequest() {
        if (requiredGroup.length() > 0 && !(" " + scopes + " ").contains(" groups ")) return scopes + " groups";
        return scopes;
    }

    /** The path of GenePatternURL without the trailing slash, such as /gp */
    public String contextPath() {
        try {
            String path = new URL(gpUrl).getPath();
            return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        }
        catch (MalformedURLException e) {
            return "/gp";
        }
    }

    /** Scheme, host and port of GenePatternURL, such as https://ittest4.burnham.org */
    public String gpOrigin() {
        try {
            URL u = new URL(gpUrl);
            return u.getProtocol() + "://" + u.getHost() + (u.getPort() == -1 ? "" : ":" + u.getPort());
        }
        catch (MalformedURLException e) {
            return "";
        }
    }

    /** The absolute post-logout address sent to Okta: built from GenePatternURL, never the request. */
    public String postLogoutRedirectUri() {
        return gpOrigin() + postLogoutPath;
    }

    /**
     * Read the client secret from okta.client.secret.file. Read on each use, so a rotated secret
     * needs no restart. Never logged.
     */
    public String readClientSecret() throws OktaException {
        String secret;
        try {
            secret = new String(Files.readAllBytes(clientSecretFile.toPath()), StandardCharsets.UTF_8).trim();
        }
        catch (IOException e) {
            throw new OktaException(500, "Sign-in failed: Okta sign-in isn't set up completely on this server. Please contact the GenePattern admin.",
                    "can't read the client secret file " + clientSecretFile + " (" + PROP_CLIENT_SECRET_FILE + "): " + e.getClass().getSimpleName());
        }
        if (secret.length() == 0) {
            throw new OktaException(500, "Sign-in failed: Okta sign-in isn't set up completely on this server. Please contact the GenePattern admin.",
                    "the client secret file " + clientSecretFile + " is empty");
        }
        warnIfReadableByOthers();
        return secret;
    }

    private void warnIfReadableByOthers() {
        try {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(clientSecretFile.toPath());
            if (perms.contains(PosixFilePermission.GROUP_READ) || perms.contains(PosixFilePermission.OTHERS_READ)) {
                log.warn("the client secret file " + clientSecretFile + " can be read by other users; it should be mode 600");
            }
        }
        catch (Exception e) {
            // not a POSIX file system: nothing to check
        }
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String orDefault(String s, String def) {
        String t = trim(s);
        return t.length() == 0 ? def : t;
    }

    private static String withSlash(String url) {
        String u = trim(url);
        if (u.length() == 0) u = "http://127.0.0.1:8080/gp/";
        return u.endsWith("/") ? u : u + "/";
    }

    private static int intValue(String s, int def, String key) {
        String t = trim(s);
        if (t.length() == 0) return def;
        try {
            int v = Integer.parseInt(t);
            if (v >= 0) return v;
        }
        catch (NumberFormatException e) {
            // below
        }
        log.error(key + ": '" + s + "' is not a whole number of seconds; using " + def);
        return def;
    }
}
