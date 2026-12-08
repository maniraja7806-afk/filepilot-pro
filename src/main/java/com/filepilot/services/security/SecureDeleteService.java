package com.filepilot.services.security;

import com.filepilot.exceptions.FilePilotException;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Optional multi-pass file overwrite utility before permanent deletion.
 * Note: On modern SSDs/NVMe drives with wear-leveling, software overwrites cannot guarantee
 * physical block erasure; full-disk encryption (BitLocker) or vault encryption is recommended.
 */
public class SecureDeleteService {

    private final SecureRandom random = new SecureRandom();

    public void secureDelete(Path file, int passes) {
        if (file == null || !Files.isRegularFile(file)) {
            throw new FilePilotException("Secure deletion only operates on regular files: " + file);
        }
        int effectivePasses = Math.max(1, Math.min(7, passes));
        try {
            long length = Files.size(file);
            byte[] buf = new byte[64 * 1024];

            for (int pass = 0; pass < effectivePasses; pass++) {
                boolean zeroPass = (pass == effectivePasses - 1);
                if (zeroPass) {
                    Arrays.fill(buf, (byte) 0);
                }
                try (FileChannel ch = FileChannel.open(file, StandardOpenOption.WRITE)) {
                    ch.position(0);
                    long remaining = length;
                    while (remaining > 0) {
                        if (!zeroPass) {
                            random.nextBytes(buf);
                        }
                        int chunk = (int) Math.min(buf.length, remaining);
                        ByteBuffer bb = ByteBuffer.wrap(buf, 0, chunk);
                        while (bb.hasRemaining()) {
                            ch.write(bb);
                        }
                        remaining -= chunk;
                    }
                    ch.force(true);
                }
            }
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new FilePilotException("Secure delete failed for '" + file.getFileName() + "': " + e.getMessage(), e);
        }
    }
}
