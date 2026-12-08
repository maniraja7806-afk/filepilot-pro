package com.filepilot.services.security;

import com.filepilot.exceptions.FilePilotException;
import com.filepilot.exceptions.OperationCancelledException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Streaming cryptographic hash calculation and verification (MD5, SHA-1, SHA-256, SHA-512).
 */
public class HashService {

    public enum Algorithm {
        MD5("MD5"),
        SHA1("SHA-1"),
        SHA256("SHA-256"),
        SHA512("SHA-512");

        private final String jcaName;

        Algorithm(String jcaName) {
            this.jcaName = jcaName;
        }

        public String getJcaName() {
            return jcaName;
        }
    }

    public String computeHash(Path file, Algorithm algorithm, AtomicBoolean cancelled) {
        if (file == null || !Files.isRegularFile(file)) {
            throw new FilePilotException("Cannot hash non-regular file: " + file);
        }
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm.getJcaName());
            byte[] buf = new byte[64 * 1024];
            try (InputStream in = Files.newInputStream(file)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    if ((cancelled != null && cancelled.get()) || Thread.currentThread().isInterrupted()) {
                        throw new OperationCancelledException("Hash calculation cancelled");
                    }
                    md.update(buf, 0, n);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (OperationCancelledException e) {
            throw e;
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new FilePilotException("Failed to compute " + algorithm.getJcaName() + " for " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }

    public boolean verifyHash(Path file, Algorithm algorithm, String expectedHex, AtomicBoolean cancelled) {
        if (expectedHex == null || expectedHex.isBlank()) {
            return false;
        }
        String actual = computeHash(file, algorithm, cancelled);
        return actual.equalsIgnoreCase(expectedHex.trim().toLowerCase(Locale.ROOT));
    }
}
