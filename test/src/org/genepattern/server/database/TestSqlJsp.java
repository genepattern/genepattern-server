/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

import org.junit.Before;
import org.junit.Test;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

/**
 * sql.jsp runs a query only for a POST carrying the session's form token, and escapes what it prints.
 */
public class TestSqlJsp {
    private HttpSession session;
    private Map<String, Object> attrs;

    @Before
    public void setUp() {
        attrs = new HashMap<String, Object>();
        session = mock(HttpSession.class);
        when(session.getAttribute(SqlJsp.TOKEN_ATTR)).thenAnswer(new Answer<Object>() {
            public Object answer(InvocationOnMock invocation) {
                return attrs.get(SqlJsp.TOKEN_ATTR);
            }
        });
        org.mockito.Mockito.doAnswer(new Answer<Object>() {
            public Object answer(InvocationOnMock invocation) {
                attrs.put((String) invocation.getArguments()[0], invocation.getArguments()[1]);
                return null;
            }
        }).when(session).setAttribute(org.mockito.Matchers.anyString(), org.mockito.Matchers.any());
    }

    private HttpServletRequest request(final String method, final String token, final boolean withSession) {
        final HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getMethod()).thenReturn(method);
        when(req.getParameter(SqlJsp.TOKEN_PARAM)).thenReturn(token);
        when(req.getSession(false)).thenReturn(withSession ? session : null);
        return req;
    }

    @Test
    public void tokenIsStablePerSessionAndRandom() {
        final String t1 = SqlJsp.getToken(session);
        assertEquals(64, t1.length());
        assertEquals(t1, SqlJsp.getToken(session));
        attrs.clear();
        assertFalse(t1.equals(SqlJsp.getToken(session)));
    }

    @Test
    public void postWithTokenRuns() {
        final String token = SqlJsp.getToken(session);
        assertTrue(SqlJsp.isAllowedToRun(request("POST", token, true)));
    }

    @Test
    public void getNeverRuns() {
        final String token = SqlJsp.getToken(session);
        assertFalse(SqlJsp.isAllowedToRun(request("GET", token, true)));
    }

    @Test
    public void missingOrWrongTokenDoesNotRun() {
        final String token = SqlJsp.getToken(session);
        assertFalse(SqlJsp.isAllowedToRun(request("POST", null, true)));
        assertFalse(SqlJsp.isAllowedToRun(request("POST", "", true)));
        assertFalse(SqlJsp.isAllowedToRun(request("POST", token.substring(1) + "0", true)));
    }

    @Test
    public void noSessionTokenYetDoesNotRun() {
        assertFalse(SqlJsp.isAllowedToRun(request("POST", "anything", true)));
        assertFalse(SqlJsp.isAllowedToRun(request("POST", "anything", false)));
    }

    @Test
    public void escaping() {
        assertEquals("&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt;", SqlJsp.esc("<script>alert(\"x\")</script>"));
        assertEquals("a&amp;b", SqlJsp.esc("a&b"));
        assertNull(SqlJsp.esc(null));
    }
}
