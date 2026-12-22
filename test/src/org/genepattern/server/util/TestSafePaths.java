package org.genepattern.server.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;

import org.junit.Test;

public class TestSafePaths {
    private static final File ROOT = new File("/opt/genepattern/users/ted/uploads");

    @Test
    public void safeRelativePaths() {
        for (final String p : new String[] { "", ".", "./", "a.txt", "dir/a.txt", "./dir/a.txt", "a..b.txt", "..a", "a..", "dir/.hidden", "with space/x y.gct" }) {
            assertTrue("should be allowed: " + p, SafePaths.isSafeRelativePath(p));
        }
    }

    @Test
    public void unsafeRelativePaths() {
        for (final String p : new String[] { null, "..", "../x", "a/../../x", "a/..", "a\\..\\x", "..\\x", "/etc/passwd", "\\x", "C:\\x", "c:x", "a\0b", "a/b/../../../c" }) {
            assertFalse("should be refused: " + p, SafePaths.isSafeRelativePath(p));
        }
    }

    @Test
    public void resolveUnder() {
        assertEquals(new File(ROOT, "dir/a.txt"), SafePaths.resolveUnder(ROOT, "dir/a.txt"));
        assertEquals(new File(ROOT, ""), SafePaths.resolveUnder(ROOT, ""));
        for (final String p : new String[] { "../x", "/etc/passwd", "a/../../x", "..\\..\\x" }) {
            try {
                SafePaths.resolveUnder(ROOT, p);
                fail("should be refused: " + p);
            }
            catch (SafePaths.UnsafePathException e) {
                // expected
            }
        }
    }

    @Test
    public void fileNames() {
        for (final String n : new String[] { "a.txt", "a..txt", ".hidden", "x y" }) {
            assertTrue(n, SafePaths.isSafeFileName(n));
        }
        for (final String n : new String[] { null, "", ".", "..", "a/b", "a\\b", "../x", "a\0" }) {
            assertFalse(String.valueOf(n), SafePaths.isSafeFileName(n));
        }
        assertEquals("a.txt", SafePaths.checkFileName("a.txt"));
        try {
            SafePaths.checkFileName("../a.jsp");
            fail("should be refused");
        }
        catch (IllegalArgumentException e) {
            // expected: UnsafePathException is an IllegalArgumentException
        }
    }

    @Test
    public void baseName() {
        assertEquals("data.txt", SafePaths.baseName("C:\\Users\\me\\data.txt"));
        assertEquals("x.jsp", SafePaths.baseName("../../webapps/gp/x.jsp"));
        assertEquals("report.pdf", SafePaths.baseName("\"report.pdf\""));
        assertEquals("a b.gct", SafePaths.baseName("  a b.gct "));
        assertNull(SafePaths.baseName(".."));
        assertNull(SafePaths.baseName("dir/"));
        assertNull(SafePaths.baseName(""));
        assertNull(SafePaths.baseName(null));
    }

    @Test
    public void isUnder() {
        assertTrue(SafePaths.isUnder(ROOT, ROOT));
        assertTrue(SafePaths.isUnder(ROOT, new File(ROOT, "a/b.txt")));
        assertFalse(SafePaths.isUnder(ROOT, new File(ROOT, "../other/x")));
        assertFalse(SafePaths.isUnder(ROOT, new File("/opt/genepattern/users/ted/uploads-other/x")));
        assertFalse(SafePaths.isUnder(ROOT, new File("/etc/passwd")));
        assertFalse(SafePaths.isUnder(null, ROOT));
    }
}
