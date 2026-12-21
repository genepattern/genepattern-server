/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/

package org.genepattern.server.util;

import org.yaml.snakeyaml.Loader;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Creates SnakeYAML parsers that only build plain values: maps, lists, strings, numbers, booleans,
 * null, timestamps and binary. A plain {@code new Yaml()} also honours tags such as
 * {@code !!java.net.URLClassLoader [...]}, which create arbitrary Java objects and can be used to
 * run code when the YAML comes from a user (for example a pipeline zip) or from a remote repository.
 *
 * Use this for every YAML document GenePattern reads. A document with a class tag now fails to parse
 * with a ConstructorException instead of creating the object.
 *
 * SnakeYAML 1.6 has no Yaml(BaseConstructor) constructor, so the constructor is passed through a
 * Loader. After an upgrade to SnakeYAML 1.18 or later (where Loader no longer exists), change this
 * one method to {@code return new Yaml(new SafeConstructor());} (or, with 2.x,
 * {@code new Yaml(new SafeConstructor(new LoaderOptions()))}).
 */
public final class SafeYaml {
    private SafeYaml() {
    }

    public static Yaml newYaml() {
        return new Yaml(new Loader(new SafeConstructor()));
    }
}
