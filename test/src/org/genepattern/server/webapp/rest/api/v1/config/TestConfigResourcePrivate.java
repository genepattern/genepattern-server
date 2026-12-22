package org.genepattern.server.webapp.rest.api.v1.config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TestConfigResourcePrivate {
    @Test
    public void privateProperties() {
        for (final String p : new String[] { "smtp.password", "SMTP_SERVER", "okta.client.secret", "aws-profile",
                "database.vendor", "hibernate.connection.password", "github.token", "recaptcha.secret-key",
                "upload.aws.s3.bucket", "remote.exec.host", "globus.client.id", "require.password" }) {
            assertTrue(p, ConfigResource.isPrivateProperty(p));
        }
        for (final String p : new String[] { "GenePatternVersion", "display.name", "job.memory", "upload.maxfiles" }) {
            assertFalse(p, ConfigResource.isPrivateProperty(p));
        }
    }
}
