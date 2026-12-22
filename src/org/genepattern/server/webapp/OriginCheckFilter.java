package org.genepattern.server.webapp;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Locale;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.apache.log4j.Logger;
import org.genepattern.server.config.GpConfig;
import org.genepattern.server.config.GpContext;
import org.genepattern.server.config.ServerConfigurationFactory;

/**
 * Refuses cross-site requests that change something (CSRF): a POST, PUT, DELETE or PATCH whose
 * Origin (or, without one, Referer) is another site. Such a request would otherwise run with the
 * signed-in user's session cookie.
 *
 * Allowed: the page's own site (the request's Host header, or GenePatternURL), origins listed in
 * cors.allowed.origins, requests with no Origin and no Referer (scripts, API clients), and
 * requests that carry an Authorization header (they don't rely on cookies, so a third-party page
 * can't forge them).
 *
 * To turn the check off: origin.check.enabled: false in the server configuration.
 */
public class OriginCheckFilter implements Filter {
    private static final Logger log = Logger.getLogger(OriginCheckFilter.class);

    public static final String PROP_ENABLED = "origin.check.enabled";

    public void init(final FilterConfig filterConfig) throws ServletException {
    }

    public void destroy() {
    }

    public void doFilter(final ServletRequest request, final ServletResponse response, final FilterChain chain)
    throws IOException, ServletException
    {
        if (request instanceof HttpServletRequest && response instanceof HttpServletResponse) {
            final HttpServletRequest req = (HttpServletRequest) request;
            if (isEnabled() && !isAllowed(req)) {
                log.warn("Refused cross-site " + req.getMethod() + " " + req.getRequestURI()
                        + " from Origin=" + req.getHeader("Origin") + ", Referer=" + req.getHeader("Referer")
                        + ", Host=" + req.getHeader("Host"));
                ((HttpServletResponse) response).sendError(HttpServletResponse.SC_FORBIDDEN,
                        "Cross-site request refused");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private static boolean isEnabled() {
        try {
            final GpConfig gpConfig = ServerConfigurationFactory.instance();
            return gpConfig.getGPBooleanProperty(GpContext.getServerContext(), PROP_ENABLED, true);
        }
        catch (Throwable t) {
            return true;
        }
    }

    /** Whether the request may go on. */
    static boolean isAllowed(final HttpServletRequest req) {
        if (!changesState(req.getMethod())) {
            return true;
        }
        if (req.getHeader("Authorization") != null) {
            return true;
        }
        String source = req.getHeader("Origin");
        if (source == null) {
            final String referer = req.getHeader("Referer");
            if (referer == null) {
                return true;
            }
            source = originOf(referer);
            if (source == null) {
                return false;
            }
        }
        if (isSameSite(source, req.getScheme(), req.getHeader("Host"))) {
            return true;
        }
        return CorsFilter.isAllowedOrigin(source, req);
    }

    static boolean changesState(final String method) {
        if (method == null) {
            return false;
        }
        final String m = method.toUpperCase(Locale.ROOT);
        return m.equals("POST") || m.equals("PUT") || m.equals("DELETE") || m.equals("PATCH");
    }

    /**
     * Whether origin ("scheme://host[:port]") is this request's own site: its scheme (https behind
     * the proxy connector, which sets scheme="https") and the host and port in its Host header.
     * "null" and anything that isn't an http(s) origin don't match.
     */
    static boolean isSameSite(final String origin, final String scheme, final String hostHeader) {
        final String o = CorsFilter.normalizeOrigin(origin);
        if (o == null || scheme == null || hostHeader == null || hostHeader.trim().length() == 0) {
            return false;
        }
        final String own = CorsFilter.normalizeOrigin(scheme + "://" + hostHeader.trim());
        return o.equals(own);
    }

    /** "scheme://host[:port]" of a Referer URL, or null if it can't be read. */
    static String originOf(final String referer) {
        try {
            final URL url = new URL(referer);
            final String protocol = url.getProtocol();
            if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) {
                return null;
            }
            if (url.getHost() == null || url.getHost().length() == 0) {
                return null;
            }
            return protocol + "://" + url.getHost() + (url.getPort() >= 0 ? ":" + url.getPort() : "");
        }
        catch (MalformedURLException e) {
            return null;
        }
    }
}
