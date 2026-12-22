/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/

package org.genepattern.server.util;

import java.util.regex.Pattern;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Representer;
import org.yaml.snakeyaml.resolver.Resolver;

/**
 * Creates SnakeYAML parsers that only build plain values: maps, lists, strings, numbers, booleans,
 * null, timestamps and binary. A plain {@code new Yaml()} also honours tags such as
 * {@code !!java.net.URLClassLoader [...]}, which create arbitrary Java objects and can be used to
 * run code when the YAML comes from a user (for example a pipeline zip) or from a remote repository.
 *
 * Use this for every YAML document GenePattern reads. A document with a class tag now fails to parse
 * with a ConstructorException instead of creating the object.
 *
 * Written for SnakeYAML 1.33 (the last release that runs on Java 7). With SnakeYAML 2.x, the
 * constructor becomes {@code new SafeConstructor(new LoaderOptions())}.
 *
 * Numbers are read as SnakeYAML 1.6 read them. 1.33 also reads exponents without a sign or a
 * decimal point (1e6, 1.32e6) as floats, so a config value written that way would silently change
 * from the text "1.32e6" to "1320000.0"; {@link Yaml16Resolver} keeps them text.
 */
public final class SafeYaml {
    private SafeYaml() {
    }

    public static Yaml newYaml() {
        return new Yaml(new SafeConstructor(), new Representer(), new DumperOptions(), new Yaml16Resolver());
    }

    /** SnakeYAML 1.33's resolver with SnakeYAML 1.6's float pattern. */
    static final class Yaml16Resolver extends Resolver {
        static final Pattern FLOAT_1_6 = Pattern.compile(
                "^(?:[-+]?(?:[0-9][0-9_]*)\\.[0-9_]*(?:[eE][-+][0-9]+)?"
                + "|[-+]?(?:[0-9][0-9_]*)?\\.[0-9_]+(?:[eE][-+][0-9]+)?"
                + "|[-+]?[0-9][0-9_]*(?::[0-5]?[0-9])+\\.[0-9_]*"
                + "|[-+]?\\.(?:inf|Inf|INF)|\\.(?:nan|NaN|NAN))$");

        @Override
        protected void addImplicitResolvers() {
            // the same as Resolver.addImplicitResolvers in 1.33, except for FLOAT
            addImplicitResolver(Tag.BOOL, BOOL, "yYnNtTfFoO", 10);
            addImplicitResolver(Tag.INT, INT, "-+0123456789");
            addImplicitResolver(Tag.FLOAT, FLOAT_1_6, "-+0123456789.");
            addImplicitResolver(Tag.MERGE, MERGE, "<", 10);
            addImplicitResolver(Tag.NULL, NULL, "~nN\0", 10);
            addImplicitResolver(Tag.NULL, EMPTY, null, 10);
            addImplicitResolver(Tag.TIMESTAMP, TIMESTAMP, "0123456789", 50);
            addImplicitResolver(Tag.YAML, YAML, "!&*", 10);
        }
    }
}
