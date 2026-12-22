/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/

package org.genepattern.server.webapp.jsf;

import org.apache.log4j.Logger;
import org.genepattern.server.EncryptionUtil;
import org.genepattern.server.auth.LoginThrottle;
import org.genepattern.server.auth.PasswordResetTokens;
import org.genepattern.server.database.HibernateUtil;
import org.genepattern.server.user.User;
import org.genepattern.server.user.UserDAO;

/**
 * Backs pages/resetPassword.xhtml: sets a new password for the user named by a single-use token
 * from the "forgot password" email (see {@link ForgotPasswordBean}).
 */
public class ResetPasswordBean {
    private static final Logger log = Logger.getLogger(ResetPasswordBean.class);
    static final int MIN_LENGTH = 8;

    private String token;
    private String newPassword;
    private String confirmNewPassword;

    public ResetPasswordBean() {
        try {
            final String t = UIBeanHelper.getRequest().getParameter("token");
            if (t != null) {
                token = t;
            }
            // keep the token out of the Referer header sent to other sites. Not "no-referrer": with it,
            // browsers send "Origin: null" on the form post, and OriginCheckFilter refuses that.
            UIBeanHelper.getResponse().setHeader("Referrer-Policy", "same-origin");
        }
        catch (Throwable t) {
            // not in a JSF request
        }
    }

    /** Is the token in the link still good? The page shows the form only if it is. */
    public boolean isTokenValid() {
        return PasswordResetTokens.instance().peek(token, System.currentTimeMillis()) != null;
    }

    public String getUsername() {
        final String userId = PasswordResetTokens.instance().peek(token, System.currentTimeMillis());
        return userId == null ? "" : userId;
    }

    /** Why the passwords can't be used, or null if they can. */
    static String problemWith(final String password, final String confirm) {
        if (password == null || password.length() < MIN_LENGTH) {
            return "The new password must be at least " + MIN_LENGTH + " characters long.";
        }
        if (!password.equals(confirm)) {
            return "The two passwords don't match.";
        }
        return null;
    }

    public String resetPassword() {
        final String problem = problemWith(newPassword, confirmNewPassword);
        if (problem != null) {
            UIBeanHelper.setErrorMessage(problem);
            return null; // stay on the page; the token is not used up
        }
        final String userId = PasswordResetTokens.instance().consume(token, System.currentTimeMillis());
        if (userId == null) {
            UIBeanHelper.setErrorMessage("This link has expired or has already been used. Ask for a new one from the sign-in page.");
            return null;
        }
        final User user = new UserDAO(HibernateUtil.instance()).findById(userId);
        if (user == null) {
            UIBeanHelper.setErrorMessage("This account no longer exists.");
            return null;
        }
        try {
            user.setPassword(EncryptionUtil.hashPassword(newPassword));
        }
        catch (Exception e) {
            log.error("Couldn't set the new password for user '" + userId + "'", e);
            UIBeanHelper.setErrorMessage("An error occurred while saving your password.");
            return null;
        }
        LoginThrottle.instance().recordSuccess(userId);
        log.info("Password set from a reset link for user '" + userId + "'");
        UIBeanHelper.setInfoMessage("Your new password has been saved. Sign in with it now.");
        return "success";
    }

    public String getToken() {
        return token;
    }

    public void setToken(final String token) {
        this.token = token;
    }

    public String getNewPassword() {
        return newPassword;
    }

    public void setNewPassword(final String newPassword) {
        this.newPassword = newPassword;
    }

    public String getConfirmNewPassword() {
        return confirmNewPassword;
    }

    public void setConfirmNewPassword(final String confirmNewPassword) {
        this.confirmNewPassword = confirmNewPassword;
    }
}
