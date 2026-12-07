/*******************************************************************************
 * Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp;

import org.apache.log4j.Logger;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages active OAuth token sessions
 *
 * @author Thorin Tabor
 */
public class OAuthManager {
    private static Logger log = Logger.getLogger(OAuthManager.class);

    /**
     * This is a map of all currently valid tokens (plus as yet to be invalidated
     * expired ones), linked to their associated users and expiry dates.
     */
    private Map<String, OAuthSession> tokenSessionMap = null;

    /**
     * This is a map of authorization codes awaiting confirmation, including
     * associated user and expiry times.
     */
    private Map<String, OAuthSession> codeSessionMap = null;

    /**
     * Lazy load the singleton instance of the UserAccountManager class.
     */
    private static class Singleton {
        static OAuthManager oauthManager = new OAuthManager();
    }

    /**
     * private constructor requires call to {@link #instance()}.
     */
    private OAuthManager() {
        tokenSessionMap = new ConcurrentHashMap<String, OAuthSession>();
        codeSessionMap = new ConcurrentHashMap<String, OAuthSession>();
    }

    /**
     * @return the singleton instance of the UserAccountManager.
     */
    public static OAuthManager instance() {
        return Singleton.oauthManager;
    }

    /**
     * Given the current time and the time until a token expires,
     * return the time when the expiry occurs
     *
     * @param timeTillExpiry
     * @return
     */
    public static long calcExpiry(long timeTillExpiry) {
        Date now = new Date();
        // Make sure to convert seconds to milliseconds
        return now.getTime() + (timeTillExpiry * 1000);
    }

    /**
     * Remove expired sessions from the session and code maps.
     * Intended for lazy culling through calls in other methods.
     */
    private void purgeExpiredSessions() {
        long now = (new Date()).getTime();

        Set<String> tokenKeys = tokenSessionMap.keySet();
        for (String token : tokenKeys) {
            OAuthSession session = tokenSessionMap.get(token);
            if (session.getExpires() <= now) {
                tokenSessionMap.remove(token);
            }
        }

        Set<String> codeKeys = codeSessionMap.keySet();
        for (String code : codeKeys) {
            OAuthSession session = codeSessionMap.get(code);
            if (session.getExpires() <= now) {
                codeSessionMap.remove(code);
            }
        }
    }

    /**
     * Returns whether or not a token is currently valid
     *
     * @param token
     * @return
     */
    public boolean isTokenValid(String token) {
        // Lazily purge sessions
        purgeExpiredSessions();

        OAuthSession session = tokenSessionMap.get(token);
        return session != null;
    }

    /**
     * Returns whether or not an auth code is currently valid
     *
     * @param code
     * @return
     */
    public boolean isCodeValid(String code) {
        // Lazily purge sessions
        purgeExpiredSessions();

        OAuthSession session = codeSessionMap.get(code);
        return session != null;
    }

    /**
     * Returns the client_id associated with a valid code
     * Returns null if the code is not valid
     *
     * @param code
     * @return
     */
    public String getClientIDFromCode(String code) {
        // Lazily purge sessions
        purgeExpiredSessions();

        OAuthSession session = codeSessionMap.get(code);

        // Return null if the code is not valid
        if (session == null) return null;

        return session.getClientID();
    }

    /**
     * Returns the username associated with a valid token
     * Returns null if the token is not valid
     *
     * @param token
     * @return
     */
    public String getUsernameFromToken(String token) {
        // Lazily purge sessions
        purgeExpiredSessions();

        OAuthSession session = tokenSessionMap.get(token);

        // Return null if the token is not valid
        if (session == null) return null;

        return session.getUsername();
    }

    /**
     * Removes an auth code session from the code session map
     * Returns true if a code was successfully removed, false otherwise
     *
     * @param code
     * @return
     */
    public boolean invalidateCode(String code) {
        return codeSessionMap.remove(code) == null;
    }

    /**
     * Removes an auth token from the token map
     * Returns true if a code was successfully removed, false otherwise
     *
     * @param token
     * @return
     */
    public boolean invalidateToken(String token) {
        return tokenSessionMap.remove(token) == null;
    }

    /**
     * Create a token session and add it to the session map
     *
     * @param user
     * @param token
     * @param expiry
     */
    public void createTokenSession(String user, String token, String clientID, long expiry) {
        OAuthSession session = new OAuthSession(user, clientID, expiry);
        tokenSessionMap.put(token, session);
    }

    /**
     * Create an authorization code session and add it to the code map
     * @param user          the logged-in user who authorized the code
     * @param code
     * @param clientID
     * @param redirectUri   the redirect_uri of the authorization request; the token request must repeat it
     * @param codeChallenge the PKCE S256 code_challenge, or null
     * @param expiry
     */
    public void createCodeSession(String user, String code, String clientID, String redirectUri, String codeChallenge, long expiry) {
        OAuthSession session = new OAuthSession(user, clientID, expiry);
        session.redirectUri = redirectUri;
        session.codeChallenge = codeChallenge;
        codeSessionMap.put(code, session);
    }

    /**
     * Remove an authorization code and return its session, or null if the code is unknown or
     * expired. Removal is atomic, so a code can be exchanged only once.
     */
    public OAuthSession consumeCode(String code) {
        if (code == null) return null;
        OAuthSession session = codeSessionMap.remove(code);
        if (session == null || session.getExpires() <= new Date().getTime()) return null;
        return session;
    }

    /**
     * Class that represents a currently valid token or code session in OAuth
     */
    public class OAuthSession {
        private String username;
        private String clientID;
        private long expires;
        private String redirectUri;     // authorization codes only
        private String codeChallenge;   // authorization codes only (PKCE, S256)

        public OAuthSession(String username, String clientID, long expires) {
            this.username = username;
            this.clientID = clientID;
            this.expires = expires;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getClientID() {
            return clientID;
        }

        public void setClientID(String clientID) {
            this.clientID = clientID;
        }

        public long getExpires() {
            return expires;
        }

        public String getRedirectUri() {
            return redirectUri;
        }

        public String getCodeChallenge() {
            return codeChallenge;
        }

        public void setExpires(long expires) {
            this.expires = expires;
        }
    }
}
