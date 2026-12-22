package org.genepattern.server.util;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLDecoder;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Opening URLs that users give as job inputs, so they can't be used to reach the server itself or
 * services only it can see (SSRF), such as a cloud metadata service at 169.254.169.254.
 *
 * Only http, https and ftp. Never loopback, link-local, "any" or multicast addresses; private
 * (site-local) addresses only when allowed (config url.input.allow.private.addresses, default
 * true, since lab data servers are often on the private network). Each HTTP redirect is followed
 * by hand and checked the same way. Credentials in the URL (https://user:pass@host/) are sent with
 * that connection only, instead of being installed for the whole server.
 */
public final class SafeUrls {
    /** Config setting: whether URL inputs may name private (site-local) addresses such as 10.x.x.x. */
    public static final String PROP_ALLOW_PRIVATE = "url.input.allow.private.addresses";

    private static final int MAX_REDIRECTS = 5;

    private SafeUrls() {
    }

    /** Thrown when a URL isn't allowed; an IOException, so callers report it like a failed download. */
    public static class RefusedUrlException extends IOException {
        private static final long serialVersionUID = 1L;

        public RefusedUrlException(final String message) {
            super(message);
        }
    }

    /** Why the URL isn't allowed, or null if it is. Resolves the host name. */
    public static String whyRefused(final URL url, final boolean allowPrivate) {
        if (url == null) {
            return "no URL";
        }
        final String protocol = url.getProtocol() == null ? "" : url.getProtocol().toLowerCase(Locale.ROOT);
        if (!"http".equals(protocol) && !"https".equals(protocol) && !"ftp".equals(protocol)) {
            return "URL inputs must use http, https or ftp: " + url.getProtocol();
        }
        final String host = url.getHost();
        if (host == null || host.length() == 0) {
            return "URL has no host: " + url;
        }
        final InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        }
        catch (UnknownHostException e) {
            return "Unknown host: " + host;
        }
        for (final InetAddress a : addresses) {
            final String why = whyRefused(a, allowPrivate);
            if (why != null) {
                return "URL inputs can't use " + host + " (" + why + ")";
            }
        }
        return null;
    }

    static String whyRefused(final InetAddress a, final boolean allowPrivate) {
        if (a.isLoopbackAddress()) {
            return "a loopback address";
        }
        if (a.isLinkLocalAddress()) {
            return "a link-local address";
        }
        if (a.isAnyLocalAddress()) {
            return "the 'any' address";
        }
        if (a.isMulticastAddress()) {
            return "a multicast address";
        }
        if (!allowPrivate && (a.isSiteLocalAddress() || isUniqueLocalIpv6(a))) {
            return "a private address";
        }
        return null;
    }

    /** IPv6 unique local addresses (fc00::/7), which Java doesn't count as site-local. */
    private static boolean isUniqueLocalIpv6(final InetAddress a) {
        final byte[] b = a.getAddress();
        return b.length == 16 && (b[0] & 0xfe) == 0xfc;
    }

    /**
     * Open the URL after checking it, following and checking HTTP redirects (at most 5, and never
     * from https to http).
     */
    public static URLConnection open(final URL url, final boolean allowPrivate) throws IOException {
        URL current = url;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            final String why = whyRefused(current, allowPrivate);
            if (why != null) {
                throw new RefusedUrlException(why);
            }
            final URLConnection conn = current.openConnection();
            if (!(conn instanceof HttpURLConnection)) {
                return conn; // ftp: the URL handler uses user:pass from the URL itself
            }
            final HttpURLConnection http = (HttpURLConnection) conn;
            http.setInstanceFollowRedirects(false);
            setBasicAuth(http, current);
            final int code = http.getResponseCode();
            if (code < 300 || code >= 400 || code == 304) {
                return http;
            }
            final String location = http.getHeaderField("Location");
            http.disconnect();
            if (location == null) {
                throw new IOException("Redirect without a Location from " + current);
            }
            final URL next = new URL(current, location);
            if ("https".equalsIgnoreCase(current.getProtocol()) && !"https".equalsIgnoreCase(next.getProtocol())) {
                throw new RefusedUrlException("Redirect from https to " + next.getProtocol() + " refused: " + next);
            }
            current = next;
        }
        throw new IOException("Too many redirects from " + url);
    }

    private static void setBasicAuth(final HttpURLConnection http, final URL url) throws IOException {
        final String userInfo = url.getUserInfo();
        if (userInfo == null || userInfo.indexOf(':') < 0) {
            return;
        }
        final String decoded = URLDecoder.decode(userInfo, "UTF-8");
        final String token = javax.xml.bind.DatatypeConverter.printBase64Binary(decoded.getBytes("UTF-8"));
        http.setRequestProperty("Authorization", "Basic " + token);
    }
}
