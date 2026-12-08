package com.filepilot;

import com.filepilot.services.search.SearchEngineService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class SearchEngineServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testSearchByExtensionSizeContentAndEmptyFolder() throws IOException {
        Path docs = Files.createDirectory(tempDir.resolve("docs"));
        Path emptyDir = Files.createDirectory(tempDir.resolve("emptySub"));
        Path txt = Files.writeString(docs.resolve("invoice_2026.txt"), "Total amount due: $450\nThank you");
        Files.writeString(docs.resolve("small.log"), "ok");

        SearchEngineService engine = new SearchEngineService();

        // Search by extension + content
        SearchEngineService.SearchCriteria c1 = new SearchEngineService.SearchCriteria();
        c1.setRoots(List.of(tempDir));
        c1.setExtensionsCsv("txt");
        c1.setContentQuery("450");
        var r1 = engine.search(c1, new AtomicBoolean(false), null, null);
        assertEquals(1, r1.size());
        assertEquals(txt.getFileName().toString(), r1.get(0).item().getName());
        assertEquals(1, r1.get(0).matchedLineNumber());

        // Search empty folders
        SearchEngineService.SearchCriteria c2 = new SearchEngineService.SearchCriteria();
        c2.setRoots(List.of(tempDir));
        c2.setTypeFilter(SearchEngineService.FileTypeFilter.EMPTY_FOLDERS);
        var r2 = engine.search(c2, new AtomicBoolean(false), null, null);
        assertEquals(1, r2.size());
        assertEquals(emptyDir.getFileName().toString(), r2.get(0).item().getName());

        // Search larger than 10 bytes
        SearchEngineService.SearchCriteria c3 = new SearchEngineService.SearchCriteria();
        c3.setRoots(List.of(tempDir));
        c3.setMinSizeBytes(10L);
        var r3 = engine.search(c3, new AtomicBoolean(false), null, null);
        assertEquals(1, r3.size());
    }
}
