/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import javax.servlet.http.HttpServletRequest;

import org.junit.Test;

/**
 * AuthorizationFilter must look up the page Tomcat actually runs (servlet path + path info, already
 * decoded), not the raw request URI. With the raw URI, "/gp/sq%6C.jsp" or "/gp/sql.jsp;x=1" skipped
 * the check in actionPermissionMap.xml while Tomcat still ran sql.jsp.
 */
public class TestAuthorizationFilterName {

    private static HttpServletRequest request(final String rawUri, final String servletPath, final String pathInfo) {
        final HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getRequestURI()).thenReturn(rawUri);
        when(req.getServletPath()).thenReturn(servletPath);
        when(req.getPathInfo()).thenReturn(pathInfo);
        return req;
    }

    @Test
    public void plainJsp() {
        assertEquals("createReport.jsp",
                AuthorizationFilter.getRequestedName(request("/gp/createReport.jsp", "/createReport.jsp", null)));
    }

    @Test
    public void percentEncodedName() {
        // Tomcat decodes the servlet path; the raw URI keeps %6C
        assertEquals("createReport.jsp",
                AuthorizationFilter.getRequestedName(request("/gp/createRepor%74.jsp", "/createReport.jsp", null)));
    }

    @Test
    public void pathParameter() {
        assertEquals("installLog.jsp",
                AuthorizationFilter.getRequestedName(request("/gp/installLog.jsp;jsessionid=ABC", "/installLog.jsp", null)));
    }

    @Test
    public void soapService() {
        // /services/* mapping: the service name is in the path info, as before
        assertEquals("Admin",
                AuthorizationFilter.getRequestedName(request("/gp/services/Admin", "/services", "/Admin")));
    }

    @Test
    public void jsfPage() {
        assertEquals("index.jsf",
                AuthorizationFilter.getRequestedName(request("/gp/pages/index.jsf", "/pages/index.jsf", null)));
    }

    @Test
    public void nullServletPath() {
        assertEquals("", AuthorizationFilter.getRequestedName(request("/gp/", null, null)));
    }
}
