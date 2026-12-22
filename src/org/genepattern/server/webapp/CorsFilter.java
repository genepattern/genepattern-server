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

/**
 * Filter to enable cross-origin resource sharing (CORS) of GP data files with 3rd party Javascript libraries
 * such as the Javascript Heatmap Viewer, (https://github.com/jheatmap/jheatmap). 
 * 
 * @see <a href="http://enable-cors.org/">http://enable-cors.org/</a>
 * @see <a href="http://www.w3.org/wiki/CORS">http://www.w3.org/wiki/CORS</a>
 * @see <a href="http://www.w3.org/TR/cors/">http://www.w3.org/TR/cors/</a>
 * @author pcarr
 * 
 * Curl templates to validate CORS requests,
 * <pre>
   -H "Origin: http://www.broadinstitute.org", simulate HTTP call from jheatmap.js loaded from the 'www.broadinstitite.org' domain.
   -u <username>:<password>, use HTTP Basic Authentication credentials
   </pre>
 * <ul>
 * <li>case 1: validate HTTP Basic Auth response
   curl --verbose -H "Origin: http://www.broadinstitute.org" {gctUrl}
   Expecting a 401 response.
   <li>case 2: validate file download
   curl --verbose -u {username}:{password} -H "Origin: http://www.broadinstitute.org" {gctUrl}
 * </ul>
 * 
 * Examples
 * <pre>
   # download user uploads file
   curl --verbose -u test:test -H "Origin: http://www.broadinstitute.org" http://gpdev.broadinstitute.org/gp/users/test/all_aml_test.gct

   # download job results file
   curl --verbose -u test:test -H "Origin: http://www.broadinstitute.org" http://gpdev.broadinstitute.org/gp/jobResults/63444/all_aml_test.cvt.gct

   # download server file path file
   curl --verbose -u test:test -H "Origin: http://www.broadinstitute.org" http://gpdev.broadinstitute.org/gp/data//xchip/gpdev/public_data/all_aml_test.gct
 * </pre>
 *
 */


public class CorsFilter implements Filter {
    
    /** Config setting: the browser origins (e.g. "https://notebook.example.org") allowed to call GenePattern with the user's cookies. */
    public static final String PROP_ALLOWED_ORIGINS = "cors.allowed.origins";

    /**
     * CORS headers for a cross-origin request.
     *
     * An origin listed in cors.allowed.origins (or the server's own) gets its origin back with
     * Access-Control-Allow-Credentials, so the browser sends the user's GenePattern cookies.
     * Any other origin gets "*" without credentials: it can still call the REST API with its own
     * Authorization header (a token or a password), but can't act as a signed-in user through the
     * browser's cookies. (Before Dec 2026 every origin got credentials, so any web site a
     * signed-in user visited could read their data.)
     */
    public static final void applyCorsHeaders(final HttpServletRequest request, final HttpServletResponse response) {
        final String origin = request.getHeader("Origin");
        final boolean trusted = origin != null && isAllowedOrigin(origin, request);
        if (trusted) {
            response.setHeader("Access-Control-Allow-Origin", origin);
            response.setHeader("Access-Control-Allow-Credentials", "true");
            response.addHeader("Vary", "Origin");
        }
        else {
            response.setHeader("Access-Control-Allow-Origin", "*");
        }

        String reqMethods = request.getHeader("Access-Control-Request-Method");
        if (reqMethods == null) {
            reqMethods = "GET, POST, OPTIONS";
        }

        response.setHeader("Access-Control-Allow-Methods", reqMethods);

        String reqHead = request.getHeader("Access-Control-Request-Headers");

        if(null != reqHead && !reqHead.equals("")){
            response.setHeader("Access-Control-Allow-Headers", reqHead);
        }
    }

    /** Whether origin is this server's own origin or listed in cors.allowed.origins. */
    static boolean isAllowedOrigin(final String origin, final HttpServletRequest request) {
        final String o = normalizeOrigin(origin);
        if (o == null) {
            return false;
        }
        try {
            final org.genepattern.server.config.GpConfig gpConfig = org.genepattern.server.config.ServerConfigurationFactory.instance();
            final org.genepattern.server.config.GpContext serverContext = org.genepattern.server.config.GpContext.getServerContext();
            final java.net.URL gpUrl = gpConfig.getGenePatternURL();
            if (gpUrl != null && o.equals(normalizeOrigin(gpUrl.getProtocol() + "://" + gpUrl.getAuthority()))) {
                return true;
            }
            final org.genepattern.server.config.Value value = gpConfig.getValue(serverContext, PROP_ALLOWED_ORIGINS);
            if (value != null) {
                for (final String allowed : value.getValues()) {
                    if (o.equals(normalizeOrigin(allowed))) {
                        return true;
                    }
                }
            }
        }
        catch (Throwable t) {
            // no config: only "*" without credentials
        }
        return false;
    }

    /** "scheme://host[:port]" in lower case without a trailing slash, or null if it isn't one. */
    static String normalizeOrigin(final String origin) {
        if (origin == null) {
            return null;
        }
        String o = origin.trim().toLowerCase(java.util.Locale.ROOT);
        while (o.endsWith("/")) {
            o = o.substring(0, o.length() - 1);
        }
        if (!o.matches("https?://[a-z0-9.\\-]+(:[0-9]+)?")) {
            return null;
        }
        if (o.startsWith("https://") && o.endsWith(":443")) {
            o = o.substring(0, o.length() - 4);
        }
        else if (o.startsWith("http://") && o.endsWith(":80")) {
            o = o.substring(0, o.length() - 3);
        }
        return o;
    }

    @Override
    public void init(FilterConfig arg0) throws ServletException {
    }


    @Override
    public void destroy() {
    }
    
    @Override
    public void doFilter(
            final ServletRequest req, 
            final ServletResponse resp,
            final FilterChain chain
    ) 
    throws IOException, ServletException {

        final HttpServletRequest request = (HttpServletRequest)req;
        final HttpServletResponse response = (HttpServletResponse)resp;
        
        applyCorsHeaders(request, response);
        chain.doFilter(request, response);
    }


}
