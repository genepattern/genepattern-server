package org.genepattern.server.database;

import java.io.UnsupportedEncodingException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.text.NumberFormat;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;
import javax.servlet.jsp.JspWriter;

import org.apache.commons.codec.binary.Hex;
import org.apache.commons.lang.StringEscapeUtils;
import org.apache.log4j.Logger;
import org.genepattern.server.webservice.server.dao.AdminDAO;
import org.genepattern.util.StringUtils;

/**
 * Helpers for the admin-only sql.jsp page.
 *
 * Security notes: the page checks the adminServer permission itself, runs a query only for a POST
 * that carries the per-session token from {@link #getToken(HttpSession)} (so a link or a form on
 * another site can't make an admin's browser run SQL), escapes everything it prints, and logs who
 * ran which statement.
 */
public class SqlJsp {
    private static final Logger log = Logger.getLogger(SqlJsp.class);

    /** Session attribute holding the sql.jsp form token. */
    public static final String TOKEN_ATTR = "org.genepattern.sqlJsp.token";
    /** Name of the hidden form field carrying the token. */
    public static final String TOKEN_PARAM = "sqlToken";

    private static final SecureRandom random = new SecureRandom();

    /** The form token for this session, created on first use. */
    public static String getToken(final HttpSession session) {
        synchronized (session) {
            String token = (String) session.getAttribute(TOKEN_ATTR);
            if (token == null) {
                final byte[] bytes = new byte[32];
                random.nextBytes(bytes);
                token = new String(Hex.encodeHex(bytes));
                session.setAttribute(TOKEN_ATTR, token);
            }
            return token;
        }
    }

    /**
     * True only for a POST whose token parameter matches the session's token. A request that fails
     * this check must not run the query.
     */
    public static boolean isAllowedToRun(final HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        final HttpSession session = request.getSession(false);
        if (session == null) {
            return false;
        }
        final String expected = (String) session.getAttribute(TOKEN_ATTR);
        final String actual = request.getParameter(TOKEN_PARAM);
        if (expected == null || actual == null) {
            return false;
        }
        try {
            return MessageDigest.isEqual(expected.getBytes("UTF-8"), actual.getBytes("UTF-8"));
        }
        catch (UnsupportedEncodingException e) {
            return false;
        }
    }

    /** HTML-escape a value for the page (text or a double-quoted attribute); null stays null. */
    public static String esc(final String value) {
        return value == null ? null : StringEscapeUtils.escapeHtml(value);
    }

    /** Record who ran which statement. */
    public static void logQuery(final String userId, final String query) {
        log.info("sql.jsp: user '" + userId + "' ran: " + query.replace('\r', ' ').replace('\n', ' '));
    }

    public static String trimQuery(final String queryIn) {
        if (queryIn==null) {
            return "";
        }
        // trim off trailing CR and LF's, since they will be recorded in the log!
        String query = queryIn.trim();
        while (query.length() > 0 && Character.isWhitespace(query.charAt(query.length() - 1))) {
            query = query.substring(0, query.length() - 1);
        }
        return query;
    }

    public static void formatQuery(final String query, JspWriter out) throws Throwable {
        try {
            AdminDAO ds = new AdminDAO();
            java.util.Date startTime = new java.util.Date();
            if (query.toLowerCase().startsWith("select")) {
                ResultSet rs = ds.executeSQL(query);
                long elapsedMilliseconds = new java.util.Date().getTime() -
                        startTime.getTime();
                out.println("<font size=\"-1\">" + elapsedMilliseconds +
                        " ms.</font><br><br>");
                out.println(StringUtils.htmlEncode(query) + "<br><br>");
                if (rs.next()) {
                    if (rs.isLast()) {
                        NumberFormat moneyFormat = NumberFormat.getCurrencyInstance();
                        ResultSetMetaData rsmd = rs.getMetaData();
                        int columnCount = rsmd.getColumnCount();
                        StringBuffer ret = new StringBuffer();
                        ret.append("<table border=\"1\" cellpadding=\"0\" cellspacing=\"0\" bordercolor=\"lightgrey\" cols=\"2\">\n");
                        for (int i = 1; i <= columnCount; i++) {
                            ret.append("<tr>\n");
                            ret.append("<td valign=\"top\" align=\"right\" class=\"little\">");
                            ret.append(esc(rsmd.getColumnName(i).toLowerCase()));
                            ret.append(": </td>\n");
                            boolean isMoney = rsmd.getColumnType(i) == Types.DECIMAL;
                            boolean isEmail = rsmd.getColumnName(i).startsWith("EMAIL");
                            String s = rs.getString(i);
                            if (isMoney) s = moneyFormat.format(rs.getDouble(i));
                            else if (isEmail) s = (s == null) ? null : "<a href=\"mailto:" + esc(s) + "\">" + esc(s) + "</a>";
                            else {
                                s = StringUtils.htmlEncode(s);
                                s = StringUtils.replaceAll(s, "\n", "<br>\n");
                            }
                            ret.append("<td valign=\"top\" class=\"little\">");
                            ret.append(s != null ? s : "&nbsp;");
                            ret.append("</td></tr>");
                        }
                        ret.append("</table>");
                        out.println(ret.toString());
                    } else {
                        rs.previous();
                        out.println(SqlJsp.createTable(rs, "No rows returned by this query.<br>", null));
                    }
                    rs.close();
                    rs = null;
                }
            } else {
                int rowsChanged = ds.executeUpdate(query);
                out.println(rowsChanged + " rows changed.<br>");
            }
        } catch (SQLException ex) {
            out.println(esc(ex.getMessage()) + "<br>");
        }
    }
    
    public static String createTable(final ResultSet rs, final String noRowsMessage, final String url) throws SQLException {
        /** convert a resultset into an HTML table */
        boolean bHasQuestion = url != null && (url.indexOf("?") != -1);
        if (rs != null && rs.first()) {
            ResultSetMetaData rsmd = rs.getMetaData();
            int columnCount = rsmd.getColumnCount();
            StringBuffer ret = new StringBuffer();
            ret.append("<table border=\"1\" cellpadding=\"0\" cellspacing=\"0\" bordercolor=\"lightgrey\" class=\"little\">\n");
            ret.append("<tr>\n");
            for (int i = 1; i <= columnCount; i++) {
                ret.append("<td valign=\"top\" align=\"left\"><b>");
                if (url != null) {
                    ret.append("<a href=\"");
                    ret.append(esc(url));
                    ret.append(bHasQuestion ? "&" : "?");
                    ret.append("order=");
                    ret.append(esc(rsmd.getColumnName(i)));
                    ret.append("\">");
                }
                ret.append(esc(rsmd.getColumnName(i)));
                if (url != null) ret.append("</a>");
                ret.append("</b></td>\n");
            }
            ret.append("</tr>\n");
            NumberFormat moneyFormat = NumberFormat.getCurrencyInstance();
            while (true) {
                ret.append("<tr>\n");
                for (int i = 1; i <= columnCount; i++) {
                    boolean isMoney = rsmd.getColumnType(i) == Types.DECIMAL;
                    boolean isEmail = rsmd.getColumnName(i).startsWith("EMAIL");
                    String s = rs.getString(i);
                    if (isMoney) s = moneyFormat.format(rs.getDouble(i));
                    else if (isEmail) s = (s == null) ? null : "<a href=\"mailto:" + esc(s) + "\">" + esc(s) + "</a>";
                    else {
                        s = StringUtils.htmlEncode(s);
                        s = StringUtils.replaceAll(s, "\n", "<br>\n");
                    }
                    ret.append("<td valign=\"top\"" + (isMoney ? " align=\"right\"" : "") + " class=\"little\">");
                    ret.append(s != null ? s : "&nbsp;");
                    ret.append("</td>");
                }
                ret.append("</tr>\n");
                if (!rs.next()) break;
            }
            ret.append("</table>\n");
            return ret.toString();
        } else {
            return noRowsMessage;
        }
    } //...createTable
}
