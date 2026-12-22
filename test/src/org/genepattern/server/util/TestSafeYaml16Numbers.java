package org.genepattern.server.util;

import static org.junit.Assert.assertEquals;

import java.util.Map;

import org.junit.Test;

/** SafeYaml reads values as SnakeYAML 1.6 did, so config files mean the same after the 1.33 upgrade. */
public class TestSafeYaml16Numbers {
    private static Object v(final String s) {
        return ((Map<?, ?>) SafeYaml.newYaml().load("v: " + s)).get("v");
    }

    @Test
    public void sameAsSnakeYaml16() {
        assertEquals("1.32e6", v("1.32e6"));
        assertEquals("1e6", v("1e6"));
        assertEquals(1.5, v("1.5"));
        assertEquals(1000.0, v("1.0E+3"));
        assertEquals(0.5, v(".5"));
        assertEquals(1000, v("1_000"));
        assertEquals(330, v("5:30"));
        assertEquals(10, v("012"));
        assertEquals(31, v("0x1F"));
        assertEquals("1.2.3", v("1.2.3"));
        assertEquals(Boolean.TRUE, v("yes"));
        assertEquals(null, v("~"));
        assertEquals("8Gb", v("8Gb"));
    }
}
