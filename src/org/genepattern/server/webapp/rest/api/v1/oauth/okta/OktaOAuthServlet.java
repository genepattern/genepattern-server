/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.io.IOException;

import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.apache.log4j.Logger;

/**
 * /oauthokta: starts an Okta sign-in and redirects the browser to Okta. Also the initiate login
 * URI for sign-ins started from the Okta dashboard (/oauthokta?iss=...). Answers 404 unless
 * authentication.class is OktaAuthentication and okta.issuer and okta.client.id are set.
 */
public class OktaOAuthServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static final Logger log = Logger.getLogger(OktaOAuthServlet.class);

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        OktaSettings settings = OktaSettings.fromConfig();
        if (!settings.isEnabled()) {
            OktaPages.error(response, 404, "Okta sign-in is not switched on for this GenePattern server.", request.getContextPath(), false);
            return;
        }
        try {
            String location = OktaLoginFlow.forServer(settings).start(request);
            OktaPages.noStore(response);
            response.sendRedirect(location);
        }
        catch (OktaException e) {
            log.error("Okta sign-in could not start: " + e.getMessage());
            OktaPages.error(response, e.getStatus(), e.getUserMessage(), request.getContextPath(), false);
        }
    }
}
