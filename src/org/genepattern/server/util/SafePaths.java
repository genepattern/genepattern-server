package org.genepattern.server.util;

import java.io.File;
import java.net.URI;

/**
 * Checks for file paths and names that come from requests, uploads, archives or remote servers,
 * so they can't reach outside the folder they are meant for (path traversal, "zip slip").
 *
 * The checks are lexical: a path is refused if it is absolute or has a ".." segment, so it can't
 * climb out of its folder however the folder is laid out. Symbolic links inside a folder are left
 * alone (GenePattern doesn't let users create them).
 */
public final class SafePaths {
    private SafePaths() {
    }

    /** Thrown for a path or name that isn't allowed; an IllegalArgumentException, so callers that catch Exception still refuse the request. */
    public static class UnsafePathException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        public UnsafePathException(final String message) {
            super(message);
        }
    }

    /**
     * Whether the given path is a safe relative path: not null, not absolute (no leading '/' or
     * '\', no drive letter), no NUL character and no ".." segment ('/' and '\' both count as
     * separators). The empty path and "." segments are allowed (they mean the folder itself).
     */
    public static boolean isSafeRelativePath(final String path) {
        if (path == null) {
            return false;
        }
        if (path.indexOf('\0') >= 0) {
            return false;
        }
        if (path.startsWith("/") || path.startsWith("\\")) {
            return false;
        }
        if (path.length() >= 2 && path.charAt(1) == ':') {
            return false;
        }
        for (final String segment : path.split("[/\\\\]", -1)) {
            if ("..".equals(segment)) {
                return false;
            }
        }
        return true;
    }

    /** Returns the path if {@link #isSafeRelativePath(String)}, otherwise throws {@link UnsafePathException}. */
    public static String checkRelativePath(final String path) {
        if (!isSafeRelativePath(path)) {
            throw new UnsafePathException("Not an allowed relative path: " + printable(path));
        }
        return path;
    }

    /**
     * The file at relativePath under root, for a relative path that is safe ({@link #checkRelativePath(String)});
     * otherwise throws {@link UnsafePathException}.
     */
    public static File resolveUnder(final File root, final String relativePath) {
        if (root == null) {
            throw new IllegalArgumentException("root==null");
        }
        checkRelativePath(relativePath);
        final File file = new File(root, relativePath);
        if (!isUnder(root, file)) {
            throw new UnsafePathException("Not an allowed relative path: " + printable(relativePath));
        }
        return file;
    }

    /**
     * Whether a single file name is safe: not empty, not "." or "..", and no '/', '\' or NUL.
     */
    public static boolean isSafeFileName(final String name) {
        if (name == null || name.length() == 0) {
            return false;
        }
        if (".".equals(name) || "..".equals(name)) {
            return false;
        }
        return name.indexOf('/') < 0 && name.indexOf('\\') < 0 && name.indexOf('\0') < 0;
    }

    /** Returns the name if {@link #isSafeFileName(String)}, otherwise throws {@link UnsafePathException}. */
    public static String checkFileName(final String name) {
        if (!isSafeFileName(name)) {
            throw new UnsafePathException("Not an allowed file name: " + printable(name));
        }
        return name;
    }

    /**
     * The last part of a name that may include folders (for example a browser's upload name
     * "C:\Users\me\data.txt" or a Content-Disposition value "../x.txt"), without surrounding quotes
     * or white space; null if what is left isn't a safe file name.
     */
    public static String baseName(final String name) {
        if (name == null) {
            return null;
        }
        String s = name.trim();
        if (s.length() >= 2 && (s.startsWith("\"") && s.endsWith("\"") || s.startsWith("'") && s.endsWith("'"))) {
            s = s.substring(1, s.length() - 1).trim();
        }
        final int i = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (i >= 0) {
            s = s.substring(i + 1);
        }
        return isSafeFileName(s) ? s : null;
    }

    /**
     * Whether file is root or inside it, comparing normalized absolute paths (so "root/../x" is
     * outside), without resolving symbolic links.
     */
    public static boolean isUnder(final File root, final File file) {
        if (root == null || file == null) {
            return false;
        }
        final URI rootUri = root.getAbsoluteFile().toURI().normalize();
        final URI fileUri = file.getAbsoluteFile().toURI().normalize();
        String rootPath = rootUri.getPath();
        final String filePath = fileUri.getPath();
        if (rootPath == null || filePath == null) {
            return false;
        }
        if (!rootPath.endsWith("/")) {
            rootPath = rootPath + "/";
        }
        return filePath.equals(rootPath.substring(0, rootPath.length() - 1)) || filePath.equals(rootPath) || filePath.startsWith(rootPath);
    }

    /** The value for an error message: control characters replaced, at most 200 characters. */
    private static String printable(final String s) {
        if (s == null) {
            return "null";
        }
        final String t = s.replaceAll("[\\p{Cntrl}]", "?");
        return t.length() > 200 ? t.substring(0, 200) + "..." : t;
    }
}
