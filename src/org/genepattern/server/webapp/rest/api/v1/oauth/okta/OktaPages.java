/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.io.IOException;
import java.io.PrintWriter;

import javax.servlet.http.HttpServletResponse;

/** The error page for a failed or refused Okta sign-in: a message, and no redirect. */
public class OktaPages {
    private OktaPages() {
    }

    public static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Pragma", "no-cache");
    }

    public static void error(HttpServletResponse response, int status, String message, String contextPath, boolean offerSignIn) throws IOException {
        noStore(response);
        response.setStatus(status);
        response.setContentType("text/html;charset=UTF-8");
        PrintWriter w = response.getWriter();
        w.println("<!DOCTYPE html>");
        w.println("<html><head><meta charset=\"UTF-8\"><title>GenePattern sign-in</title></head>");
        w.println("<body style=\"font-family: sans-serif; margin: 2em;\">");
        w.println("<h2>GenePattern sign-in</h2>");
        w.println("<p>" + escape(message) + "</p>");
        if (offerSignIn) {
            w.println("<p><a href=\"" + escape(contextPath) + "/oauthokta\">Sign in again</a></p>");
        }
        w.println("</body></html>");
        w.flush();
    }

    public static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '&': sb.append("&amp;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }
}
