/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.apache.commons.codec.binary.Base64;

/**
 * The one place that makes HTTP calls to Okta: discovery, JWKS and the token request.
 *
 * Uses HttpURLConnection, which honours Java's standard proxy settings (https.proxyHost,
 * https.proxyPort, http.nonProxyHosts), so an outbound proxy is set only in JAVA_OPTS.
 * Only https URLs, unless okta.allow.http is set for a mock provider. Never logs bodies.
 */
public class OktaHttp {
    static final int MAX_BODY_BYTES = 1024 * 1024;

    public static class Response {
        public final int status;
        public final String body;

        public Response(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private final int timeoutMillis;
    private final boolean allowHttp;

    public OktaHttp(int timeoutSeconds, boolean allowHttp) {
        this.timeoutMillis = timeoutSeconds * 1000;
        this.allowHttp = allowHttp;
    }

    public Response get(String url) throws IOException {
        HttpURLConnection c = open(url);
        c.setRequestMethod("GET");
        return read(c);
    }

    /**
     * POST an application/x-www-form-urlencoded form. If basicUser is not null, adds HTTP Basic
     * authentication, with user and password form-encoded first (RFC 6749 section 2.3.1).
     */
    public Response postForm(String url, Map<String, String> form, String basicUser, String basicPassword) throws IOException {
        HttpURLConnection c = open(url);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        if (basicUser != null) {
            String pair = encode(basicUser) + ":" + encode(basicPassword);
            c.setRequestProperty("Authorization", "Basic " + new String(Base64.encodeBase64(pair.getBytes(StandardCharsets.UTF_8)), StandardCharsets.US_ASCII));
        }
        byte[] body = formBody(form).getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(body.length);
        OutputStream out = c.getOutputStream();
        try {
            out.write(body);
        }
        finally {
            out.close();
        }
        return read(c);
    }

    /** Refuse anything but https (or http with okta.allow.http). */
    public void checkUrl(String url) throws IOException {
        URL u = new URL(url);
        String p = u.getProtocol();
        if (!"https".equalsIgnoreCase(p) && !(allowHttp && "http".equalsIgnoreCase(p))) {
            throw new IOException("refusing a non-https Okta URL: " + url);
        }
    }

    protected HttpURLConnection open(String url) throws IOException {
        checkUrl(url);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(timeoutMillis);
        c.setReadTimeout(timeoutMillis);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", "GenePattern");
        return c;
    }

    private static Response read(HttpURLConnection c) throws IOException {
        try {
            int status = c.getResponseCode();
            InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream();
            String body = "";
            if (in != null) {
                try {
                    body = readLimited(in);
                }
                finally {
                    in.close();
                }
            }
            return new Response(status, body);
        }
        finally {
            c.disconnect();
        }
    }

    private static String readLimited(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            if (out.size() + n > MAX_BODY_BYTES) throw new IOException("response from Okta is larger than " + MAX_BODY_BYTES + " bytes");
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    static String formBody(Map<String, String> form) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (e.getValue() == null) continue;
            if (sb.length() > 0) sb.append('&');
            sb.append(encode(e.getKey())).append('=').append(encode(e.getValue()));
        }
        return sb.toString();
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        }
        catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
