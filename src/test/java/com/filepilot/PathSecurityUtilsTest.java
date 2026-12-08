package com.filepilot;

import com.filepilot.exceptions.PathTraversalException;
import com.filepilot.utilities.PathSecurityUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PathSecurityUtilsTest {

    @TempDir
    Path tempDir;

    @Test
    void testBlocksZipSlipPathTraversal() {
        assertThrows(PathTraversalException.class,
                () -> PathSecurityUtils.resolveSafeArchiveEntry(tempDir, "../../evil.exe"));
        assertThrows(PathTraversalException.class,
                () -> PathSecurityUtils.resolveSafeArchiveEntry(tempDir, "/etc/passwd"));
        assertThrows(PathTraversalException.class,
                () -> PathSecurityUtils.resolveSafeArchiveEntry(tempDir, "C:\\Windows\\System32\\cmd.exe"));

        Path safe = PathSecurityUtils.resolveSafeArchiveEntry(tempDir, "docs/readme.txt");
        assertTrue(safe.startsWith(tempDir.toAbsolutePath().normalize()));
    }

    @Test
    void testValidatesWindowsFileNames() {
        assertTrue(PathSecurityUtils.isValidFileName("report_2026.pdf"));
        assertFalse(PathSecurityUtils.isValidFileName("CON"));
        assertFalse(PathSecurityUtils.isValidFileName("bad<name>.txt"));
        assertFalse(PathSecurityUtils.isValidFileName("trailing."));
        assertFalse(PathSecurityUtils.isValidFileName("   "));
    }
}
