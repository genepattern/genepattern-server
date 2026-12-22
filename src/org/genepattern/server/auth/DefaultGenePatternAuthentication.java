/*******************************************************************************
 * Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.auth;

import java.io.IOException;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.genepattern.server.EncryptionUtil;
import org.genepattern.server.UserAccountManager;
import org.genepattern.server.config.GpConfig;
import org.genepattern.server.config.GpContext;
import org.genepattern.server.config.ServerConfigurationFactory;
import org.genepattern.server.database.HibernateUtil;
import org.genepattern.server.user.User;
import org.genepattern.server.user.UserDAO;

/**
 * Default GenePattern Authentication which authenticates using the GenePattern database.
 * The input credentials are not encrypted.
 * 
 * @author pcarr
 */
public class DefaultGenePatternAuthentication implements IAuthenticationPlugin {
    private String loginPage = "/pages/login.jsf";
    private static final String changePasswordPage = "/pages/requireChangePassword.jsf";
    
    public DefaultGenePatternAuthentication() {
    }
    
    public void setLoginPage(String loginPage) {
        this.loginPage = loginPage;
    }
    
    public void requestAuthentication(HttpServletRequest request, HttpServletResponse response) 
    throws IOException
    {
        response.sendRedirect(request.getContextPath() + loginPage);        
    }

    public String authenticate(HttpServletRequest request, HttpServletResponse response) throws AuthenticationException {
        if (passwordInQueryString(request.getQueryString())
                && !org.genepattern.server.webapp.LoginManager.credentialsInUrlAllowed()) {
            throw new AuthenticationException(AuthenticationException.Type.INVALID_CREDENTIALS,
                    "Send the password in a POST body or an Authorization header, not in the URL");
        }
        String gp_username = request.getParameter("username");
        String passwordString = request.getParameter("password");
        if (passwordString == null) {
            passwordString = request.getParameter("loginForm:password");
        }
        byte[] password = null;
        if (passwordString != null) {
            password = passwordString.getBytes();
        }
        boolean authenticated = authenticate(gp_username, password);
        if (authenticated) {
            //special case: when the server configuration changes from not-requiring to requiring passwords
            //   the first time a user logs in, redirect to the change password page
            if (isChangePasswordRequired(gp_username, request, response)) {
                String redirectTo = request.getContextPath() + changePasswordPage;
                request.getSession().setAttribute("origin", redirectTo);
            }
            return gp_username;
        }
        return null;
    }

    /** Whether a URL query string has a password parameter (password or loginForm:password). */
    static boolean passwordInQueryString(final String queryString) {
        if (queryString == null) {
            return false;
        }
        for (final String pair : queryString.split("&")) {
            final int eq = pair.indexOf('=');
            String name = eq >= 0 ? pair.substring(0, eq) : pair;
            try {
                name = java.net.URLDecoder.decode(name, "UTF-8");
            }
            catch (Exception e) {
                // keep the raw name
            }
            if (name.equals("password") || name.equals("loginForm:password")) {
                return true;
            }
        }
        return false;
    }

    public boolean authenticate(String username, byte[] password) throws AuthenticationException {
        return UserAccountManager.instance().authenticateUser(username, password);
    }

    public void logout(String userid, HttpServletRequest request, HttpServletResponse response) {
        //ignore: no action required
    }
    
    /**
     * Special case when using default GenePattern authentication and the server configuration has changed from not requiring passwords to requiring passwords.
     * Any user account created before passwords were required will be automatically redirected to the change password page the next time they log in.
     * 
     * @param request
     * @param response
     * @return
     */
    private boolean isChangePasswordRequired(String userId, HttpServletRequest request, HttpServletResponse response) {
        final GpConfig gpConfig=ServerConfigurationFactory.instance();
        final boolean isPasswordRequired=gpConfig.isPasswordRequired(GpContext.getServerContext());
        if (!isPasswordRequired) {
            return false;
        }
        
        if (request.getRequestURI().contains("requireChangePassword")) {
            return false;
        }

        HibernateUtil.beginTransaction();
        User user = new UserDAO().findById(userId);
        HibernateUtil.commitTransaction();

        //check for users with empty passwords
        if (user != null && EncryptionUtil.isEmpty(user.getPassword())) {
            return true;
        }
        return false;
    }

}
