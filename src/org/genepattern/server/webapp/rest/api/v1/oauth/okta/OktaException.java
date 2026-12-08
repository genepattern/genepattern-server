/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

/**
 * A refused or failed Okta sign-in. getMessage() is the reason for the log (never a code, token or
 * secret); getUserMessage() is what the error page shows.
 */
public class OktaException extends Exception {
    private static final long serialVersionUID = 1L;

    public static final String NOT_VERIFIED = "Sign-in failed: GenePattern could not verify the sign-in from Okta. Please try again, or contact the GenePattern admin.";
    public static final String UNAVAILABLE = "Sign-in failed: GenePattern could not reach Okta. Please try again later, or contact the GenePattern admin.";
    public static final String EXPIRED = "This sign-in has expired or was already used. Please sign in again.";

    private final int status;
    private final String userMessage;

    public OktaException(int status, String userMessage, String logMessage) {
        super(logMessage);
        this.status = status;
        this.userMessage = userMessage;
    }

    public OktaException(int status, String userMessage, String logMessage, Throwable cause) {
        super(logMessage, cause);
        this.status = status;
        this.userMessage = userMessage;
    }

    /** HTTP status for the error page */
    public int getStatus() {
        return status;
    }

    public String getUserMessage() {
        return userMessage;
    }

    /** The ID token could not be verified. */
    static OktaException invalidToken(String reason) {
        return new OktaException(401, NOT_VERIFIED, "ID token refused: " + reason);
    }
}
