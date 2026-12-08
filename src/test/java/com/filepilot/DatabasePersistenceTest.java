package com.filepilot;

import com.filepilot.config.AppConfig;
import com.filepilot.config.ShortcutManager;
import com.filepilot.database.DatabaseManager;
import com.filepilot.repositories.BookmarkRepository;
import com.filepilot.repositories.FileTagRepository;
import com.filepilot.repositories.RecentLocationRepository;
import com.filepilot.repositories.RecentTabRepository;
import com.filepilot.repositories.SavedSearchRepository;
import com.filepilot.repositories.SettingsRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DatabasePersistenceTest {

    @TempDir
    Path tempDir;

    @Test
    void testSettingsBookmarksTabsTagsAndShortcutsPersistence() {
        Path dbFile = tempDir.resolve("filepilot-test.db");
        DatabaseManager db = new DatabaseManager(dbFile);

        SettingsRepository settingsRepo = new SettingsRepository(db);
        AppConfig cfg = new AppConfig(settingsRepo);
        cfg.setTheme(AppConfig.ThemeMode.LIGHT);
        cfg.setAccentColor("#10B981");
        cfg.setFontSize(15);
        cfg.setShowHiddenFiles(true);

        ShortcutManager sm = new ShortcutManager(settingsRepo);
        sm.setBinding(ShortcutManager.Action.SEARCH, "Ctrl+Shift+F");

        BookmarkRepository bmRepo = new BookmarkRepository(db);
        bmRepo.addOrUpdate("Work", "C:\\Work", "Favorites");

        RecentLocationRepository recentRepo = new RecentLocationRepository(db);
        recentRepo.recordVisit("C:\\Work");
        recentRepo.recordVisit("C:\\Work");

        RecentTabRepository tabRepo = new RecentTabRepository(db);
        tabRepo.replaceOpenTabs("LEFT", List.of(
                new RecentTabRepository.SavedTabRecord(0, "LEFT", "Work", "C:\\Work", 0, true, null)
        ));

        FileTagRepository tagRepo = new FileTagRepository(db);
        tagRepo.addTag("C:\\Work\\plan.pdf", "Priority", "#EF4444");

        SavedSearchRepository searchRepo = new SavedSearchRepository(db);
        searchRepo.save("Large PDFs", "{\"extension\":\"pdf\"}");

        // Re-open database to verify persistence
        DatabaseManager db2 = new DatabaseManager(dbFile);
        AppConfig cfg2 = new AppConfig(new SettingsRepository(db2));
        assertEquals(AppConfig.ThemeMode.LIGHT, cfg2.getTheme());
        assertEquals("#10B981", cfg2.getAccentColor());
        assertEquals(15, cfg2.getFontSize());
        assertTrue(cfg2.isShowHiddenFiles());

        ShortcutManager sm2 = new ShortcutManager(new SettingsRepository(db2));
        assertEquals("Ctrl+Shift+F", sm2.getBinding(ShortcutManager.Action.SEARCH));

        assertEquals(1, new BookmarkRepository(db2).findAll().size());
        assertEquals(2, new RecentLocationRepository(db2).findRecent(5).get(0).visitCount());
        assertEquals(1, new RecentTabRepository(db2).getOpenTabs("LEFT").size());
        assertEquals("Priority", new FileTagRepository(db2).findByFile("C:\\Work\\plan.pdf").get(0).tag());
        assertEquals(1, new SavedSearchRepository(db2).findAll().size());
    }
}
