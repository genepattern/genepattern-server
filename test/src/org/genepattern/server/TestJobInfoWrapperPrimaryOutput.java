/*******************************************************************************
 * Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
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
 * Tests for the 'job.primaryOutput' module setting.
 */
public class TestJobInfoWrapperPrimaryOutput {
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

    private static List<String> find(final String patterns, final String... names) {
        final List<String> found = new ArrayList<String>();
        for(final OutputFile f : JobInfoWrapper.findPrimaryOutputs(files(names), patterns)) {
            found.add(f.getName());
        }
        return found;
    }

    private static List<String> list(final String... names) {
        return Arrays.asList(names);
    }

    @Test
    public void onePatternOneMatch() {
        Assert.assertEquals(list("ECOLI_TEST_dashboard.html"),
            find("*_dashboard.html", "stdout.txt", "report.csv", "ECOLI_TEST_dashboard.html"));
    }

    @Test
    public void onlyFirstMatchOfAPatternIsUsed() {
        Assert.assertEquals(list("a_dashboard.html"),
            find("*_dashboard.html", "a_dashboard.html", "b_dashboard.html"));
    }

    @Test
    public void severalPatternsInPatternOrder() {
        Assert.assertEquals(list("b.html", "a.csv"), find("*.html, *.csv", "a.csv", "b.html"));
        Assert.assertEquals(list("a.csv", "b.html"), find("*.csv,*.html", "a.csv", "b.html"));
    }

    @Test
    public void patternWithNoMatchContributesNothing() {
        Assert.assertEquals(list("a.csv"), find("*.xyz, *.csv", "a.csv", "b.html"));
    }

    @Test
    public void patternSkipsFilesAlreadyAdded() {
        // the second pattern also matches a.html, so it contributes the next match instead
        Assert.assertEquals(list("a.html", "b.html"), find("a.html, *.html", "a.html", "b.html"));
        // nothing new to add for the second pattern
        Assert.assertEquals(list("a.html"), find("*.html, a.html", "a.html"));
    }

    @Test
    public void maximumOfFour() {
        Assert.assertEquals(list("1.txt", "2.txt", "3.txt", "4.txt"),
            find("1.txt,2.txt,3.txt,4.txt,5.txt", "5.txt", "4.txt", "3.txt", "2.txt", "1.txt"));
        Assert.assertEquals(JobInfoWrapper.MAX_PRIMARY_OUTPUTS, 4);
    }

    @Test
    public void subfolderFilesIgnored() {
        Assert.assertEquals(list("ECOLI_TEST_dashboard.html"),
            find("*.html", "SpectroMesa-DIA-1.9.0/ECOLI_TEST/index.html", "ECOLI_TEST_dashboard.html"));
        Assert.assertTrue(find("*.html", "SpectroMesa-DIA-1.9.0/ECOLI_TEST/index.html").isEmpty());
    }

    @Test
    public void noMatch() {
        Assert.assertTrue(find("*_dashboard.html", "stdout.txt", "report.csv").isEmpty());
        Assert.assertTrue(find("*_dashboard.html").isEmpty());
    }

    @Test
    public void nullEmptyOrWhitespacePatterns() {
        Assert.assertTrue(find(null, "a.html").isEmpty());
        Assert.assertTrue(find("", "a.html").isEmpty());
        Assert.assertTrue(find("   ", "a.html").isEmpty());
        Assert.assertTrue(find(" , ,", "a.html").isEmpty());
        Assert.assertNotNull(JobInfoWrapper.findPrimaryOutputs(null, "*.html"));
        Assert.assertTrue(JobInfoWrapper.findPrimaryOutputs(null, "*.html").isEmpty());
    }

    @Test
    public void whitespaceAroundCommas() {
        Assert.assertEquals(list("a.html", "b.csv"), find("  *.xyz  ,   *.html  ,  b.csv ", "a.html", "b.csv"));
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
            taskInfo.giveTaskInfoAttributes().put(JobInfoWrapper.PROP_PRIMARY_OUTPUT, value);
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
        final String value = gpConfig.getGPProperty(contextFor(taskInfoWithManifestValue("*_dashboard.html")), JobInfoWrapper.PROP_PRIMARY_OUTPUT);
        Assert.assertEquals("*_dashboard.html", value);
    }

    @Test
    public void notSetIsNull() throws IOException {
        final GpConfig gpConfig = config(BASE_YAML);
        Assert.assertNull(gpConfig.getGPProperty(contextFor(taskInfoWithManifestValue(null)), JobInfoWrapper.PROP_PRIMARY_OUTPUT));
    }

    @Test
    public void moduleNameOverridesManifest() throws IOException {
        final GpConfig gpConfig = config(BASE_YAML
            + "module.properties:\n"
            + "    TestModule:\n"
            + "        job.primaryOutput: '*.html'\n");
        final String value = gpConfig.getGPProperty(contextFor(taskInfoWithManifestValue("*_dashboard.html")), JobInfoWrapper.PROP_PRIMARY_OUTPUT);
        Assert.assertEquals("*.html", value);
    }

    @Test
    public void lsidOverridesManifest() throws IOException {
        final GpConfig gpConfig = config(BASE_YAML
            + "module.properties:\n"
            + "    " + LSID + ":\n"
            + "        job.primaryOutput: '*.csv'\n");
        final String value = gpConfig.getGPProperty(contextFor(taskInfoWithManifestValue("*_dashboard.html")), JobInfoWrapper.PROP_PRIMARY_OUTPUT);
        Assert.assertEquals("*.csv", value);
    }

    @Test
    public void labelDefaultsToResultsOverview() {
        Assert.assertEquals("Results Overview", JobInfoWrapper.primaryOutputLabel(null));
        Assert.assertEquals("Results Overview", JobInfoWrapper.primaryOutputLabel(""));
        Assert.assertEquals("Results Overview", JobInfoWrapper.primaryOutputLabel("   "));
    }

    @Test
    public void labelIsTrimmed() {
        Assert.assertEquals("GSEA Report", JobInfoWrapper.primaryOutputLabel("  GSEA Report "));
    }

    @Test
    public void labelFromManifest() throws IOException {
        final GpConfig gpConfig = config(BASE_YAML);
        final TaskInfo taskInfo = taskInfoWithManifestValue("index.html");
        taskInfo.giveTaskInfoAttributes().put(JobInfoWrapper.PROP_PRIMARY_OUTPUT_LABEL, "GSEA Report");
        Assert.assertEquals("GSEA Report", gpConfig.getGPProperty(contextFor(taskInfo), JobInfoWrapper.PROP_PRIMARY_OUTPUT_LABEL));
    }

    @Test
    public void labelFromConfigOverridesManifest() throws IOException {
        final GpConfig gpConfig = config(BASE_YAML
            + "module.properties:\n"
            + "    TestModule:\n"
            + "        job.primaryOutput.label: 'Dashboard'\n");
        final TaskInfo taskInfo = taskInfoWithManifestValue("index.html");
        taskInfo.giveTaskInfoAttributes().put(JobInfoWrapper.PROP_PRIMARY_OUTPUT_LABEL, "GSEA Report");
        Assert.assertEquals("Dashboard", gpConfig.getGPProperty(contextFor(taskInfo), JobInfoWrapper.PROP_PRIMARY_OUTPUT_LABEL));
    }
}
