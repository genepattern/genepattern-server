package org.genepattern.server.util;

import static org.junit.Assert.assertFalse;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileWriter;

import org.junit.Test;
import org.w3c.dom.Document;

public class TestSafeXml {
    private static String xxe(final File secret) {
        return "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"" + secret.toURI() + "\">]><r>&x;</r>";
    }

    private static File secret() throws Exception {
        final File f = File.createTempFile("safexml", ".txt");
        f.deleteOnExit();
        final FileWriter w = new FileWriter(f);
        w.write("TOP-SECRET");
        w.close();
        return f;
    }

    @Test
    public void domDoesNotReadExternalEntities() throws Exception {
        String text;
        try {
            final Document doc = SafeXml.newDocumentBuilderFactory().newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xxe(secret()).getBytes("UTF-8")));
            text = doc.getDocumentElement().getTextContent();
        }
        catch (Exception e) {
            text = ""; // refusing the document is fine too
        }
        assertFalse(text.contains("TOP-SECRET"));
    }

    @Test
    public void jdomDoesNotReadExternalEntities() throws Exception {
        String text;
        try {
            text = SafeXml.newSAXBuilder().build(new ByteArrayInputStream(xxe(secret()).getBytes("UTF-8")))
                    .getRootElement().getText();
        }
        catch (Exception e) {
            text = "";
        }
        assertFalse(text.contains("TOP-SECRET"));
    }
}
