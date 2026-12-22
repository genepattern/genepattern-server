package org.genepattern.server.webapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import javax.servlet.http.HttpServletRequest;

import org.junit.Test;

public class TestOriginCheckFilter {

    private static HttpServletRequest req(String method, String host, String origin, String referer, String authorization) {
        // behind the proxy: Tomcat's 8081 connector reports https; 127.0.0.1:8080 is plain http
        return req(host.startsWith("127.0.0.1") ? "http" : "https", method, host, origin, referer, authorization);
    }

    private static HttpServletRequest req(String scheme, String method, String host, String origin, String referer, String authorization) {
        HttpServletRequest r = mock(HttpServletRequest.class);
        when(r.getScheme()).thenReturn(scheme);
        when(r.getMethod()).thenReturn(method);
        when(r.getHeader("Host")).thenReturn(host);
        when(r.getHeader("Origin")).thenReturn(origin);
        when(r.getHeader("Referer")).thenReturn(referer);
        when(r.getHeader("Authorization")).thenReturn(authorization);
        return r;
    }

    @Test
    public void sameSitePostAllowed() {
        assertTrue(OriginCheckFilter.isAllowed(req("POST", "genepattern.sbpdiscovery.org", "https://genepattern.sbpdiscovery.org", null, null)));
        assertTrue(OriginCheckFilter.isAllowed(req("POST", "genepattern.sbpdiscovery.org:8443", "https://genepattern.sbpdiscovery.org:8443", null, null)));
        assertTrue(OriginCheckFilter.isAllowed(req("POST", "GenePattern.SBPdiscovery.org", "https://genepattern.sbpdiscovery.org:443", null, null)));
        assertTrue(OriginCheckFilter.isAllowed(req("DELETE", "127.0.0.1:8080", "http://127.0.0.1:8080", null, null)));
    }

    @Test
    public void crossSitePostRefused() {
        assertFalse(OriginCheckFilter.isAllowed(req("POST", "genepattern.sbpdiscovery.org", "https://evil.example.com", null, null)));
        // same host, other port: another site
        assertFalse(OriginCheckFilter.isAllowed(req("POST", "genepattern.sbpdiscovery.org", "https://genepattern.sbpdiscovery.org:8443", null, null)));
        assertFalse(OriginCheckFilter.isAllowed(req("PUT", "genepattern.sbpdiscovery.org:8443", "https://genepattern.sbpdiscovery.org", null, null)));
        // a look-alike host
        assertFalse(OriginCheckFilter.isAllowed(req("POST", "genepattern.sbpdiscovery.org", "https://genepattern.sbpdiscovery.org.evil.com", null, null)));
        // sandboxed frames and no-referrer pages send "null"
        assertFalse(OriginCheckFilter.isAllowed(req("POST", "genepattern.sbpdiscovery.org", "null", null, null)));
        // http page posting to the https site
        assertFalse(OriginCheckFilter.isAllowed(req("POST", "genepattern.sbpdiscovery.org", "http://genepattern.sbpdiscovery.org", null, null)));
    }

    @Test
    public void plainHttpServer() {
        assertTrue(OriginCheckFilter.isAllowed(req("http", "POST", "gp.example.org:8080", "http://gp.example.org:8080", null, null)));
        assertFalse(OriginCheckFilter.isAllowed(req("http", "POST", "gp.example.org:8080", "https://gp.example.org:8080", null, null)));
    }

    @Test
    public void refererUsedWithoutOrigin() {
        assertTrue(OriginCheckFilter.isAllowed(req("POST", "gp.example.org", null, "https://gp.example.org/gp/pages/login.jsf", null)));
        assertFalse(OriginCheckFilter.isAllowed(req("POST", "gp.example.org", null, "https://evil.example.com/page.html", null)));
        assertFalse(OriginCheckFilter.isAllowed(req("POST", "gp.example.org", null, "not a url", null)));
    }

    @Test
    public void noOriginNoRefererAllowed() {
        // curl, scripts and API clients
        assertTrue(OriginCheckFilter.isAllowed(req("POST", "gp.example.org", null, null, null)));
    }

    @Test
    public void authorizationHeaderAllowed() {
        assertTrue(OriginCheckFilter.isAllowed(req("POST", "gp.example.org", "https://notebook.example.org", null, "Bearer abc")));
    }

    @Test
    public void readsNotChecked() {
        assertTrue(OriginCheckFilter.isAllowed(req("GET", "gp.example.org", "https://evil.example.com", null, null)));
        assertTrue(OriginCheckFilter.isAllowed(req("HEAD", "gp.example.org", "https://evil.example.com", null, null)));
        assertTrue(OriginCheckFilter.isAllowed(req("OPTIONS", "gp.example.org", "https://evil.example.com", null, null)));
    }

    @Test
    public void originOf() {
        assertEquals("https://gp.example.org", OriginCheckFilter.originOf("https://gp.example.org/gp/x?y=1"));
        assertEquals("http://gp.example.org:8080", OriginCheckFilter.originOf("http://gp.example.org:8080/gp/"));
        assertNull(OriginCheckFilter.originOf("file:///etc/passwd"));
        assertNull(OriginCheckFilter.originOf("garbage"));
    }
}
