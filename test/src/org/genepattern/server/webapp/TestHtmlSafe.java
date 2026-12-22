package org.genepattern.server.webapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TestHtmlSafe {
    @Test
    public void html() {
        assertEquals("", HtmlSafe.html(null));
        assertEquals("&lt;script&gt;a&amp;b&quot;&lt;/script&gt;", HtmlSafe.html("<script>a&b\"</script>"));
    }

    @Test
    public void moduleNameOrLsid() {
        assertTrue(HtmlSafe.isModuleNameOrLsid("ConvertLineEndings"));
        assertTrue(HtmlSafe.isModuleNameOrLsid("urn:lsid:broad.mit.edu:cancer.software.genepattern.module.analysis:00002:2"));
        assertFalse(HtmlSafe.isModuleNameOrLsid(null));
        assertFalse(HtmlSafe.isModuleNameOrLsid(""));
        assertFalse(HtmlSafe.isModuleNameOrLsid("a<b"));
        assertFalse(HtmlSafe.isModuleNameOrLsid("a b"));
        assertFalse(HtmlSafe.isModuleNameOrLsid("x\"onmouseover="));
    }

    @Test
    public void localForward() {
        assertTrue(HtmlSafe.isLocalForward("/gp/pages/index.jsf"));
        assertTrue(HtmlSafe.isLocalForward("addTask.jsp?name=urn:lsid:a:b:1"));
        assertFalse(HtmlSafe.isLocalForward("https://evil.example/"));
        assertFalse(HtmlSafe.isLocalForward("//evil.example/"));
        assertFalse(HtmlSafe.isLocalForward("javascript:alert(1)"));
        assertFalse(HtmlSafe.isLocalForward("/gp/\"><script>"));
        assertFalse(HtmlSafe.isLocalForward(null));
    }
}
