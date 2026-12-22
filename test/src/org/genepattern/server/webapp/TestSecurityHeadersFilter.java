package org.genepattern.server.webapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class TestSecurityHeadersFilter {
    @Test
    public void frameOptions() {
        assertEquals("SAMEORIGIN", SecurityHeadersFilter.frameOptions(null));
        assertEquals("SAMEORIGIN", SecurityHeadersFilter.frameOptions("SAMEORIGIN"));
        assertEquals("SAMEORIGIN", SecurityHeadersFilter.frameOptions("sameorigin"));
        assertEquals("SAMEORIGIN", SecurityHeadersFilter.frameOptions("ALLOW-FROM https://x.org"));
        assertEquals("DENY", SecurityHeadersFilter.frameOptions(" deny "));
        assertNull(SecurityHeadersFilter.frameOptions("none"));
        assertNull(SecurityHeadersFilter.frameOptions("off"));
    }
}
