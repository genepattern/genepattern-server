/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.drm;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Helpers for job runners that write a job's command line into a shell script (for example the
 * Slurm runner's sbatch script).
 *
 * The local executor runs a job's argument list directly (ProcessBuilder, no shell), so a parameter
 * value such as {@code x;rm -rf ~} or {@code $(id)} reaches the module as plain text. A runner that
 * joins the arguments into a bash script must quote every argument to keep that behavior; otherwise
 * bash runs whatever a user typed into a text parameter or put in a file name.
 */
public final class ShellQuote {
    private ShellQuote() {
    }

    /**
     * Quote one argument for bash (or any POSIX shell) so that it is passed through unchanged:
     * wrap it in single quotes, and write each single quote inside it as {@code '\''}.
     * Inside single quotes the shell interprets nothing ($, `, \, ", *, ~, ;, |, newlines).
     */
    public static String quote(final String arg) {
        if (arg == null) {
            return "''";
        }
        return "'" + arg.replace("'", "'\\''") + "'";
    }

    /**
     * Join a command line for a shell script: each argument quoted, each preceded by one space.
     */
    public static String join(final List<String> args) {
        final StringBuilder sb = new StringBuilder();
        if (args != null) {
            for (final String arg : args) {
                sb.append(' ').append(quote(arg));
            }
        }
        return sb.toString();
    }

    private static final Pattern DIRECTIVE_VALUE = Pattern.compile("[A-Za-z0-9_.,:=+@/%\\-]+");

    /**
     * Check a value written into a scheduler directive line such as {@code #SBATCH --partition=VALUE}.
     * Some of these values come from job properties, which users can set for some modules; a newline
     * or a space in one would add lines or options to the job script.
     *
     * @return the value, unchanged
     * @throws IllegalArgumentException if it is empty or has a character outside
     *         letters, digits and {@code _ . , : = + @ / % -}
     */
    public static String checkDirectiveValue(final String name, final String value) {
        if (value == null || !DIRECTIVE_VALUE.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid value for " + name + ": '" + value + "'");
        }
        return value;
    }
}
