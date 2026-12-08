/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.commons.codec.binary.Base64;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

/** HTTPS only, form posts with client authentication, and Java's proxy settings. */
public class TestOktaHttp {
    private static final String[] PROXY_PROPS = { "https.proxyHost", "https.proxyPort", "http.proxyHost", "http.proxyPort", "http.nonProxyHosts" };
    private final Map<String, String> savedProps = new LinkedHashMap<String, String>();
    private HttpServer server;

    @Before
    public void saveProps() {
        for (String p : PROXY_PROPS) savedProps.put(p, System.getProperty(p));
    }

    @After
    public void restore() {
        for (Map.Entry<String, String> e : savedProps.entrySet()) {
            if (e.getValue() == null) System.clearProperty(e.getKey());
            else System.setProperty(e.getKey(), e.getValue());
        }
        if (server != null) server.stop(0);
    }

    @Test
    public void httpsOnly() throws Exception {
        OktaHttp http = new OktaHttp(5, false);
        http.checkUrl("https://sbp.okta.com/oauth2/v1/token");
        for (String bad : new String[] { "http://sbp.okta.com/oauth2/v1/token", "file:///etc/passwd", "ftp://x/y" }) {
            try {
                http.get(bad);
                fail(bad);
            }
            catch (IOException e) {
                assertTrue(e.getMessage().contains("non-https"));
            }
        }
        // okta.allow.http, for a mock provider
        new OktaHttp(5, true).checkUrl("http://mock-oauth2:8080/default/token");
    }

    @Test
    public void usesTheProxyFromSystemProperties() throws Exception {
        final ServerSocket proxy = new ServerSocket();
        proxy.bind(new InetSocketAddress("127.0.0.1", 0));
        final String[] firstLine = new String[1];
        Thread t = new Thread() {
            public void run() {
                try {
                    Socket s = proxy.accept();
                    BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                    firstLine[0] = r.readLine();
                    OutputStream out = s.getOutputStream();
                    out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    s.close();
                }
                catch (IOException e) {
                    // the test fails on firstLine
                }
            }
        };
        t.start();
        System.setProperty("https.proxyHost", "127.0.0.1");
        System.setProperty("https.proxyPort", String.valueOf(proxy.getLocalPort()));
        System.setProperty("http.nonProxyHosts", "localhost");
        try {
            new OktaHttp(5, false).get("https://sbp.okta.example/.well-known/openid-configuration");
            fail("the fake proxy refuses the tunnel");
        }
        catch (IOException expected) {
            // CONNECT refused
        }
        t.join(5000);
        proxy.close();
        assertEquals("CONNECT sbp.okta.example:443 HTTP/1.1", firstLine[0]);
    }

    /** A local token endpoint (plain http, as with okta.allow.http) that records the request. */
    private String startServer(final String[] auth, final String[] body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", new HttpHandler() {
            public void handle(HttpExchange ex) throws IOException {
                auth[0] = ex.getRequestHeaders().getFirst("Authorization");
                InputStream in = ex.getRequestBody();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[1024];
                int n;
                while ((n = in.read(buf)) != -1) b.write(buf, 0, n);
                body[0] = new String(b.toByteArray(), StandardCharsets.UTF_8);
                byte[] resp = "{\"error\":\"invalid_grant\"}".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(400, resp.length);
                ex.getResponseBody().write(resp);
                ex.close();
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/token";
    }

    @Test
    public void postFormWithBasicAuth() throws Exception {
        System.clearProperty("http.proxyHost");
        String[] auth = new String[1];
        String[] body = new String[1];
        String url = startServer(auth, body);
        Map<String, String> form = new LinkedHashMap<String, String>();
        form.put("grant_type", "authorization_code");
        form.put("redirect_uri", "https://gp.example.org/gp/oauthokta/callback");
        OktaHttp.Response r = new OktaHttp(5, true).postForm(url, form, "client:id", "s3cr&t");
        assertEquals(400, r.status);
        assertEquals("{\"error\":\"invalid_grant\"}", r.body);
        assertEquals("grant_type=authorization_code&redirect_uri=https%3A%2F%2Fgp.example.org%2Fgp%2Foauthokta%2Fcallback", body[0]);
        // RFC 6749 2.3.1: id and secret form-encoded, then base64
        String decoded = new String(Base64.decodeBase64(auth[0].substring("Basic ".length())), StandardCharsets.UTF_8);
        assertEquals("client%3Aid:s3cr%26t", decoded);
    }
}
