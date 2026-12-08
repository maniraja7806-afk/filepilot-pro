package com.filepilot;

import com.filepilot.services.comparison.FileComparisonService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FileComparisonServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testCompareTextFilesAndFolders() throws IOException {
        Path leftFile = Files.writeString(tempDir.resolve("a.txt"), "line1\nline2\nline3\n");
        Path rightFile = Files.writeString(tempDir.resolve("b.txt"), "line1\nline2-edited\nline3\nline4\n");

        FileComparisonService svc = new FileComparisonService();
        List<FileComparisonService.TextDiffLine> diff = svc.compareTextFiles(leftFile, rightFile);
        assertTrue(diff.stream().anyMatch(d -> d.type() == FileComparisonService.DiffType.REMOVED));
        assertTrue(diff.stream().anyMatch(d -> d.type() == FileComparisonService.DiffType.ADDED));

        Path leftDir = Files.createDirectory(tempDir.resolve("leftDir"));
        Path rightDir = Files.createDirectory(tempDir.resolve("rightDir"));
        Files.writeString(leftDir.resolve("same.txt"), "identical");
        Files.writeString(rightDir.resolve("same.txt"), "identical");
        Files.writeString(leftDir.resolve("changed.txt"), "v1");
        Files.writeString(rightDir.resolve("changed.txt"), "v2-longer");
        Files.writeString(leftDir.resolve("leftOnly.txt"), "only-l");
        Files.writeString(rightDir.resolve("rightOnly.txt"), "only-r");

        var folderDiff = svc.compareFolders(leftDir, rightDir, true);
        assertEquals(4, folderDiff.size());
        assertEquals(1, folderDiff.stream().filter(i -> i.status() == FileComparisonService.FolderDiffStatus.IDENTICAL).count());
        assertEquals(1, folderDiff.stream().filter(i -> i.status() == FileComparisonService.FolderDiffStatus.CHANGED).count());
        assertEquals(1, folderDiff.stream().filter(i -> i.status() == FileComparisonService.FolderDiffStatus.MISSING_IN_RIGHT).count());
        assertEquals(1, folderDiff.stream().filter(i -> i.status() == FileComparisonService.FolderDiffStatus.MISSING_IN_LEFT).count());
    }
}
