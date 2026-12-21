/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Writer;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * importPipelineZip and importSuiteZip: listed in permissionMap.xml they work like any permission;
 * missing from it (a server upgraded with its old file) they follow createModule instead of
 * allowing everyone.
 */
public class TestAuthorizationManagerImportZip {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String ADMIN = "admin_user";
    private static final String USER = "plain_user";

    /** AuthorizationManager with a fixed user-to-group mapping, so no server config is needed. */
    private static class TestManager extends AuthorizationManager {
        TestManager(final File resourcesDir) {
            super(resourcesDir);
        }

        @Override
        protected Set<String> getGroups(final String userID) {
            if (ADMIN.equals(userID)) {
                return new HashSet<String>(Collections.singletonList("administrators"));
            }
            return new HashSet<String>();
        }
    }

    private AuthorizationManager managerFor(final String permissions) throws IOException {
        final File dir = tmp.newFolder();
        final Writer w = new FileWriter(new File(dir, "permissionMap.xml"));
        try {
            w.write("<permissionMap>\n" + permissions + "</permissionMap>\n");
        }
        finally {
            w.close();
        }
        return new TestManager(dir);
    }

    private static String perm(final String name, final String group) {
        return "<permission name=\"" + name + "\"><group name=\"" + group + "\"/></permission>\n";
    }

    @Test
    public void shippedDefaults() throws IOException {
        final AuthorizationManager m = managerFor(perm("createModule", "administrators")
                + perm("createPublicPipeline", "*")
                + perm(AuthorizationManager.IMPORT_PIPELINE_ZIP, "administrators")
                + perm(AuthorizationManager.IMPORT_SUITE_ZIP, "administrators"));
        assertTrue(m.checkPermission(AuthorizationManager.IMPORT_PIPELINE_ZIP, ADMIN));
        assertTrue(m.checkPermission(AuthorizationManager.IMPORT_SUITE_ZIP, ADMIN));
        assertFalse(m.checkPermission(AuthorizationManager.IMPORT_PIPELINE_ZIP, USER));
        assertFalse(m.checkPermission(AuthorizationManager.IMPORT_SUITE_ZIP, USER));
        // users can still create pipelines
        assertTrue(m.checkPermission("createPublicPipeline", USER));
    }

    @Test
    public void oldPermissionMapFallsBackToCreateModule() throws IOException {
        final AuthorizationManager m = managerFor(perm("createModule", "administrators"));
        assertTrue(m.checkPermission(AuthorizationManager.IMPORT_PIPELINE_ZIP, ADMIN));
        assertFalse(m.checkPermission(AuthorizationManager.IMPORT_PIPELINE_ZIP, USER));
        assertFalse(m.checkPermission(AuthorizationManager.IMPORT_SUITE_ZIP, USER));
        // other unlisted permissions keep the old behavior (allowed)
        assertTrue(m.checkPermission("createPipeline", USER));
    }

    @Test
    public void adminCanOpenImportToEveryone() throws IOException {
        final AuthorizationManager m = managerFor(perm("createModule", "administrators")
                + perm(AuthorizationManager.IMPORT_PIPELINE_ZIP, "*"));
        assertTrue(m.checkPermission(AuthorizationManager.IMPORT_PIPELINE_ZIP, USER));
        assertFalse(m.checkPermission(AuthorizationManager.IMPORT_SUITE_ZIP, USER));
    }

    @Test
    public void createModuleOpenToEveryone() throws IOException {
        final AuthorizationManager m = managerFor(perm("createModule", "*"));
        assertTrue(m.checkPermission(AuthorizationManager.IMPORT_PIPELINE_ZIP, USER));
    }
}
