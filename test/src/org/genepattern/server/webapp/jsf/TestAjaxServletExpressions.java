package org.genepattern.server.webapp.jsf;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TestAjaxServletExpressions {
    @Test
    public void allowList() {
        assertTrue(AjaxServlet.isAllowedExpression("jobsBean.taskCode"));
        assertTrue(AjaxServlet.isAllowedExpression(" moduleChooserState.updatePanelState "));
        assertFalse(AjaxServlet.isAllowedExpression(null));
        assertFalse(AjaxServlet.isAllowedExpression("adminBean.deleteUser"));
        assertFalse(AjaxServlet.isAllowedExpression("facesContext.externalContext.request.session.invalidate"));
    }
}
