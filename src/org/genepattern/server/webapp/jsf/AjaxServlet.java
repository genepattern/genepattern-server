/*******************************************************************************
 * Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/

package org.genepattern.server.webapp.jsf;

import java.io.IOException;
import java.util.Map;

import javax.faces.FactoryFinder;
import javax.faces.context.FacesContext;
import javax.faces.context.FacesContextFactory;
import javax.faces.lifecycle.Lifecycle;
import javax.faces.lifecycle.LifecycleFactory;
import javax.servlet.Servlet;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.apache.log4j.Logger;
import org.genepattern.server.util.EmailNotificationManager;

/**
 * AJAX servlet that is configured to get properties from beans.
 * 
 */
public class AjaxServlet extends HttpServlet implements Servlet {
    private static final Logger log = Logger.getLogger(AjaxServlet.class);

    /**
     * The JSF expressions GenePattern's own pages send (index.xhtml, moduleChooser.js,
     * installTasks.xhtml, installSuites.xhtml). Any other expression is refused: evaluating an
     * expression from the request let any user call any bean method.
     */
    static final java.util.Set<String> ALLOWED_EXPRESSIONS = java.util.Collections.unmodifiableSet(new java.util.HashSet<String>(java.util.Arrays.asList(
            "moduleChooserState.updateChooserMode",
            "moduleChooserState.updatePanelState",
            "runTaskBean.updateShowParameterDescriptions",
            "jobsBean.taskCode",
            "suiteInstallBean.installedSuiteString",
            "taskInstallBean.installedTaskString")));

    static boolean isAllowedExpression(final String elExpression) {
        return elExpression != null && ALLOWED_EXPRESSIONS.contains(elExpression.trim());
    }

    public AjaxServlet() {
	super();
    }

    @Override
    public void init() throws ServletException {
	super.init();
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
	try {
	    String elExpression = request.getParameter("el");
	    executeMethod(elExpression, request, response);
	} catch (Throwable t) {
	    log.error(getClass(), t);
	}
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) {
	try {
	    Map parameterMap = request.getParameterMap();
	    String[] elExpression = (String[]) parameterMap.get("el");
	    if (elExpression != null) {
		executeMethod(elExpression[0], request, response);
	    } else {
		executeCommand(parameterMap, request, response);
	    }
	} catch (Throwable t) {
	    log.error(getClass(), t);
	}
    }

    protected void executeMethod(String elExpression, HttpServletRequest request, HttpServletResponse response)
	    throws IOException {

	if (!isAllowedExpression(elExpression)) {
	    log.warn("AjaxServlet: refused expression from " + request.getRemoteAddr());
	    response.sendError(HttpServletResponse.SC_FORBIDDEN);
	    return;
	}
	elExpression = elExpression.trim();
	LifecycleFactory lcFactory = (LifecycleFactory) FactoryFinder.getFactory(FactoryFinder.LIFECYCLE_FACTORY);
	Lifecycle lifecycle = lcFactory.getLifecycle(LifecycleFactory.DEFAULT_LIFECYCLE);

	FacesContextFactory factory = (FacesContextFactory) FactoryFinder
		.getFactory(FactoryFinder.FACES_CONTEXT_FACTORY);
	FacesContext fc = factory.getFacesContext(getServletContext(), request, response, lifecycle);
	elExpression = "#{" + elExpression + "}";
	Object value = fc.getApplication().createValueBinding(elExpression).getValue(fc);

	// plain text: the pages read the response as text, and some values contain user input
	response.setContentType("text/plain; charset=UTF-8");
	response.setHeader("X-Content-Type-Options", "nosniff");
	response.setHeader("Cache-Control", "no-cache");
	if (value != null) {
	    response.getWriter().write(value.toString());
	}
	response.getWriter().flush();
	response.getWriter().close();

    }

    /**
     * execute some command that is not JSF EL
     */

    protected void executeCommand(Map parameterMap, HttpServletRequest request, HttpServletResponse response)
	    throws Exception {

	String cmd = ((String[]) parameterMap.get("cmd"))[0];
	String value = ""; // nothing to return

	if ("notifyEmailJobCompletion".equalsIgnoreCase(cmd) || "cancelEmailJobCompletion".equalsIgnoreCase(cmd)) {
	    // the signed-in user, for a job they can read (not a user id or job taken from the request)
	    final String userID = (String) request.getSession().getAttribute(org.genepattern.util.GPConstants.USERID);
	    final String[] jobIDs = (String[]) parameterMap.get("jobID");
	    final String[] emails = (String[]) parameterMap.get("userEmail");
	    final String jobID = jobIDs == null ? null : jobIDs[0];
	    final String userEmail = emails == null ? null : emails[0];
	    if (userID == null || jobID == null || !jobID.matches("[0-9]+") || !canReadJob(userID, Integer.parseInt(jobID))) {
		response.sendError(HttpServletResponse.SC_FORBIDDEN);
		return;
	    }
	    if ("notifyEmailJobCompletion".equalsIgnoreCase(cmd)) {
		EmailNotificationManager.getInstance().addWaitingUser(userEmail, userID, jobID);
	    }
	    else {
		EmailNotificationManager.getInstance().removeWaitingUser(userEmail, userID, jobID);
	    }
	}

	response.setContentType("text/plain; charset=UTF-8");
	response.setHeader("Cache-Control", "no-cache");
	if (value != null) {
	    response.getWriter().write(value);
	}
	response.getWriter().flush();
	response.getWriter().close();
    }


    private static boolean canReadJob(final String userId, final int jobNumber) {
	try {
	    final boolean isAdmin = AuthorizationHelper.adminJobs(userId);
	    return new org.genepattern.server.PermissionsHelper(isAdmin, userId, jobNumber).canReadJob();
	}
	catch (Throwable t) {
	    log.error("Error checking job permission", t);
	    return false;
	}
	finally {
	    org.genepattern.server.database.HibernateUtil.closeCurrentSession();
	}
    }
}
