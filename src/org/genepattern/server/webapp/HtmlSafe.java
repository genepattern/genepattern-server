package org.genepattern.server.webapp;

import org.apache.commons.lang.StringEscapeUtils;

/**
 * Checks and escaping for request values that the older JSP pages (addTask.jsp, saveTask.jsp,
 * viewPipeline.jsp, getTaskDocError.jsp) print into HTML and JavaScript.
 */
public final class HtmlSafe {
    private HtmlSafe() {
    }

    /** HTML-escaped text ("" for null), for element text and double-quoted attributes. */
    public static String html(final String s) {
        return s == null ? "" : StringEscapeUtils.escapeHtml(s);
    }

    /**
     * Whether a module or pipeline name or LSID from a request has only the characters such names
     * use (letters, digits, '.', '_', '-', ':'), so it is safe to print in HTML and JavaScript.
     */
    public static boolean isModuleNameOrLsid(final String s) {
        return s != null && s.length() > 0 && s.length() <= 500 && s.matches("[A-Za-z0-9._:\\-]+");
    }

    /**
     * Whether a "forward" value from a request is a link to a page of this web app: a relative
     * path with no scheme, no "//", no quotes, angle brackets, back slashes or white space.
     * Anything else would let a link send users to another site or run script.
     */
    public static boolean isLocalForward(final String s) {
        if (s == null || s.length() == 0 || s.length() > 2000) {
            return false;
        }
        // only URL characters (no quotes, spaces, '<', '>' or '\\'), no "//" (another host), and no
        // ':' before the first '/', '?' or '#' (a scheme such as "javascript:" or "https:");
        // LSIDs in the query ("?name=urn:lsid:...") are fine
        if (s.indexOf("//") >= 0 || !s.matches("[A-Za-z0-9._~!$&*+,;=:@%/?#\\-]+")) {
            return false;
        }
        final String head = s.split("[/?#]", 2)[0];
        return head.indexOf(':') < 0;
    }
}
