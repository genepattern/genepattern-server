/*******************************************************************************
 * Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/

package org.genepattern.server.webapp.jsf;

import java.util.ArrayList;
import java.util.List;

import org.apache.log4j.Logger;
import org.genepattern.server.auth.PasswordResetTokens;
import org.genepattern.server.config.GpConfig;
import org.genepattern.server.config.GpContext;
import org.genepattern.server.config.ServerConfigurationFactory;
import org.genepattern.server.database.HibernateUtil;
import org.genepattern.server.user.User;
import org.genepattern.server.user.UserDAO;
import org.genepattern.server.util.MailSender;

import javax.mail.internet.AddressException;
import javax.mail.internet.InternetAddress;
import javax.servlet.http.HttpServletRequest;

public class ForgotPasswordBean {
    private static Logger log = Logger.getLogger(ForgotPasswordBean.class);

    private String username;

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    private void setMessageIfJSF(String type, String message) {
        boolean isFacesRequest = UIBeanHelper.getFacesContext() != null;

        if (isFacesRequest && "error".equals(type)) {
            UIBeanHelper.setErrorMessage(message);
        }
        else if (isFacesRequest && "info".equals(type)) {
            UIBeanHelper.setInfoMessage(message);
        }
        else if (isFacesRequest) {
            UIBeanHelper.setErrorMessage(message);
        }
    }

    private void setErrorIfJSF(String message) {
        setMessageIfJSF("error", message);
    }

    private void setInfoIfJSF(String message) {
        setMessageIfJSF("info", message);
    }

  
    protected  boolean isValidEmailAddress(String email) {
        boolean result = true;
        try {
            InternetAddress emailAddr = new InternetAddress(email);
            emailAddr.validate();
        } catch (AddressException ex) {
            result = false;
        }
        return result;
    }

    /** What the page and REST API say whether or not the account exists, so neither reveals which accounts do. */
    public static final String GENERIC_MESSAGE =
            "If that account exists and has an email address, a link to set a new password has been sent to it. The link works once, for one hour.";

    /**
     * Email the user a single-use link for setting a new password. The password itself is not
     * changed here: it used to be reset to a random 8-digit number at once, so anyone could lock any
     * user out by typing their name.
     */
    private String resetPasswordDefault() {
        UserDAO userDao = new UserDAO(HibernateUtil.instance());
        User user = userDao.findById(username);
        
        if ((user == null) && (isValidEmailAddress(username))) {
            List<User> usersForEmail = userDao.getUsersByEmail(username);
            if (usersForEmail.size() == 1) {
                user = usersForEmail.get(0);
            } else if  (usersForEmail.size() > 1) {
               ArrayList<String> usernames = new ArrayList<String>(usersForEmail.size()); 
               for (User aUser: usersForEmail) {
                   usernames.add(aUser.getUserId());
               }
               try {
                   sendCantResetPasswordSelectOneUsername(username, usernames);
               }
               catch (Exception e) {
                   log.error("Couldn't send the list of usernames to '" + username + "'", e);
               }
               setInfoIfJSF(GENERIC_MESSAGE);
               return "success";
            }
        }
        
        if (user == null) {
            log.info("Password reset asked for an unknown user or email");
            setInfoIfJSF(GENERIC_MESSAGE);
            return "success";
        }
        final String email = user.getEmail();
        if (email == null || email.length() == 0) {
            log.info("Password reset asked for user '" + user.getUserId() + "', who has no email address");
            setInfoIfJSF(GENERIC_MESSAGE);
            return "success";
        }

        final String token = PasswordResetTokens.instance().create(user.getUserId(), System.currentTimeMillis());
        if (token == null) {
            log.info("Password reset for user '" + user.getUserId() + "' not sent: one was sent less than two minutes ago");
            setInfoIfJSF(GENERIC_MESSAGE);
            return "success";
        }
        try {
            sendResetPasswordLink(email, user.getUserId(), resetLink(token));
            log.info("Password reset link sent for user '" + user.getUserId() + "'");
            setInfoIfJSF(GENERIC_MESSAGE);
            return "success";
        }
        catch (Exception e) {
            log.error("Unable to send the password reset link for user '" + user.getUserId() + "'", e);
            setErrorIfJSF("Unable to send email. Contact the GenePattern server administrator for help.");
            return "failure";
        }
    }

    /** The full URL of the page that takes the token. */
    protected static String resetLink(final String token) {
        String gpUrl = String.valueOf(ServerConfigurationFactory.instance().getGpUrl());
        while (gpUrl.endsWith("/")) {
            gpUrl = gpUrl.substring(0, gpUrl.length() - 1);
        }
        return gpUrl + "/pages/resetPassword.jsf?token=" + token;
    }

    public String resetPassword() {
        GpContext context = UIBeanHelper.getUserContext();
        
            return resetPasswordDefault();
       
    }

    protected void sendResetPasswordLink(final String to, final String userId, final String link) throws Exception {
        final MailSender m = new MailSender.Builder()
            .to(to)
            .subject("Set a new GenePattern password")
            .message("Someone, probably you, asked to set a new password for the GenePattern account '" + userId + "'.\n\n"
                    + "To choose a new password, open this link within one hour. It works only once:\n\n"
                    + link + "\n\n"
                    + "If you didn't ask for this, ignore this email: your password has not been changed.")
        .build();
        m.sendMessage();
    }
    
    
    protected void sendCantResetPasswordSelectOneUsername(final String to, List<String> allUsernames) throws Exception {
        StringBuffer allUsernamesFormatted = new StringBuffer();
        
        for (String username : allUsernames) {
            allUsernamesFormatted.append("\t");
            allUsernamesFormatted.append(username);
            allUsernamesFormatted.append(",\n");
        }
        // remove that last ',' which is not needed, but leave the newline
        allUsernamesFormatted.deleteCharAt(allUsernamesFormatted.length()-3);  
        
        // forgot password link like https://cloud.genepattern.org/gp/pages/forgotPassword.jsf
        GpConfig gpConfig =  ServerConfigurationFactory.instance();
        String forgotPassUrl = gpConfig.getGpUrl() + "/pages/forgotPassword.jsf";
        
        final MailSender m = new MailSender.Builder()
            .to(to)
            .subject("To reset your GenePattern Password")
            .message("Your GenePattern password has not been been reset because there are multiple accounts using the same email address. The usernames associated with this email address are: \n\n"
                            + allUsernamesFormatted.toString()
                            + "\nPlease select one and re-enter it in the GenePattern forgot password page ("
                            + forgotPassUrl +") to update your password.")
        .build();
        m.sendMessage();
    }
    
}
