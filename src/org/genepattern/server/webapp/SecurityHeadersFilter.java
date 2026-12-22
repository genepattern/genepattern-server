package org.genepattern.server.webapp;

import java.io.IOException;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletResponse;

import org.genepattern.server.config.GpConfig;
import org.genepattern.server.config.GpContext;
import org.genepattern.server.config.ServerConfigurationFactory;

/**
 * Adds browser security headers to GenePattern's own pages and REST responses:
 * <ul>
 * <li>X-Frame-Options (default SAMEORIGIN): other sites can't show GenePattern pages in a frame
 *     (clickjacking). GenePattern's own frames are on the same site. Set "frame.options" in the
 *     server configuration to DENY, or to "none" to send no header (for a site that embeds
 *     GenePattern pages from another domain).</li>
 * <li>X-Content-Type-Options: nosniff, so a response is used only as its declared type.</li>
 * <li>Referrer-Policy: strict-origin-when-cross-origin, so other sites see only the server's
 *     address, never page URLs and their parameters.</li>
 * </ul>
 * A page can still set its own value afterwards (sql.jsp sends DENY, the password reset page its
 * own Referrer-Policy). Mapped to pages and REST in web.xml, not to static files or job results.
 */
public class SecurityHeadersFilter implements Filter {
    public static final String PROP_FRAME_OPTIONS = "frame.options";

    public void init(final FilterConfig filterConfig) throws ServletException {
    }

    public void destroy() {
    }

    public void doFilter(final ServletRequest request, final ServletResponse response, final FilterChain chain)
    throws IOException, ServletException
    {
        if (response instanceof HttpServletResponse) {
            final HttpServletResponse resp = (HttpServletResponse) response;
            final String frameOptions = frameOptions(configuredFrameOptions());
            if (frameOptions != null) {
                resp.setHeader("X-Frame-Options", frameOptions);
            }
            resp.setHeader("X-Content-Type-Options", "nosniff");
            resp.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
        }
        chain.doFilter(request, response);
    }

    private static String configuredFrameOptions() {
        try {
            final GpConfig gpConfig = ServerConfigurationFactory.instance();
            return gpConfig.getGPProperty(GpContext.getServerContext(), PROP_FRAME_OPTIONS, "SAMEORIGIN");
        }
        catch (Throwable t) {
            return "SAMEORIGIN";
        }
    }

    /** The header value for a frame.options setting: SAMEORIGIN or DENY, or null for "none". */
    static String frameOptions(final String setting) {
        if (setting == null) {
            return "SAMEORIGIN";
        }
        final String s = setting.trim().toUpperCase(java.util.Locale.ROOT);
        if (s.equals("NONE") || s.equals("OFF") || s.equals("FALSE")) {
            return null;
        }
        if (s.equals("DENY")) {
            return "DENY";
        }
        return "SAMEORIGIN";
    }
}
