/*******************************************************************************
 * Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.genepattern.server.JobInfoWrapper.OutputFile;
import org.genepattern.server.config.GpConfig;
import org.genepattern.server.config.GpContext;
import org.genepattern.webservice.JobInfo;
import org.genepattern.webservice.TaskInfo;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mockito;

/**
 * Tests for the 'job.featuredOutput' module setting.
 */
public class TestJobInfoWrapperFeaturedOutput {
    private static final String LSID="urn:lsid:example.org:test.module:00001:1";

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static List<OutputFile> files(final String... names) {
        final List<OutputFile> list = new ArrayList<OutputFile>();
        for(final String name : names) {
            final OutputFile f = Mockito.mock(OutputFile.class);
            Mockito.when(f.getName()).thenReturn(name);
            list.add(f);
        }
        return list;
    }

    private static String nameOf(final OutputFile f) {
        return f == null ? null : f.getName();
    }

    private static String find(final String patterns, final String... names) {
        return nameOf(JobInfoWrapper.findFeaturedOutput(files(names), patterns));
    }

    @Test
    public void matchAmongSeveralFiles() {
        Assert.assertEquals("ECOLI_TEST_dashboard.html",
            find("*_dashboard.html", "stdout.txt", "report.csv", "ECOLI_TEST_dashboard.html", "other_dashboard.html"));
    }

    @Test
    public void firstPatternWins() {
        // the later pattern matches an earlier file, but the first pattern has a match
        Assert.assertEquals("b.html", find("*.html, *.csv", "a.csv", "b.html"));
        Assert.assertEquals("a.csv", find("*.csv,*.html", "a.csv", "b.html"));
    }

    @Test
    public void laterPatternUsedWhenFirstHasNoMatch() {
        Assert.assertEquals("a.csv", find("*.xyz, *.csv", "a.csv", "b.html"));
    }

    @Test
    public void subfolderFilesIgnored() {
        Assert.assertEquals("ECOLI_TEST_dashboard.html",
            find("*.html", "SpectroMesa-DIA-1.9.0/ECOLI_TEST/index.html", "ECOLI_TEST_dashboard.html"));
        Assert.assertNull(find("*.html", "SpectroMesa-DIA-1.9.0/ECOLI_TEST/index.html"));
    }

    @Test
    public void noMatch() {
        Assert.assertNull(find("*_dashboard.html", "stdout.txt", "report.csv"));
        Assert.assertNull(find("*_dashboard.html"));
    }

    @Test
    public void nullEmptyOrWhitespacePatterns() {
        Assert.assertNull(find(null, "a.html"));
        Assert.assertNull(find("", "a.html"));
        Assert.assertNull(find("   ", "a.html"));
        Assert.assertNull(find(" , ,", "a.html"));
        Assert.assertNull(JobInfoWrapper.findFeaturedOutput(null, "*.html"));
    }

    @Test
    public void whitespaceAroundCommas() {
        Assert.assertEquals("a.html", find("  *.xyz  ,   *.html  ", "a.html"));
    }

    private GpConfig config(final String yaml) throws IOException {
        final File configFile = temp.newFile("config_test.yaml");
        final FileWriter w = new FileWriter(configFile);
        try {
            w.write(yaml);
        }
        finally {
            w.close();
        }
        return new GpConfig.Builder().configFile(configFile).build();
    }

    private static final String BASE_YAML =
        "default.properties:\n"
        + "    executor: RuntimeExec\n"
        + "executors:\n"
        + "    RuntimeExec:\n"
        + "        classname: org.genepattern.server.executor.RuntimeCommandExecutor\n";

    private TaskInfo taskInfoWithManifestValue(final String value) {
        final TaskInfo taskInfo = new TaskInfo();
        taskInfo.setName("TestModule");
        taskInfo.giveTaskInfoAttributes().put("LSID", LSID);
        if (value != null) {
            taskInfo.giveTaskInfoAttributes().put(JobInfoWrapper.PROP_FEATURED_OUTPUT, value);
        }
        return taskInfo;
    }

    private GpContext contextFor(final TaskInfo taskInfo) {
        final JobInfo jobInfo = new JobInfo();
        jobInfo.setTaskName("TestModule");
        jobInfo.setTaskLSID(LSID);
        return GpContext.getContextForJob(jobInfo, taskInfo);
    }

    @Test
    public void manifestValueIsReadFromConfig() throws IOException {
        final GpConfig gpConfig = config(BASE_YAML);
        final String value = gpConfig.getGPProperty(contextFor(taskInfoWithManifestValue("*_dashboard.html")), JobInfoWrapper.PROP_FEATURED_OUTPUT);
        Assert.assertEquals("*_dashboard.html", value);
    }

    @Test
    public void notSetIsNull() throws IOException {
        final GpConfig gpConfig = config(BASE_YAML);
        Assert.assertNull(gpConfig.getGPProperty(contextFor(taskInfoWithManifestValue(null)), JobInfoWrapper.PROP_FEATURED_OUTPUT));
    }

    @Test
    public void moduleNameOverridesManifest() throws IOException {
        final GpConfig gpConfig = config(BASE_YAML
            + "module.properties:\n"
            + "    TestModule:\n"
            + "        job.featuredOutput: '*.html'\n");
        final String value = gpConfig.getGPProperty(contextFor(taskInfoWithManifestValue("*_dashboard.html")), JobInfoWrapper.PROP_FEATURED_OUTPUT);
        Assert.assertEquals("*.html", value);
    }

    @Test
    public void lsidOverridesManifest() throws IOException {
        final GpConfig gpConfig = config(BASE_YAML
            + "module.properties:\n"
            + "    " + LSID + ":\n"
            + "        job.featuredOutput: '*.csv'\n");
        final String value = gpConfig.getGPProperty(contextFor(taskInfoWithManifestValue("*_dashboard.html")), JobInfoWrapper.PROP_FEATURED_OUTPUT);
        Assert.assertEquals("*.csv", value);
    }
}
