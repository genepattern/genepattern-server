/*******************************************************************************
 * Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/

package org.genepattern.server.webapp;

import java.io.IOException;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.apache.log4j.Logger;
import org.genepattern.server.UserAccountManager;
import org.genepattern.server.auth.AuthenticationException;
import org.genepattern.util.GPConstants;

/**
 * Servlet filter that requires user to log in to access certain pages
 *
 * @author Liefeld
 */
public class AuthenticationFilter implements Filter {
    private static Logger log = Logger.getLogger(AuthenticationFilter.class);

    private String homePage = "/pages/index.jsf";

    /**
     * List of jsf pages that user can access if not logged in. If user requests
     * one of these pages while logged in, he goes to the requested page.
     */
    private String[] noAuthorizationRequiredPages;

    /**
     * List of jsf pages that user can access if not logged in. If user requests
     * one of these pages while logged in, he is forwarded to the home page.
     */
    private String[] noAuthorizationRequiredPagesRedirect;

    public void init(FilterConfig filterconfig) throws ServletException {
        noAuthorizationRequiredPagesRedirect = csvToArray(filterconfig.getInitParameter("no.login.required.redirect.to.home"));
        noAuthorizationRequiredPages = csvToArray(filterconfig.getInitParameter("no.login.required"));
        homePage = filterconfig.getInitParameter("home.page").trim();
    }

    private static String[] csvToArray(String s) {
        if (s == null) {
            return new String[0];
        }
        String[] tokens = s.split(",");
        for (int i = 0; i < tokens.length; i++) {
            tokens[i] = tokens[i].trim();
        }
        return tokens;
    }

    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain chain) 
    throws IOException, ServletException 
    {
        HttpServletRequest request = (HttpServletRequest) servletRequest;
        HttpServletResponse response = (HttpServletResponse) servletResponse;
        boolean redirectToOrigin = request.getParameter("origin") != null;

        if (log.isDebugEnabled()) {
            String method = request.getMethod();
            String requestURI = request.getRequestURI();
            log.debug(method + " " + requestURI);
        }
        
        if (isAuthenticated(request)) {
            if (isRedirectRequired(request)) {
                if (!redirectToOrigin) {
                    response.sendRedirect(request.getContextPath() + homePage);
                } 
                else {
                    chain.doFilter(servletRequest, servletResponse);
                }
                return;
            }
            chain.doFilter(servletRequest, servletResponse);
            return;
        }
        //else, not authenticated
        if (!isAuthenticationRequired(request)) {
            //no authentication required
            chain.doFilter(servletRequest, servletResponse);
            return;
        }
        //else, try to authenticate ...
        try {
            //The GenePattern user account is created in the login step if necessary
            LoginManager.instance().login(request, response, redirectToOrigin);
        }
        catch (AuthenticationException e) {
            //ignore
        }
        if (isAuthenticated(request)) {
            chain.doFilter(servletRequest, servletResponse);
            return;
        }
        else {
            //if we are here, request authentication

            //first, store the target URL as a session parameter
            String targetURL = request.getRequestURI();
            String queryString = request.getQueryString();
            if (queryString != null) {
                targetURL += "?" + queryString;
            }
            request.getSession().setAttribute("origin", targetURL);

            //second, request authentication, by default a redirect to the webapp's login page
            log.debug("requesting authentication for HTTP request");
            UserAccountManager.instance().getAuthentication().requestAuthentication(request, response);
        }
    }

    public void destroy() {
    }
    
    /**
     * Check for the 'userid' session variable.
     * 
     * @return true if the user has already been authenticated in this web session.
     */
    protected boolean isAuthenticated(HttpServletRequest request) {
        //Delegated to LoginManager because the same logic is applied from the LoginServlet.
        String userId = LoginManager.instance().getUserIdFromSession(request);

        if (userId != null) {
            //TODO: this is an artifact of gp-3.1.1 and earlier,
            //      which uses a request attribute to get the current user        
            request.setAttribute(GPConstants.USERID, userId);
            request.setAttribute("userID", userId); // old jsp pages use this
        }

        return userId != null;
    }

    /**
     * Does the requested resource require authentication?
     * 
     * @param request
     * @return
     */
    protected boolean isAuthenticationRequired(HttpServletRequest request) {
        final String path = requestPath(request);
        for (int i = 0, length = noAuthorizationRequiredPages.length; i < length; i++) {
            if (matchesPage(path, noAuthorizationRequiredPages[i])) {
                return false;
            }
        }
        for (int i = 0, length = noAuthorizationRequiredPagesRedirect.length; i < length; i++) {
            if (matchesPage(path, noAuthorizationRequiredPagesRedirect[i])) {
                return false;
            }
        }
        // allow jsp precompilation
        if (isJspPrecompile(request)) {
            return false;
        }
        return true;
    }
    
    /**
     * Is a redirect required when the resource is requested by an authenticated user?
     */
    protected boolean isRedirectRequired(HttpServletRequest request) {
        final String path = requestPath(request);
        for (int i = 0, length = noAuthorizationRequiredPagesRedirect.length; i < length; i++) {
            if (matchesPage(path, noAuthorizationRequiredPagesRedirect[i])) {
                return true;
            }
        }
        return false;
    }

    /**
     * The decoded path inside the web app (servlet path plus path info). Unlike the request URI it
     * has no ";name=value" path parameters, so /pages/index.jsf;about.jsf is /pages/index.jsf.
     */
    protected static String requestPath(final HttpServletRequest request) {
        final String servletPath = request.getServletPath();
        final String pathInfo = request.getPathInfo();
        return (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
    }

    /**
     * Does the path name the page? An entry starting with '/' is a path prefix (/module/doc covers
     * /module/doc/...); any other entry is a file name that must be the last part of the path. The
     * old check (the URI merely containing the entry) let /pages/index.jsf;about.jsf, or
     * /jobResults/1/x;login.jsf, through without signing in.
     */
    protected static boolean matchesPage(final String path, final String entry) {
        if (path == null || entry == null || entry.length() == 0) {
            return false;
        }
        if (entry.startsWith("/")) {
            return path.equals(entry) || path.startsWith(entry + "/");
        }
        return path.endsWith("/" + entry);
    }
    
    /**
     * check whether this is just the servlet engine precompiling jsp pages.
     * This must be a request coming from the localhost, with only the one
     * parameter set 'jsp_precompile'
     */
    protected boolean isJspPrecompile(HttpServletRequest request) {
        String rh = request.getRemoteHost();
        String p = request.getParameter("jsp_precompile");

        int numParams = request.getParameterMap().keySet().size();

        // allow jsp precompilation
        return ((p != null) && ("localhost".equals(rh)) && (numParams == 1));
    }
}
