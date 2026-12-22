package org.genepattern.server.util;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.net.InetAddress;
import java.net.URL;

import org.junit.Test;

public class TestSafeUrls {
    private static InetAddress ip(final String s) throws Exception {
        return InetAddress.getByName(s); // a literal: no DNS lookup
    }

    @Test
    public void schemes() throws Exception {
        assertNotNull(SafeUrls.whyRefused(new URL("file:///etc/passwd"), true));
        assertNotNull(SafeUrls.whyRefused(new URL("jar:file:/tmp/x.jar!/a"), true));
        assertNull(SafeUrls.whyRefused(new URL("https://93.184.216.34/data.gct"), false));
        assertNull(SafeUrls.whyRefused(new URL("ftp://93.184.216.34/data.gct"), false));
    }

    @Test
    public void alwaysRefusedAddresses() throws Exception {
        assertNotNull(SafeUrls.whyRefused(ip("127.0.0.1"), true));
        assertNotNull(SafeUrls.whyRefused(ip("::1"), true));
        assertNotNull(SafeUrls.whyRefused(ip("169.254.169.254"), true)); // cloud metadata
        assertNotNull(SafeUrls.whyRefused(ip("0.0.0.0"), true));
        assertNotNull(SafeUrls.whyRefused(ip("224.0.0.1"), true));
        assertNotNull(SafeUrls.whyRefused(new URL("http://127.0.0.1:8080/gp/"), true));
    }

    @Test
    public void privateAddressesOnlyWhenAllowed() throws Exception {
        for (final String a : new String[] { "10.1.2.3", "172.16.0.1", "192.168.1.1", "fd00::1" }) {
            assertNull(a, SafeUrls.whyRefused(ip(a), true));
            assertNotNull(a, SafeUrls.whyRefused(ip(a), false));
        }
        assertNull(SafeUrls.whyRefused(ip("8.8.8.8"), false));
        assertNull(SafeUrls.whyRefused(ip("2001:4860:4860::8888"), false));
    }
}
