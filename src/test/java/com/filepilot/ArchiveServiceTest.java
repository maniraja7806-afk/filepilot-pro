package com.filepilot;

import com.filepilot.exceptions.PathTraversalException;
import com.filepilot.services.archive.ArchiveService;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class ArchiveServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testCreateInspectVerifyAndExtractZipTarGzAnd7z() throws IOException {
        Path srcDir = Files.createDirectory(tempDir.resolve("payload"));
        Files.writeString(srcDir.resolve("hello.txt"), "Hello Archive World!");
        Files.writeString(srcDir.resolve("data.json"), "{\"ok\":true}");

        ArchiveService svc = new ArchiveService();

        // ZIP with password
        Path zipOut = tempDir.resolve("test.zip");
        svc.createArchive(List.of(srcDir), zipOut, ArchiveService.ArchiveFormat.ZIP,
                ArchiveService.CompressionPreset.NORMAL, "secret123".toCharArray(), null, new AtomicBoolean(false));
        assertTrue(Files.exists(zipOut));
        assertTrue(svc.verifyIntegrity(zipOut, "secret123".toCharArray()).valid());

        Path zipDest = Files.createDirectory(tempDir.resolve("outZip"));
        svc.extractArchive(zipOut, zipDest, Set.of(), "secret123".toCharArray(), null, new AtomicBoolean(false));
        assertEquals("Hello Archive World!", Files.readString(zipDest.resolve("payload/hello.txt")));

        // TAR.GZ
        Path tgzOut = tempDir.resolve("test.tar.gz");
        svc.createArchive(List.of(srcDir), tgzOut, ArchiveService.ArchiveFormat.TAR_GZ,
                ArchiveService.CompressionPreset.NORMAL, null, null, new AtomicBoolean(false));
        assertTrue(svc.verifyIntegrity(tgzOut, null).valid());
        Path tgzDest = Files.createDirectory(tempDir.resolve("outTgz"));
        svc.extractArchive(tgzOut, tgzDest, Set.of(), null, null, new AtomicBoolean(false));
        assertTrue(Files.exists(tgzDest.resolve("payload/data.json")));

        // 7Z
        Path sevenZOut = tempDir.resolve("test.7z");
        svc.createArchive(List.of(srcDir), sevenZOut, ArchiveService.ArchiveFormat.SEVEN_Z,
                ArchiveService.CompressionPreset.NORMAL, null, null, new AtomicBoolean(false));
        assertTrue(svc.verifyIntegrity(sevenZOut, null).valid());
        Path sevenZDest = Files.createDirectory(tempDir.resolve("out7z"));
        svc.extractArchive(sevenZOut, sevenZDest, Set.of(), null, null, new AtomicBoolean(false));
        assertEquals("Hello Archive World!", Files.readString(sevenZDest.resolve("payload/hello.txt")));
    }

    @Test
    void testBlocksMaliciousZipSlipArchive() throws IOException {
        Path evilZip = tempDir.resolve("evil.zip");
        try (ZipArchiveOutputStream zos = new ZipArchiveOutputStream(Files.newOutputStream(evilZip))) {
            ZipArchiveEntry entry = new ZipArchiveEntry("../../evil.txt");
            zos.putArchiveEntry(entry);
            zos.write("malicious".getBytes(StandardCharsets.UTF_8));
            zos.closeArchiveEntry();
        }
        ArchiveService svc = new ArchiveService();
        Path extractDir = Files.createDirectory(tempDir.resolve("safeDest"));
        assertThrows(PathTraversalException.class, () ->
                svc.extractArchive(evilZip, extractDir, Set.of(), null, null, new AtomicBoolean(false)));
    }
}
