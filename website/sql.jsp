<%--
  ~ Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.  --%>


<%@ page language="java" info="SQL test" %>
<%@ page import="org.genepattern.server.database.SqlJsp" %>
<%@ page import="org.genepattern.server.webapp.jsf.AuthorizationHelper" %>
<%-- Admins only, checked here as well as by AuthorizationFilter. --%>
<% if (!AuthorizationHelper.checkAdminServer(request, response)) { return; } %>
<%
    response.setHeader("Cache-Control", "no-store"); // HTTP 1.1 cache control
    response.setHeader("Pragma", "no-cache");         // HTTP 1.0 cache control
    response.setDateHeader("Expires", 0);
    response.setHeader("X-Frame-Options", "DENY");    // no framing by other sites
    response.setHeader("X-Content-Type-Options", "nosniff");

    String query = request.getParameter("query");
    if (query == null) query = "";
    String message = request.getParameter("message");

    // A query runs only when posted from this page's form: POST plus the per-session token.
    // A link or another site's form (cross-site request forgery) can at most fill in the text box.
    final String sqlToken = SqlJsp.getToken(session);
    final boolean runRequested = request.getParameter("submit") != null;
    final boolean allowedToRun = runRequested && SqlJsp.isAllowedToRun(request);
%>
<html>
    <head>
        <script type="text/javascript">
            function jobsSql() {
                sql.query.value = 'select * from analysis_job order by job_no desc';
                return false;
            }
        </script>
        <link href="skin/stylesheet.css" rel="stylesheet" type="text/css">
        <link href="skin/favicon.ico" rel="shortcut icon">
        <title>SQL - <%= SqlJsp.esc(query) %>
        </title>
        <style>
            TD.little {
                font-size: 9pt
            }
        </style>
        <jsp:include page="navbarHead.jsp" />
    </head>
    <body onLoad="javascript:sql.query.focus();">
        <jsp:include page="navbar.jsp" />
        <h1>SQL</h1>
        <%
            if (message != null) { %>
        <font size="+1" color="red">
            <%= SqlJsp.esc(message) %>
        </font>
        <% } %>
        <form method="post" name="sql" action="sql.jsp">
            <input type="hidden" name="<%= SqlJsp.TOKEN_PARAM %>" value="<%= sqlToken %>">
            <table>
                <tr>
                    <td valign="top">
                        S<u>Q</u>L:
                    </td>
                    <td valign="top">
                        <textarea rows="<%= Math.max(query.length()/80+3, 8) %>" cols="80" name="query" wrap accesskey="Q"><%= SqlJsp.esc(query) %>
                        </textarea>
                    </td>
                </tr>
                <tr>
                    <td colspan="2" valign="top" align="center">
                        <input type="submit" value="submit" name="submit" accesskey="S" class="little">
                        <input type="reset" value="reset" class="little">
                    </td>
                </tr>
                <tr>
                    <td><input type="button" value="Get Jobs SQL" onClick="javascript:jobsSql();">
                    </td>
                </tr>
            </table>
        </form>
        <%
            try {
                query=SqlJsp.trimQuery(query);
                if (query.length() > 0 && runRequested) {
                    if (allowedToRun) {
                        SqlJsp.logQuery((String) request.getAttribute("userID"), query);
                        SqlJsp.formatQuery(query, out);
                    }
                    else { %>
        <font color="red">The query was not run. Check it, then press <b>submit</b> on this page.
            (Queries run only when submitted from this form.)</font><br>
        <%          }
                } 
            } catch (Throwable t) {
        %>
        <font color="red" size="-1" face="Courier New">
            <%= SqlJsp.esc(String.valueOf(t.getMessage())) %>
        </font>
        <br>
        <%
            }
        %>
        
        <jsp:include page="footer.jsp" />
    </body>
</html>
