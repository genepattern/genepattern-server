<%--
  ~ Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.  --%>


<%@ page session="false" language="Java" %>
<%@ page import="org.genepattern.server.webapp.jsf.AuthorizationHelper" %>
<% if (!AuthorizationHelper.checkAdminServer(request, response)) { return; } %>
<html>
<head>

    <meta http-equiv="refresh" content="0;url=installNav.jsp" />


</head>

</html>
