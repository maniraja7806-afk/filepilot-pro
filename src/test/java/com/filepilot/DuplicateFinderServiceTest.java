package com.filepilot;

import com.filepilot.services.duplicate.DuplicateFinderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class DuplicateFinderServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testDuplicateDetectionBySha256AndExactBytesAndSameName() throws IOException {
        Path subA = Files.createDirectory(tempDir.resolve("a"));
        Path subB = Files.createDirectory(tempDir.resolve("b"));

        Files.writeString(subA.resolve("photo.jpg"), "identical-image-payload");
        Files.writeString(subB.resolve("photo_copy.jpg"), "identical-image-payload");
        Files.writeString(subB.resolve("photo.jpg"), "different-content-same-name");

        DuplicateFinderService svc = new DuplicateFinderService();

        var shaGroups = svc.findDuplicates(List.of(tempDir), DuplicateFinderService.DetectionMethod.SHA256_HASH,
                true, new AtomicBoolean(false), null);
        assertEquals(1, shaGroups.size());
        assertEquals(2, shaGroups.get(0).count());

        var exactGroups = svc.findDuplicates(List.of(tempDir), DuplicateFinderService.DetectionMethod.EXACT_BYTES,
                true, new AtomicBoolean(false), null);
        assertEquals(1, exactGroups.size());
        assertEquals(2, exactGroups.get(0).count());

        var nameGroups = svc.findDuplicates(List.of(tempDir), DuplicateFinderService.DetectionMethod.SAME_NAME,
                true, new AtomicBoolean(false), null);
        assertEquals(1, nameGroups.size());
        assertEquals(2, nameGroups.get(0).count());
    }
}
