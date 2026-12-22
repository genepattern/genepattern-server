/*******************************************************************************
 * Copyright (c) 2003-2022 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/

package org.genepattern.server.webservice.server;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;

import javax.activation.DataHandler;
import javax.activation.FileDataSource;

import org.genepattern.webservice.WebServiceException;

/**
 * Utilities methods
 * 
 * @author Joshua Gould
 * 
 */
public class Util {
    private Util() {
    }

    /**
     * Download the contents at the url and save them to a local temp file. Return a handle to the local file.
     * 
     * @param url
     * @return handle to local temp file
     * @throws WebServiceException
     */
    /** The file, if it is in java.io.tmpdir or GenePattern's temp folder; otherwise refused. */
    private static File checkLocalZip(final File file) throws WebServiceException {
        final File javaTmp = new File(System.getProperty("java.io.tmpdir"));
        File gpTmp = null;
        try {
            gpTmp = org.genepattern.server.config.ServerConfigurationFactory.instance().getTempDir(
                    org.genepattern.server.config.GpContext.getServerContext());
        }
        catch (Throwable t) {
            // no server config (e.g. in a client): java.io.tmpdir only
        }
        try {
            final File canonical = file.getCanonicalFile();
            if (org.genepattern.server.util.SafePaths.isUnder(javaTmp.getCanonicalFile(), canonical)
                    || (gpTmp != null && org.genepattern.server.util.SafePaths.isUnder(gpTmp.getCanonicalFile(), canonical))) {
                return file;
            }
        }
        catch (IOException e) {
            throw new WebServiceException(e);
        }
        throw new WebServiceException("Only a URL or an uploaded zip file can be installed: " + file.getName());
    }

    public static File downloadUrl(String url) throws WebServiceException {
        // A local file only from a temp folder (where GenePattern itself puts uploaded and
        // downloaded zips); anything else could make the server read any of its files.
        if (new File(url).exists()) {
            return checkLocalZip(new File(url));
        }
        try {
            URL u = new URL(url);

            if ("file".equalsIgnoreCase(u.getProtocol())) {
                return checkLocalZip(new File(new URI(u.toExternalForm())));
            }
            final boolean allowPrivate = org.genepattern.server.config.ServerConfigurationFactory.instance().getGPBooleanProperty(
                    org.genepattern.server.config.GpContext.getServerContext(), org.genepattern.server.util.SafeUrls.PROP_ALLOW_PRIVATE, true);
            final String why = org.genepattern.server.util.SafeUrls.whyRefused(u, allowPrivate);
            if (why != null) {
                throw new WebServiceException(why);
            }
            OutputStream os = null;
            InputStream is = null;
            try {
                File file = File.createTempFile("tmp", null);
                os = new FileOutputStream(file);
                is = u.openStream();
                byte[] buf = new byte[100000];
                int i;
                while ((i = is.read(buf, 0, buf.length)) > 0) {
                    os.write(buf, 0, i);

                }
                return file;
            } catch (IOException ioe) {
                throw new WebServiceException(ioe);
            } finally {
                if (os != null) {
                    try {
                        os.close();
                    } catch (IOException x) {
                    }
                }
                if (is != null) {
                    try {
                        is.close();
                    } catch (IOException x) {
                    }
                }

            }

        } catch (MalformedURLException e) {
            throw new WebServiceException(e);
        } catch (URISyntaxException e) {
            throw new WebServiceException(e);
        }

    }

    public static void copyFile(File source, File dest) {
        // null case of copying back to the same filename
        if (source.getAbsolutePath().equals(dest.getAbsolutePath())) return;
        
        
        byte[] buf = new byte[100000];
        int j;
        FileOutputStream os = null;
        FileInputStream is = null;
        try {
            os = new FileOutputStream(dest);
            is = new FileInputStream(source);
            while ((j = is.read(buf, 0, buf.length)) > 0) {
                os.write(buf, 0, j);
            }
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            try {
                if (is != null) {
                    is.close();
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
            try {
                if (os != null) {
                    os.close();
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    public static File getAxisFile(DataHandler dh) {
        javax.activation.DataSource ds = dh.getDataSource();
        if (ds instanceof FileDataSource) { // if local
            return ((FileDataSource) ds).getFile();
        }
        // if through SOAP org.apache.axis.attachments.ManagedMemoryDataSource
        return new File(dh.getName());
    }
}
