package com.filepilot;

import com.filepilot.database.DatabaseManager;
import com.filepilot.models.ConflictAction;
import com.filepilot.models.ConflictResolution;
import com.filepilot.models.FileItem;
import com.filepilot.models.TabState;
import com.filepilot.repositories.OperationHistoryRepository;
import com.filepilot.services.filesystem.FileOperationsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class FileOperationsServiceTest {

    @TempDir
    Path tempDir;

    private FileOperationsService service;

    @BeforeEach
    void setUp() {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("test.db"));
        OperationHistoryRepository historyRepo = new OperationHistoryRepository(db);
        service = new FileOperationsService(historyRepo, null);
    }

    @Test
    void testCreateFolderAndFileAndRename() throws IOException {
        Path folder = service.createFolder(tempDir, "Projects");
        assertTrue(Files.isDirectory(folder));

        Path file = service.createFile(folder, "notes.txt");
        assertTrue(Files.isRegularFile(file));
        Files.writeString(file, "hello FilePilot");

        Path renamed = service.rename(file, "readme.txt");
        assertFalse(Files.exists(file));
        assertTrue(Files.exists(renamed));
        assertEquals("hello FilePilot", Files.readString(renamed));
    }

    @Test
    void testCopyWithConflictKeepBothAndReplaceAndSkip() throws IOException {
        Path srcDir = service.createFolder(tempDir, "src");
        Path dstDir = service.createFolder(tempDir, "dst");
        Path srcFile = srcDir.resolve("report.txt");
        Files.writeString(srcFile, "new content");
        Path dstFile = dstDir.resolve("report.txt");
        Files.writeString(dstFile, "old content");

        // SKIP
        service.copyItems(List.of(srcFile), dstDir,
                (s, t) -> new ConflictResolution(ConflictAction.SKIP, false),
                (d, t) -> {}, new AtomicBoolean(false));
        assertEquals("old content", Files.readString(dstFile));

        // KEEP_BOTH
        service.copyItems(List.of(srcFile), dstDir,
                (s, t) -> new ConflictResolution(ConflictAction.KEEP_BOTH, false),
                (d, t) -> {}, new AtomicBoolean(false));
        Path copyPath = dstDir.resolve("report - Copy.txt");
        assertTrue(Files.exists(copyPath));
        assertEquals("new content", Files.readString(copyPath));

        // REPLACE
        service.copyItems(List.of(srcFile), dstDir,
                (s, t) -> new ConflictResolution(ConflictAction.REPLACE, false),
                (d, t) -> {}, new AtomicBoolean(false));
        assertEquals("new content", Files.readString(dstFile));
    }

    @Test
    void testMoveDirectoryAndCopyFolderStructure() throws IOException {
        Path tree = service.createFolder(tempDir, "tree");
        Path sub = service.createFolder(tree, "sub");
        Files.writeString(sub.resolve("data.txt"), "payload");

        Path targetStruct = service.createFolder(tempDir, "structOnly");
        int created = service.copyFolderStructure(tree, targetStruct);
        assertEquals(2, created);
        assertTrue(Files.isDirectory(targetStruct.resolve("tree/sub")));
        assertFalse(Files.exists(targetStruct.resolve("tree/sub/data.txt")));

        Path moveDest = service.createFolder(tempDir, "moved");
        service.moveItems(List.of(tree), moveDest,
                (s, t) -> new ConflictResolution(ConflictAction.REPLACE, true),
                (d, t) -> {}, new AtomicBoolean(false));
        assertFalse(Files.exists(tree));
        assertTrue(Files.exists(moveDest.resolve("tree/sub/data.txt")));
    }

    @Test
    void testListDirectorySortingAndHiddenFilter() throws IOException {
        Path dir = service.createFolder(tempDir, "listTest");
        Files.writeString(dir.resolve("b.txt"), "12345");
        Files.writeString(dir.resolve("a.txt"), "1");
        service.createFolder(dir, "zfolder");

        List<FileItem> items = service.listDirectory(dir, true, "", TabState.SortField.NAME, true);
        assertEquals(3, items.size());
        assertEquals("zfolder", items.get(0).getName()); // folders first
        assertEquals("a.txt", items.get(1).getName());
        assertEquals("b.txt", items.get(2).getName());
    }
}
