package org.genepattern.server.webapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class TestCorsFilterOrigin {
    @Test
    public void normalizeOrigin() {
        assertEquals("https://gp.example.org", CorsFilter.normalizeOrigin("https://GP.example.org:443/"));
        assertEquals("http://gp.example.org", CorsFilter.normalizeOrigin("http://gp.example.org:80"));
        assertEquals("https://gp.example.org:8443", CorsFilter.normalizeOrigin("https://gp.example.org:8443"));
        assertNull(CorsFilter.normalizeOrigin(null));
        assertNull(CorsFilter.normalizeOrigin("null"));
        assertNull(CorsFilter.normalizeOrigin("https://gp.example.org/path"));
        assertNull(CorsFilter.normalizeOrigin("file://"));
    }
}
