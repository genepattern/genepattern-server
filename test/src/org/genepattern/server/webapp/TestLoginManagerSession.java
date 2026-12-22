package org.genepattern.server.webapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

import org.junit.Test;

public class TestLoginManagerSession {
    @Test
    public void renewSessionCopiesAttributesAndTimeout() {
        HttpSession old = mock(HttpSession.class);
        when(old.getMaxInactiveInterval()).thenReturn(1234);
        when(old.getAttributeNames()).thenReturn(Collections.enumeration(Arrays.asList("origin", "okta.state")));
        when(old.getAttribute("origin")).thenReturn("/gp/pages/index.jsf");
        when(old.getAttribute("okta.state")).thenReturn("abc");

        HttpSession fresh = mock(HttpSession.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getSession(true)).thenReturn(fresh);

        HttpSession result = LoginManager.renewSession(request, old);
        assertSame(fresh, result);
        verify(old).invalidate();
        verify(fresh).setAttribute("origin", "/gp/pages/index.jsf");
        verify(fresh).setAttribute("okta.state", "abc");
        verify(fresh).setMaxInactiveInterval(1234);
    }

    @Test
    public void renewSessionWhenAlreadyInvalid() {
        HttpSession old = mock(HttpSession.class);
        when(old.getMaxInactiveInterval()).thenThrow(new IllegalStateException("invalid"));
        HttpSession fresh = mock(HttpSession.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getSession(true)).thenReturn(fresh);
        assertEquals(fresh, LoginManager.renewSession(request, old));
    }
}
