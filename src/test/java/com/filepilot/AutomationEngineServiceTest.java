package com.filepilot;

import com.filepilot.config.AppConfig;
import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.FilePilotException;
import com.filepilot.models.AutomationRule;
import com.filepilot.repositories.AutomationRepository;
import com.filepilot.repositories.SettingsRepository;
import com.filepilot.services.automation.AutomationEngineService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AutomationEngineServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void testAutomationRequiresAuthorizationExecutesSafelyAndSupportsUndo() throws IOException {
        Path downloads = Files.createDirectory(tempDir.resolve("Downloads"));
        Path pictures = Files.createDirectory(tempDir.resolve("Pictures"));
        Path pngFile = Files.writeString(downloads.resolve("pic.png"), "png-bytes");
        Path txtFile = Files.writeString(downloads.resolve("keep.txt"), "txt-bytes");

        DatabaseManager db = new DatabaseManager(tempDir.resolve("auto.db"));
        AppConfig cfg = new AppConfig(new SettingsRepository(db));
        AutomationRepository repo = new AutomationRepository(db);
        AutomationEngineService engine = new AutomationEngineService(repo, cfg);

        AutomationEngineService.RuleDefinition def = new AutomationEngineService.RuleDefinition();
        def.setType(AutomationEngineService.RuleType.MOVE_BY_EXTENSION);
        def.setExtensionsCsv("png");
        def.setDestinationFolder(pictures.toString());

        long id = repo.insertRule("Move PNGs", true, downloads.toString(),
                AutomationEngineService.serializeDefinition(def), 0);
        AutomationRule rule = repo.findAllRules().stream().filter(r -> r.id() == id).findFirst().orElseThrow();

        // Must block unauthorized watch folder
        assertThrows(FilePilotException.class, () -> engine.previewRule(rule));

        // Authorize watch folder and execute
        cfg.addAuthorizedAutomationFolder(downloads);
        var planned = engine.previewRule(rule);
        assertEquals(1, planned.size());

        int moved = engine.executeRule(rule);
        assertEquals(1, moved);
        assertFalse(Files.exists(pngFile));
        assertTrue(Files.exists(pictures.resolve("pic.png")));
        assertTrue(Files.exists(txtFile));

        // Undo via recorded history
        var history = repo.findHistory(5);
        assertEquals(1, history.size());
        int restored = engine.undoHistoryEntry(history.get(0));
        assertEquals(1, restored);
        assertTrue(Files.exists(pngFile));
        assertFalse(Files.exists(pictures.resolve("pic.png")));
    }
}
