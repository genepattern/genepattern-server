/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.io.IOException;

import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.apache.log4j.Logger;
import org.genepattern.server.database.HibernateUtil;
import org.genepattern.server.webapp.LoginManager;

/**
 * /oauthokta/callback: Okta's redirect back after sign-in (response_mode=query, so GET only).
 * On success the user is logged in to GenePattern in a new session and sent to the return
 * address, a path on this server; on failure, an error page and no redirect.
 */
public class OktaOAuthCallbackServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static final Logger log = Logger.getLogger(OktaOAuthCallbackServlet.class);

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        OktaSettings settings = OktaSettings.fromConfig();
        if (!settings.isEnabled()) {
            OktaPages.error(response, 404, "Okta sign-in is not switched on for this GenePattern server.", request.getContextPath(), false);
            return;
        }
        OktaLoginFlow.Result result;
        try {
            result = OktaLoginFlow.forServer(settings).finish(request);
        }
        catch (OktaException e) {
            log.warn("Okta sign-in refused: " + e.getMessage());
            if (HibernateUtil.isInTransaction()) HibernateUtil.rollbackTransaction();
            OktaPages.error(response, e.getStatus(), e.getUserMessage(), request.getContextPath(), true);
            return;
        }

        // The account link is already committed (OktaAccountLinker.link). Log in to GenePattern
        // now, so pages outside AuthenticationFilter (such as /rest/v1/oauth2/auth) see the user,
        // and commit the login record before handing out the access token. If that fails, sign
        // the session out again rather than leave it half signed in.
        try {
            LoginManager.instance().addUserIdToSession(request, result.userId);
            if (HibernateUtil.isInTransaction()) HibernateUtil.commitTransaction();
        }
        catch (RuntimeException e) {
            log.error("Okta sign-in for " + result.userId + " failed after the account link: " + e);
            HttpSession session = request.getSession(false);
            if (session != null) {
                try {
                    session.invalidate();
                }
                catch (IllegalStateException ignored) {
                    // already invalid
                }
            }
            throw e;
        }
        LoginManager.instance().attachAccessCookie(request, response, result.userId);

        OktaPages.noStore(response);
        response.sendRedirect(result.returnAddress);
    }
}
