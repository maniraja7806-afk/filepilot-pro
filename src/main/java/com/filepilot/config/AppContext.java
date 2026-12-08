package com.filepilot.config;

import com.filepilot.database.DatabaseManager;
import com.filepilot.repositories.AutomationRepository;
import com.filepilot.repositories.BookmarkRepository;
import com.filepilot.repositories.FileTagRepository;
import com.filepilot.repositories.OperationHistoryRepository;
import com.filepilot.repositories.RecentLocationRepository;
import com.filepilot.repositories.RecentTabRepository;
import com.filepilot.repositories.SavedComparisonRepository;
import com.filepilot.repositories.SavedSearchRepository;
import com.filepilot.repositories.SettingsRepository;
import com.filepilot.services.automation.AutomationEngineService;
import com.filepilot.services.filesystem.ClipboardService;
import com.filepilot.services.filesystem.FileOperationsService;
import com.filepilot.services.filesystem.LocalLocationProvider;
import com.filepilot.services.filesystem.RecycleBinService;
import com.filepilot.workers.TaskManager;

import java.nio.file.Path;

/**
 * Application-wide service registry wiring database repositories, config, and core services.
 */
public class AppContext {

    private final DatabaseManager databaseManager;
    private final SettingsRepository settingsRepository;
    private final BookmarkRepository bookmarkRepository;
    private final RecentLocationRepository recentLocationRepository;
    private final RecentTabRepository recentTabRepository;
    private final OperationHistoryRepository operationHistoryRepository;
    private final SavedSearchRepository savedSearchRepository;
    private final AutomationRepository automationRepository;
    private final FileTagRepository fileTagRepository;
    private final SavedComparisonRepository savedComparisonRepository;

    private final AppConfig appConfig;
    private final ShortcutManager shortcutManager;
    private final TaskManager taskManager;
    private final LocalLocationProvider localLocationProvider;
    private final RecycleBinService recycleBinService;
    private final FileOperationsService fileOperationsService;
    private final ClipboardService clipboardService;
    private final AutomationEngineService automationEngineService;

    public AppContext() {
        this(new DatabaseManager());
    }

    public AppContext(Path customDbPath) {
        this(new DatabaseManager(customDbPath));
    }

    public AppContext(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.settingsRepository = new SettingsRepository(databaseManager);
        this.bookmarkRepository = new BookmarkRepository(databaseManager);
        this.recentLocationRepository = new RecentLocationRepository(databaseManager);
        this.recentTabRepository = new RecentTabRepository(databaseManager);
        this.operationHistoryRepository = new OperationHistoryRepository(databaseManager);
        this.savedSearchRepository = new SavedSearchRepository(databaseManager);
        this.automationRepository = new AutomationRepository(databaseManager);
        this.fileTagRepository = new FileTagRepository(databaseManager);
        this.savedComparisonRepository = new SavedComparisonRepository(databaseManager);

        this.appConfig = new AppConfig(settingsRepository);
        this.shortcutManager = new ShortcutManager(settingsRepository);
        this.taskManager = new TaskManager();
        this.localLocationProvider = new LocalLocationProvider();
        this.recycleBinService = new RecycleBinService();
        this.fileOperationsService = new FileOperationsService(operationHistoryRepository, recycleBinService);
        this.clipboardService = new ClipboardService();
        this.automationEngineService = new AutomationEngineService(automationRepository, appConfig);
        this.automationEngineService.startScheduler();
    }

    public DatabaseManager getDatabaseManager() { return databaseManager; }
    public SettingsRepository getSettingsRepository() { return settingsRepository; }
    public BookmarkRepository getBookmarkRepository() { return bookmarkRepository; }
    public RecentLocationRepository getRecentLocationRepository() { return recentLocationRepository; }
    public RecentTabRepository getRecentTabRepository() { return recentTabRepository; }
    public OperationHistoryRepository getOperationHistoryRepository() { return operationHistoryRepository; }
    public SavedSearchRepository getSavedSearchRepository() { return savedSearchRepository; }
    public AutomationRepository getAutomationRepository() { return automationRepository; }
    public FileTagRepository getFileTagRepository() { return fileTagRepository; }
    public SavedComparisonRepository getSavedComparisonRepository() { return savedComparisonRepository; }
    public AppConfig getAppConfig() { return appConfig; }
    public ShortcutManager getShortcutManager() { return shortcutManager; }
    public TaskManager getTaskManager() { return taskManager; }
    public LocalLocationProvider getLocalLocationProvider() { return localLocationProvider; }
    public RecycleBinService getRecycleBinService() { return recycleBinService; }
    public FileOperationsService getFileOperationsService() { return fileOperationsService; }
    public ClipboardService getClipboardService() { return clipboardService; }
    public AutomationEngineService getAutomationEngineService() { return automationEngineService; }

    public void shutdown() {
        automationEngineService.stopScheduler();
        taskManager.shutdown();
    }
}
