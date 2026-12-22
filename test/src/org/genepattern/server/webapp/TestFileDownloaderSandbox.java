package org.genepattern.server.webapp;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import javax.servlet.http.HttpServletResponse;

import org.junit.Test;

public class TestFileDownloaderSandbox {
    @Test
    public void inlineIsSandboxed() {
        HttpServletResponse r = mock(HttpServletResponse.class);
        FileDownloader.applySandboxHeaders(r, "inline");
        verify(r).setHeader("Content-Security-Policy", "sandbox");
        verify(r).setHeader("X-Content-Type-Options", "nosniff");
    }

    @Test
    public void attachmentIsNotSandboxed() {
        HttpServletResponse r = mock(HttpServletResponse.class);
        FileDownloader.applySandboxHeaders(r, "attachment");
        verify(r, never()).setHeader("Content-Security-Policy", "sandbox");
        verify(r).setHeader("X-Content-Type-Options", "nosniff");
    }
}
