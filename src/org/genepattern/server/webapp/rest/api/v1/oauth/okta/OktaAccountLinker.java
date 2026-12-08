/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.security.SecureRandom;

import org.apache.commons.codec.binary.Base64;
import org.apache.log4j.Logger;
import org.genepattern.server.UserAccountManager;
import org.genepattern.server.auth.AuthenticationException;
import org.genepattern.server.config.GpConfig;
import org.genepattern.server.database.HibernateSessionManager;
import org.genepattern.server.user.User;
import org.genepattern.server.user.UserDAO;

/**
 * The GenePattern user name for an Okta user, the group check, and creating or linking the account.
 *
 * <ul>
 *   <li>First sign-in with a new user name creates the account (email from the token, and a random
 *       256-bit password that is never shown).</li>
 *   <li>An existing account with that user name (case ignored) and no Okta link is linked: its
 *       okta.sub user property is set.</li>
 *   <li>An account already linked to a different sub is refused, never merged.</li>
 * </ul>
 * Linking runs under one lock and is committed before the caller marks the user as signed in,
 * so two sign-ins can't both claim the same unlinked account, and a failed commit leaves no
 * signed-in session behind.
 * Okta groups never grant GenePattern admin rights.
 */
public class OktaAccountLinker {
    private static final Logger log = Logger.getLogger(OktaAccountLinker.class);

    public static final String PROP_SUB = "okta.sub";
    public static final String PROP_EMAIL = "okta.email";

    static final String LINKED_TO_OTHER = "This GenePattern account is linked to a different Okta user. Contact the GenePattern admin.";
    static final String BAD_USERNAME = "Sign-in refused: your Okta user name can't be used as a GenePattern user name. Contact the GenePattern admin.";
    static final String NOT_IN_GROUP = "Sign-in refused: your Okta account is not in the group allowed to use this GenePattern server. Contact the GenePattern admin.";

    private static final SecureRandom RANDOM = new SecureRandom();
    /** GenePattern runs in one JVM: one lock makes check-then-link atomic. */
    private static final Object LINK_LOCK = new Object();

    /** The user accounts: the GenePattern database, or a map in tests. */
    public interface AccountStore {
        /** The user ID of the account with this user name, case ignored, or null. */
        String findUserId(String username);

        String getProperty(String userId, String key);

        void setProperty(String userId, String key, String value);

        void createUser(String userId, String password, String email) throws AuthenticationException;

        /** Throws if this isn't a valid GenePattern user name. */
        void validateUsername(String username) throws AuthenticationException;

        /** Commit the changes so far (and carry on in a new transaction). */
        void commit();
    }

    private final AccountStore store;

    public OktaAccountLinker(AccountStore store) {
        this.store = store;
    }

    /**
     * The GenePattern user name from okta.username.claim. With okta.username.domain set, the claim
     * must end with exactly @domain (domain case ignored), which is removed; any other domain, or
     * no domain, is refused.
     */
    public String mapUsername(OktaIdTokenValidator.Claims claims, OktaSettings s) throws OktaException {
        String value = claims.getString(s.usernameClaim);
        String sub = claims.getSub();
        if (value == null || value.length() == 0) {
            throw new OktaException(403, BAD_USERNAME, "sub " + sub + ": no '" + s.usernameClaim + "' claim in the ID token");
        }
        String name = value;
        if (s.usernameDomain.length() > 0) {
            int at = value.lastIndexOf('@');
            if (at <= 0 || !value.substring(at + 1).equalsIgnoreCase(s.usernameDomain)) {
                throw new OktaException(403, BAD_USERNAME, "sub " + sub + ": '" + value + "' is not in okta.username.domain " + s.usernameDomain);
            }
            name = value.substring(0, at);
            if (name.indexOf('@') >= 0) {
                throw new OktaException(403, BAD_USERNAME, "sub " + sub + ": '" + value + "' has more than one @");
            }
        }
        try {
            store.validateUsername(name);
        }
        catch (AuthenticationException e) {
            throw new OktaException(403, BAD_USERNAME, "sub " + sub + ": '" + name + "' is not a valid GenePattern user name: " + e.getMessage());
        }
        return name;
    }

    /** With okta.required.group set, the groups claim must contain it. */
    public void checkGroup(OktaIdTokenValidator.Claims claims, OktaSettings s, String username) throws OktaException {
        if (s.requiredGroup.length() == 0) return;
        if (!claims.getStringList(s.groupsClaim).contains(s.requiredGroup)) {
            throw new OktaException(403, NOT_IN_GROUP, "user " + username + " (sub " + claims.getSub() + ") is not in okta.required.group " + s.requiredGroup);
        }
    }

    /** Create or link the account, and commit; returns its GenePattern user ID. */
    public String link(String username, String sub, String email) throws OktaException {
        synchronized (LINK_LOCK) {
            String userId = linkLocked(username, sub, email);
            store.commit();
            return userId;
        }
    }

    private String linkLocked(String username, String sub, String email) throws OktaException {
        String userId = store.findUserId(username);
        if (userId == null) {
            try {
                store.createUser(username, newPassword(), email);
            }
            catch (AuthenticationException e) {
                throw new OktaException(500, BAD_USERNAME, "could not create account " + username + " for sub " + sub + ": " + e.getMessage());
            }
            store.setProperty(username, PROP_SUB, sub);
            if (email != null) store.setProperty(username, PROP_EMAIL, email);
            log.info("Okta: created GenePattern account " + username + " for sub " + sub);
            return username;
        }
        String linkedSub = store.getProperty(userId, PROP_SUB);
        if (linkedSub == null || linkedSub.length() == 0) {
            store.setProperty(userId, PROP_SUB, sub);
            if (email != null) store.setProperty(userId, PROP_EMAIL, email);
            log.info("Okta: linked existing GenePattern account " + userId + " to sub " + sub);
            return userId;
        }
        if (!linkedSub.equals(sub)) {
            throw new OktaException(403, LINKED_TO_OTHER, "account " + userId + " is linked to sub " + linkedSub + ", refused sub " + sub);
        }
        if (email != null && !email.equals(store.getProperty(userId, PROP_EMAIL))) {
            store.setProperty(userId, PROP_EMAIL, email);
        }
        return userId;
    }

    static String newPassword() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.encodeBase64URLSafeString(bytes);
    }

    /** The GenePattern database, in the request's Hibernate transaction. */
    public static class DatabaseStore implements AccountStore {
        private final GpConfig gpConfig;
        private final HibernateSessionManager mgr;

        public DatabaseStore(GpConfig gpConfig, HibernateSessionManager mgr) {
            this.gpConfig = gpConfig;
            this.mgr = mgr;
        }

        private UserDAO dao() {
            if (!mgr.isInTransaction()) mgr.beginTransaction();
            return new UserDAO(mgr);
        }

        public String findUserId(String username) {
            // equality with case ignored, not a LIKE pattern (see UserDAO.findByIdIgnoreCase)
            User u = dao().findByIdIgnoreCase(username);
            return u == null ? null : u.getUserId();
        }

        public String getProperty(String userId, String key) {
            // read without adding an empty property (UserDAO.getProperty adds one)
            return UserDAO.getPropertyValue(dao().getUserProps(userId), key, null);
        }

        public void setProperty(String userId, String key, String value) {
            dao().setProperty(userId, key, value);
        }

        public void createUser(String userId, String password, String email) throws AuthenticationException {
            dao();
            UserAccountManager.createUser(gpConfig, mgr, userId, password, email);
        }

        public void validateUsername(String username) throws AuthenticationException {
            UserAccountManager.validateUsername(gpConfig, username);
        }

        public void commit() {
            if (mgr.isInTransaction()) mgr.commitTransaction();
            mgr.beginTransaction();
        }
    }
}
