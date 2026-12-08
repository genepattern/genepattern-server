/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.io.Serializable;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.servlet.http.HttpSession;

/**
 * Sign-ins started in this session and not yet finished, keyed by state, so two tabs can sign in
 * at once. Each holds the nonce, PKCE verifier and return address. A state works once; entries
 * expire after 10 minutes, and at most 5 are kept (the oldest is dropped).
 */
public class OktaPendingLogins implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String SESSION_KEY = "okta.pending";
    static final long MAX_AGE_MILLIS = 10L * 60 * 1000;
    static final int MAX_ENTRIES = 5;

    public static class Pending implements Serializable {
        private static final long serialVersionUID = 1L;
        public final String state;
        public final String nonce;
        public final String verifier;
        public final String returnAddress;
        public final long created;

        public Pending(String state, String nonce, String verifier, String returnAddress, long created) {
            this.state = state;
            this.nonce = nonce;
            this.verifier = verifier;
            this.returnAddress = returnAddress;
            this.created = created;
        }
    }

    private final LinkedHashMap<String, Pending> map = new LinkedHashMap<String, Pending>();

    /** The session's pending sign-ins; created if asked and there are none. */
    public static OktaPendingLogins get(HttpSession session, boolean create) {
        if (session == null) return null;
        synchronized (session) {
            OktaPendingLogins p = (OktaPendingLogins) session.getAttribute(SESSION_KEY);
            if (p == null && create) {
                p = new OktaPendingLogins();
                session.setAttribute(SESSION_KEY, p);
            }
            return p;
        }
    }

    public synchronized void add(Pending p, long now) {
        expire(now);
        while (map.size() >= MAX_ENTRIES) {
            Iterator<String> it = map.keySet().iterator();
            it.next();
            it.remove();
        }
        map.put(p.state, p);
    }

    /** Remove and return the sign-in with this state, or null if unknown, used or expired. */
    public synchronized Pending take(String state, long now) {
        if (state == null) return null;
        Pending p = map.remove(state);
        if (p == null || now - p.created > MAX_AGE_MILLIS || now < p.created) return null;
        return p;
    }

    public synchronized int size() {
        return map.size();
    }

    private void expire(long now) {
        Iterator<Map.Entry<String, Pending>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            if (now - it.next().getValue().created > MAX_AGE_MILLIS) it.remove();
        }
    }
}
