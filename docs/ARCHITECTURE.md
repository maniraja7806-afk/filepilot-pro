# FilePilot Pro — Technical Architecture

## Layered Design

1. **Presentation Layer (`com.filepilot.controllers`, `fxml/`, `css/`)**:
   - JavaFX 21 FXML views (`MainWindow.fxml`, `FilePane.fxml`) paired with `MainController`, `FilePaneController`, `FilePreviewPane`, and specialized tool dialogs.
   - Theme switching (`ThemeManager`) via CSS tokens in `base.css`, `dark-theme.css`, and `light-theme.css`.
   - Customizable keyboard shortcuts via `ShortcutManager`.

2. **Concurrency & Worker Layer (`com.filepilot.workers`)**:
   - `TaskManager` manages background `ExecutorService` threads and exposes active progress & cancellation properties to the bottom status bar without blocking the JavaFX Application Thread.

3. **Domain & Business Services (`com.filepilot.services.*`)**:
   - `filesystem`: `FileOperationsService` (NIO copy/move/delete/rename/conflict handling), `RecycleBinService` (JNA `Shell32.SHFileOperation` + Shell COM bridge), `LocalLocationProvider` (OSHI + `FileSystemView`), `CloudProviderService`, `ClipboardService`.
   - `search`: `SearchEngineService` (streaming `Files.walkFileTree` with metadata and text content search).
   - `rename`: `BatchRenameService` (preview, duplicate detection, two-phase atomic swap rename, EXIF/date tokens, undo).
   - `archive`: `ArchiveService` (Commons Compress + XZ + Zip4j, path traversal protection).
   - `duplicate`: `DuplicateFinderService` (name, size, SHA-256, byte-for-byte comparison).
   - `storage`: `StorageAnalyzerService` (recursive folder sizing, largest files/folders, extension/category stats).
   - `preview`: `FilePreviewService` (images, syntax-styled text, PDFBox rendering, JavaFX Media, EXIF metadata).
   - `comparison`: `FileComparisonService` (LCS text diff and folder comparison).
   - `automation`: `AutomationEngineService` (authorized folder checks, dry-run preview, scheduler, history, undo).
   - `security`: `VaultService` (AES-256-GCM + PBKDF2WithHmacSHA256), `HashService`, `SecureDeleteService`.
   - `utilities`: `AdvancedUtilitiesService` (magic-byte format inspection, ImageIO transcoding, split/merge).

4. **Persistence Layer (`com.filepilot.database`, `com.filepilot.repositories`)**:
   - SQLite via JDBC (`DatabaseManager` with WAL mode and versioned `schema_migrations`).
   - Ten dedicated tables: `application_settings`, `recent_locations`, `bookmarks`, `saved_searches`, `automation_rules`, `automation_history`, `operation_history`, `recent_tabs`, `file_tags`, `saved_comparisons`.
