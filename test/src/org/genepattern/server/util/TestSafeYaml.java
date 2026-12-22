/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * SafeYaml must still read GenePattern's own YAML, but refuse tags that create Java objects.
 */
public class TestSafeYaml {

    @Test
    public void plainValues() {
        final Map<?, ?> map = (Map<?, ?>) SafeYaml.newYaml().load(
                "name: test\ncount: 3\nratio: 0.5\nflag: true\nnothing: null\nexplicitNull: !!null\nlist: [A, B]\n");
        assertEquals("test", map.get("name"));
        assertEquals(3, map.get("count"));
        assertEquals(0.5, map.get("ratio"));
        assertEquals(Boolean.TRUE, map.get("flag"));
        assertNull(map.get("nothing"));
        assertNull(map.get("explicitNull"));
        assertEquals(2, ((List<?>) map.get("list")).size());
    }

    @Test
    public void pipelineDesignerFile() {
        // the format PipelineDesignerFile.write() produces
        final String doc = "version: 0.1\nmodules:\n    0:\n        type: module\n        top: 10px\n        left: 20px\n"
                + "files:\n    1:\n        type: file\n        name: all_aml_test.gct\n        top: 5\n        left: 6\n";
        final Map<?, ?> map = (Map<?, ?>) SafeYaml.newYaml().load(doc);
        assertNotNull(map.get("modules"));
        assertNotNull(map.get("files"));
    }

    private static void assertRejected(final String doc) {
        try {
            final Object obj = SafeYaml.newYaml().load(doc);
            fail("expected the tag to be rejected, but got " + (obj == null ? "null" : obj.getClass().getName()));
        }
        catch (RuntimeException e) {
            // expected: org.yaml.snakeyaml.constructor.ConstructorException
        }
    }

    @Test
    public void rejectsJavaObjectTags() {
        assertRejected("!!java.net.URL [\"http://127.0.0.1/\"]");
        assertRejected("key: !!java.io.File [\"/tmp\"]");
        assertRejected("!!javax.script.ScriptEngineManager [!!java.net.URLClassLoader [[!!java.net.URL [\"file:/tmp/x.jar\"]]]]");
    }

    @Test
    public void plainYamlStillCreatesObjects() {
        // documents why SafeYaml is needed: the default constructor builds the object
        final Object obj = new Yaml().load("!!java.io.File [\"/tmp\"]");
        assertTrue(obj instanceof File);
    }

    /**
     * Every YAML file shipped in resources/ must still parse.
     */
    @Test
    public void shippedResourcesParse() throws Exception {
        final File resourcesDir = new File("resources");
        final File[] files = resourcesDir.listFiles();
        assertNotNull("run from the project root: " + resourcesDir.getAbsolutePath(), files);
        int count = 0;
        for (final File f : files) {
            if (!f.getName().endsWith(".yaml")) {
                continue;
            }
            final InputStream in = new FileInputStream(f);
            try {
                for (final Object doc : SafeYaml.newYaml().loadAll(in)) {
                    // iterating parses each document
                    assertTrue(doc == null || doc instanceof Map || doc instanceof List || doc instanceof String);
                }
                ++count;
            }
            catch (RuntimeException e) {
                throw new AssertionError("failed to parse " + f + ": " + e);
            }
            finally {
                in.close();
            }
        }
        assertTrue("expected some yaml files in resources/", count > 0);
    }
}
