/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

/** The current time, so tests can set it. */
public interface OktaClock {
    long millis();

    OktaClock SYSTEM = new OktaClock() {
        public long millis() {
            return System.currentTimeMillis();
        }
    };
}
