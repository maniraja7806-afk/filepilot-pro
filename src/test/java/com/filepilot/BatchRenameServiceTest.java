package com.filepilot;

import com.filepilot.services.rename.BatchRenameService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BatchRenameServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testBatchRenamePreviewExecuteUndoAndDuplicateDetection() throws IOException {
        Path f1 = Files.writeString(tempDir.resolve("IMG_001.jpg"), "a");
        Path f2 = Files.writeString(tempDir.resolve("IMG_002.jpg"), "b");

        BatchRenameService svc = new BatchRenameService();
        BatchRenameService.RenameOptions opts = new BatchRenameService.RenameOptions();
        opts.setFindText("IMG_");
        opts.setReplaceText("Vacation_");

        var previews = svc.preview(List.of(f1, f2), opts);
        assertEquals("Vacation_001.jpg", previews.get(0).proposedName());
        assertEquals("Vacation_002.jpg", previews.get(1).proposedName());
        assertTrue(previews.stream().allMatch(BatchRenameService.RenamePreviewItem::valid));

        var records = svc.execute(previews);
        assertTrue(Files.exists(tempDir.resolve("Vacation_001.jpg")));
        assertTrue(Files.exists(tempDir.resolve("Vacation_002.jpg")));

        svc.undo(records);
        assertTrue(Files.exists(f1));
        assertTrue(Files.exists(f2));

        // Duplicate collision detection
        BatchRenameService.RenameOptions dupOpts = new BatchRenameService.RenameOptions();
        dupOpts.setPatternOverride("SameName");
        var dupPreview = svc.preview(List.of(f1, f2), dupOpts);
        assertFalse(dupPreview.get(0).valid());
        assertEquals("DUPLICATE OUTPUT", dupPreview.get(0).status());
    }
}
