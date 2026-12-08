<%--
  ~ Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
  --%>
<%-- Shown after sign-out with Okta. Needs no login (no.login.required in web.xml): signing out to a
     page that needs login would send the user straight back through Okta, which would sign them in
     again without asking while their Okta session lasts. --%>
<%@ page contentType="text/html; charset=UTF-8" session="false"
         import="org.genepattern.server.UserAccountManager,
                 org.genepattern.server.webapp.rest.api.v1.oauth.okta.OktaAuthentication" %>
<%
    response.setHeader("Cache-Control", "no-store");
    String contextPath = request.getContextPath();
    boolean okta = UserAccountManager.instance().getAuthentication() instanceof OktaAuthentication;
    String signInUrl = contextPath + (okta ? "/oauthokta" : "/pages/login.jsf");
%>
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <title>Signed out of GenePattern</title>
</head>
<body style="font-family: sans-serif; margin: 2em;">
    <img src="<%= contextPath %>/images/GP-logo.gif" alt="GenePattern" />
    <h2>You have signed out of GenePattern</h2>
    <p><a href="<%= signInUrl %>">Sign in again</a></p>
</body>
</html>
