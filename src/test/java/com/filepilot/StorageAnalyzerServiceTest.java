package com.filepilot;

import com.filepilot.services.storage.StorageAnalyzerService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class StorageAnalyzerServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testAnalyzeSizesExtensionsAndEmptyFolders() throws IOException {
        Path pics = Files.createDirectory(tempDir.resolve("pics"));
        Path empty = Files.createDirectory(tempDir.resolve("emptyDir"));
        Files.write(pics.resolve("a.png"), new byte[1024]);
        Files.write(tempDir.resolve("doc.txt"), new byte[512]);

        StorageAnalyzerService svc = new StorageAnalyzerService();
        var report = svc.analyze(tempDir, new AtomicBoolean(false), null);

        assertEquals(1536L, report.totalAnalyzedBytes());
        assertEquals(1, report.emptyFolders().size());
        assertEquals(empty, report.emptyFolders().get(0));
        assertEquals(2, report.extensionStats().size());
        assertEquals(".png", report.extensionStats().get(0).extension());
        assertEquals(1024L, report.largestFiles().get(0).getSizeBytes());
    }
}
