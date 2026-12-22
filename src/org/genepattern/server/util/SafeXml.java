package org.genepattern.server.util;

import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.log4j.Logger;
import org.jdom.input.SAXBuilder;

/**
 * XML parsers for documents that come from users or other servers (pipeline and suite manifests,
 * module and suite repository catalogs), with external entities and external DTDs turned off.
 * Otherwise a document could make the server read its own files or fetch URLs (XXE).
 *
 * A DOCTYPE is still accepted (repository catalogs have one); only what it would load from outside
 * the document is refused. The JDK limits internal entity expansion by itself.
 */
public final class SafeXml {
    private static final Logger log = Logger.getLogger(SafeXml.class);

    static final String EXTERNAL_GENERAL_ENTITIES = "http://xml.org/sax/features/external-general-entities";
    static final String EXTERNAL_PARAMETER_ENTITIES = "http://xml.org/sax/features/external-parameter-entities";
    static final String LOAD_EXTERNAL_DTD = "http://apache.org/xml/features/nonvalidating/load-external-dtd";

    private SafeXml() {
    }

    /** A namespace-unaware DocumentBuilderFactory that loads nothing from outside the document. */
    public static DocumentBuilderFactory newDocumentBuilderFactory() {
        final DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        setFeature(dbf, EXTERNAL_GENERAL_ENTITIES, false);
        setFeature(dbf, EXTERNAL_PARAMETER_ENTITIES, false);
        setFeature(dbf, LOAD_EXTERNAL_DTD, false);
        dbf.setXIncludeAware(false);
        return dbf;
    }

    /** A JDOM SAXBuilder that loads nothing from outside the document. */
    public static SAXBuilder newSAXBuilder() {
        final SAXBuilder builder = new SAXBuilder();
        builder.setFeature(EXTERNAL_GENERAL_ENTITIES, false);
        builder.setFeature(EXTERNAL_PARAMETER_ENTITIES, false);
        builder.setFeature(LOAD_EXTERNAL_DTD, false);
        // JDOM 1.0 doesn't always pass the features above on to the parser, so also answer every
        // external entity or DTD with an empty document
        builder.setEntityResolver(new org.xml.sax.EntityResolver() {
            @Override
            public org.xml.sax.InputSource resolveEntity(final String publicId, final String systemId) {
                return new org.xml.sax.InputSource(new java.io.StringReader(""));
            }
        });
        return builder;
    }

    private static void setFeature(final DocumentBuilderFactory dbf, final String feature, final boolean value) {
        try {
            dbf.setFeature(feature, value);
        }
        catch (Exception e) {
            // a parser without the feature: log it, so a missing protection doesn't go unnoticed
            log.error("XML parser " + dbf.getClass().getName() + " doesn't support " + feature, e);
        }
    }
}
