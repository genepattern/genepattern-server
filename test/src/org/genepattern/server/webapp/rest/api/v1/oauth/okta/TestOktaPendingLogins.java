/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** State: single use, 10 minutes, at most 5 at once. */
public class TestOktaPendingLogins {
    private static OktaPendingLogins.Pending p(String state, long time) {
        return new OktaPendingLogins.Pending(state, "nonce-" + state, "verifier-" + state, "/gp/", time);
    }

    @Test
    public void stateWorksOnce() {
        OktaPendingLogins pl = new OktaPendingLogins();
        pl.add(p("s1", 0), 0);
        OktaPendingLogins.Pending got = pl.take("s1", 1000);
        assertNotNull(got);
        assertEquals("nonce-s1", got.nonce);
        assertNull("reused", pl.take("s1", 1000));
    }

    @Test
    public void missingOrUnknownState() {
        OktaPendingLogins pl = new OktaPendingLogins();
        pl.add(p("s1", 0), 0);
        assertNull(pl.take(null, 0));
        assertNull(pl.take("other", 0));
        assertNotNull(pl.take("s1", 0));
    }

    @Test
    public void expiresAfterTenMinutes() {
        OktaPendingLogins pl = new OktaPendingLogins();
        pl.add(p("s1", 0), 0);
        pl.add(p("s2", 0), 0);
        assertNotNull(pl.take("s1", OktaPendingLogins.MAX_AGE_MILLIS));
        assertNull(pl.take("s2", OktaPendingLogins.MAX_AGE_MILLIS + 1));
    }

    @Test
    public void twoTabsAtOnce() {
        OktaPendingLogins pl = new OktaPendingLogins();
        pl.add(p("tab1", 0), 0);
        pl.add(p("tab2", 0), 0);
        assertEquals("verifier-tab2", pl.take("tab2", 10).verifier);
        assertEquals("verifier-tab1", pl.take("tab1", 10).verifier);
    }

    @Test
    public void atMostFiveKept() {
        OktaPendingLogins pl = new OktaPendingLogins();
        for (int i = 1; i <= 7; i++) pl.add(p("s" + i, i), i);
        assertEquals(5, pl.size());
        assertNull("oldest dropped", pl.take("s1", 10));
        assertNull(pl.take("s2", 10));
        assertNotNull(pl.take("s3", 10));
        assertNotNull(pl.take("s7", 10));
    }
}
