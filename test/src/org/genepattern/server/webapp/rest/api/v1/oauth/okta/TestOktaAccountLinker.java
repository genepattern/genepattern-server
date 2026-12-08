/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import static org.genepattern.junitutil.OktaTestSupport.claims;
import static org.genepattern.junitutil.OktaTestSupport.config;
import static org.genepattern.junitutil.OktaTestSupport.settings;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.genepattern.junitutil.OktaTestSupport.FakeStore;
import org.genepattern.server.user.UserDAO;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** User name mapping, the group check, and creating, linking or refusing accounts. */
public class TestOktaAccountLinker {
    private FakeStore store;
    private OktaAccountLinker linker;
    private Map<String, String> config;

    @Before
    public void setUp() {
        store = new FakeStore();
        linker = new OktaAccountLinker(store);
        config = config();
    }

    private String map(JsonObject claims) throws OktaException {
        return linker.mapUsername(new OktaIdTokenValidator.Claims(claims), settings(config, null));
    }

    private void mapRefused(JsonObject claims, String reason) {
        try {
            map(claims);
            fail("expected refusal: " + reason);
        }
        catch (OktaException e) {
            assertTrue("'" + e.getMessage() + "' should mention '" + reason + "'", e.getMessage().contains(reason));
            assertEquals(403, e.getStatus());
        }
    }

    @Test
    public void usernameAsIs() throws Exception {
        assertEquals("jdoe@sbpdiscovery.org", map(claims()));
    }

    @Test
    public void usernameFromAnotherClaim() throws Exception {
        config.put(OktaSettings.PROP_USERNAME_CLAIM, "email");
        JsonObject c = claims();
        c.addProperty("email", "jane.doe@sbpdiscovery.org");
        assertEquals("jane.doe@sbpdiscovery.org", map(c));
    }

    @Test
    public void domainStripped() throws Exception {
        config.put(OktaSettings.PROP_USERNAME_DOMAIN, "sbpdiscovery.org");
        assertEquals("jdoe", map(claims()));
        JsonObject c = claims();
        c.addProperty("preferred_username", "JDoe@SBPDiscovery.ORG");
        assertEquals("JDoe", map(c));
        // a leading @ in the setting is fine
        config.put(OktaSettings.PROP_USERNAME_DOMAIN, "@sbpdiscovery.org");
        assertEquals("jdoe", map(claims()));
    }

    @Test
    public void otherDomainRefused() {
        config.put(OktaSettings.PROP_USERNAME_DOMAIN, "sbpdiscovery.org");
        JsonObject c = claims();
        c.addProperty("preferred_username", "jdoe@other.org");
        mapRefused(c, "not in okta.username.domain");
        c.addProperty("preferred_username", "jdoe@evil.sbpdiscovery.org");
        mapRefused(c, "not in okta.username.domain");
        c.addProperty("preferred_username", "jdoe@sbpdiscovery.org.evil.com");
        mapRefused(c, "not in okta.username.domain");
        c.addProperty("preferred_username", "jdoe");
        mapRefused(c, "not in okta.username.domain");
        c.addProperty("preferred_username", "@sbpdiscovery.org");
        mapRefused(c, "not in okta.username.domain");
        c.addProperty("preferred_username", "a@b@sbpdiscovery.org");
        mapRefused(c, "more than one @");
    }

    @Test
    public void missingClaimRefused() {
        JsonObject c = claims();
        c.remove("preferred_username");
        mapRefused(c, "no 'preferred_username' claim");
        c.addProperty("preferred_username", "");
        mapRefused(c, "no 'preferred_username' claim");
    }

    @Test
    public void invalidGenePatternUsernameRefused() {
        JsonObject c = claims();
        for (String bad : new String[] { "-jdoe", "j/doe", "jdoe;rm", " jdoe", ".jdoe", "j doe" }) {
            c.addProperty("preferred_username", bad);
            mapRefused(c, "not a valid GenePattern user name");
        }
    }

    @Test
    public void requiredGroup() throws Exception {
        OktaIdTokenValidator.Claims c = new OktaIdTokenValidator.Claims(claims());
        // off by default
        linker.checkGroup(c, settings(config, null), "jdoe");

        config.put(OktaSettings.PROP_REQUIRED_GROUP, "genepattern-users");
        linker.checkGroup(c, settings(config, null), "jdoe");

        config.put(OktaSettings.PROP_REQUIRED_GROUP, "genepattern-class-2027");
        try {
            linker.checkGroup(c, settings(config, null), "jdoe");
            fail();
        }
        catch (OktaException e) {
            assertEquals(OktaAccountLinker.NOT_IN_GROUP, e.getUserMessage());
        }

        // no groups claim at all
        JsonObject noGroups = claims();
        noGroups.remove("groups");
        config.put(OktaSettings.PROP_REQUIRED_GROUP, "genepattern-users");
        try {
            linker.checkGroup(new OktaIdTokenValidator.Claims(noGroups), settings(config, null), "jdoe");
            fail();
        }
        catch (OktaException e) {
            assertEquals(403, e.getStatus());
        }

        // a different groups claim name
        JsonObject other = claims();
        JsonArray g = new JsonArray();
        g.add(new com.google.gson.JsonPrimitive("genepattern-users"));
        other.add("gp_groups", g);
        other.remove("groups");
        config.put(OktaSettings.PROP_GROUPS_CLAIM, "gp_groups");
        linker.checkGroup(new OktaIdTokenValidator.Claims(other), settings(config, null), "jdoe");
    }

    @Test
    public void firstSignInCreatesTheAccount() throws Exception {
        assertEquals("jdoe", linker.link("jdoe", "00uJDOE", "jdoe@sbpdiscovery.org"));
        assertEquals("00uJDOE", store.getProperty("jdoe", OktaAccountLinker.PROP_SUB));
        assertEquals("jdoe@sbpdiscovery.org", store.getProperty("jdoe", OktaAccountLinker.PROP_EMAIL));
        assertEquals("jdoe@sbpdiscovery.org", store.emails.get("jdoe"));
        String pw = store.passwords.get("jdoe");
        assertNotNull(pw);
        assertTrue("a 256-bit random password", pw.length() >= 43);
    }

    @Test
    public void existingAccountIsLinked() throws Exception {
        store.add("JDoe");
        assertEquals("JDoe", linker.link("jdoe", "00uJDOE", "jdoe@sbpdiscovery.org"));
        assertEquals("00uJDOE", store.getProperty("JDoe", OktaAccountLinker.PROP_SUB));
        // and later sign-ins by the same Okta user work, updating the email
        assertEquals("JDoe", linker.link("jdoe", "00uJDOE", "jane.doe@sbpdiscovery.org"));
        assertEquals("jane.doe@sbpdiscovery.org", store.getProperty("JDoe", OktaAccountLinker.PROP_EMAIL));
    }

    @Test
    public void caseInsensitiveMatchIsExactNotAPattern() {
        // "_" is a LIKE wildcard: the ilike candidates for "alic_" can include "alice"
        assertEquals(-1, UserDAO.indexOfIgnoreCase("alic_", Arrays.asList("alice")));
        assertEquals(1, UserDAO.indexOfIgnoreCase("alic_", Arrays.asList("alice", "ALIC_")));
        assertEquals(1, UserDAO.indexOfIgnoreCase("Bob", Arrays.asList("BOB", "Bob")));
        assertEquals(0, UserDAO.indexOfIgnoreCase("bob", Arrays.asList("BOB", "b%b")));
    }

    @Test
    public void linkingIsCommitted() throws Exception {
        linker.link("jdoe", "00uJDOE", "jdoe@sbpdiscovery.org");
        assertEquals(1, store.commits);
        linker.link("jdoe", "00uJDOE", "jdoe@sbpdiscovery.org");
        assertEquals(2, store.commits);
    }

    /** A store whose first commit blocks until released, and which counts lookups from other threads. */
    private static class BlockingStore extends FakeStore {
        final CountDownLatch inCommit = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger lookupsDuringCommit = new AtomicInteger();
        volatile Thread committer;

        @Override
        public synchronized String findUserId(String username) {
            if (committer != null && committer != Thread.currentThread()) lookupsDuringCommit.incrementAndGet();
            return super.findUserId(username);
        }

        @Override
        public void commit() {
            if (committer == null) {
                committer = Thread.currentThread();
                inCommit.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            super.commit();
        }
    }

    private static Thread linkInThread(final OktaAccountLinker l, final String sub, final AtomicReference<Object> result) {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    result.set(l.link("jdoe", sub, "jdoe@sbpdiscovery.org"));
                }
                catch (Throwable e) {
                    result.set(e);
                }
            }
        });
        t.start();
        return t;
    }

    @Test
    public void secondSubWaitsForTheFirstCommitAndIsRefused() throws Exception {
        BlockingStore blocking = new BlockingStore();
        blocking.add("jdoe"); // an existing, unlinked account
        OktaAccountLinker l = new OktaAccountLinker(blocking);

        AtomicReference<Object> first = new AtomicReference<Object>();
        AtomicReference<Object> second = new AtomicReference<Object>();
        Thread a = linkInThread(l, "00uFIRST", first);
        assertTrue("first link should reach commit", blocking.inCommit.await(10, TimeUnit.SECONDS));
        Thread b = linkInThread(l, "00uSECOND", second);

        // while the first commit is in progress, the second link must not even look the account up
        b.join(300);
        assertTrue("second link should be waiting", b.isAlive());
        assertEquals(0, blocking.lookupsDuringCommit.get());

        blocking.release.countDown();
        a.join(10000);
        b.join(10000);
        assertFalse(a.isAlive() || b.isAlive());

        assertEquals("jdoe", first.get());
        assertTrue("second link should be refused, got " + second.get(), second.get() instanceof OktaException);
        assertEquals(OktaAccountLinker.LINKED_TO_OTHER, ((OktaException) second.get()).getUserMessage());
        assertEquals("00uFIRST", blocking.getProperty("jdoe", OktaAccountLinker.PROP_SUB));
        assertEquals(1, blocking.commits); // the refused link commits nothing
    }

    @Test
    public void accountLinkedToAnotherSubIsRefused() throws Exception {
        store.add("jdoe");
        store.setProperty("jdoe", OktaAccountLinker.PROP_SUB, "00uORIGINAL");
        try {
            linker.link("jdoe", "00uNEWPERSON", "jdoe@sbpdiscovery.org");
            fail();
        }
        catch (OktaException e) {
            assertEquals(403, e.getStatus());
            assertEquals(OktaAccountLinker.LINKED_TO_OTHER, e.getUserMessage());
        }
        assertEquals("00uORIGINAL", store.getProperty("jdoe", OktaAccountLinker.PROP_SUB));
    }
}
