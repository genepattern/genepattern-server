/*******************************************************************************
 * Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/

/**
 *
 */
package org.genepattern.server.webapp.jsf;

import static org.genepattern.server.webapp.jsf.UIBeanHelper.getRequest;

import java.util.ArrayList;
import java.util.List;

import javax.faces.event.ActionEvent;

import org.apache.log4j.Logger;
import org.genepattern.server.config.GpConfig;
import org.genepattern.server.config.GpContext;
import org.genepattern.server.config.ServerConfigurationFactory;
import org.genepattern.server.user.UserDAO;
import org.genepattern.server.webapp.rest.api.v1.oauth.okta.OktaAccountLinker;
import org.genepattern.server.webapp.rest.api.v1.oauth.okta.OktaSettings;

public class MySettingsBean {
    private static final Logger log = Logger.getLogger(MySettingsBean.class);
    private String[] modes;
    private String currentMode;

    public MySettingsBean() {
        final GpConfig gpConfig=ServerConfigurationFactory.instance();
        final boolean passwordRequired = 
            gpConfig.isPasswordRequired(GpContext.getServerContext());
        
        boolean isGlobusEnabled = false;
        
        String authClass = gpConfig.getGPProperty(GpContext.getServerContext(), "authentication.class");
        if (authClass == null) {
            isGlobusEnabled = false;
        } else {
            // use just the class name to protect against package rearrangement in the future
            isGlobusEnabled = (authClass.endsWith("GlobusAuthentication"));
        }
        if (isGlobusEnabled) {
            modes = passwordRequired ? new String[] { "Change Email", "Change Password", "History", "Visualizer Memory", "Globus Identity" }
            : new String[] { "Change Email", "History", "Visualizer Memory" };
        } else {
            modes = passwordRequired ? new String[] { "Change Email", "Change Password", "History", "Visualizer Memory" }
            : new String[] { "Change Email", "History", "Visualizer Memory" };
        }
        
        // Okta owns the passwords of accounts linked to Okta
        if (OktaSettings.isPluginSelected(authClass) && isLinkedToOkta(UIBeanHelper.getUserId())) {
            List<String> list = new ArrayList<String>();
            for (String mode : modes) {
                if (!"Change Password".equals(mode)) list.add(mode);
            }
            modes = list.toArray(new String[list.size()]);
        }

        currentMode = modes[0]; // Default
    }

    private static boolean isLinkedToOkta(String userId) {
        if (userId == null) return false;
        try {
            UserDAO dao = new UserDAO();
            String sub = UserDAO.getPropertyValue(dao.getUserProps(userId), OktaAccountLinker.PROP_SUB, null);
            return sub != null && sub.length() > 0;
        }
        catch (Throwable t) {
            log.error("could not read " + OktaAccountLinker.PROP_SUB + " for " + userId, t);
            return false;
        }
    }

    public String getCurrentMode() {
        return currentMode;
    }

    public void setCurrentMode(String currentMode) {
        this.currentMode = currentMode;
    }

    public void modeChanged(ActionEvent evt) {
        setCurrentMode(getRequest().getParameter("mode"));
    }

    public String[] getModes() {
        return modes;
    }

}
