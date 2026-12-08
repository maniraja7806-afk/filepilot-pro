# FilePilot Pro — Advanced Windows File Manager

**FilePilot Pro** is a native Windows desktop file manager engineered with **Java 21 LTS** and **JavaFX 21**, designed as a fast, safe, dual-pane alternative to standard Windows File Explorer.

Repository: `https://github.com/maniraja7806-afk/filepilot-pro.git`

---

## Key Features

- **Modern Dark & Light UI**: High-DPI scalable vector icons, customizable accent colors, font sizes, Details / List / Small Icons / Large Icons / Thumbnail views, and live right-panel metadata & preview.
- **Dual-Pane File Browser**: Independent left and right file panels with cross-pane copy/move, drag-and-drop, pane swapping, toggleable single/dual mode, synchronized browsing, and folder comparison.
- **Tabbed Browsing**: Multi-tab panes with create, close, duplicate, rename, drag-to-reorder, reopen recently closed tab, independent back/forward history per tab, and SQLite tab session persistence across restarts.
- **Safe Real Filesystem Operations**: Copy, move, rename, duplicate, folder-structure-only copy, conflict resolution dialog (*Replace*, *Skip*, *Keep Both*, *Compare SHA-256*, *Cancel*), progress tracking, and cancellation.
- **Windows Recycle Bin Integration**: Safe deletion via Windows `Shell32.SHFileOperation` (`FOF_ALLOWUNDO`), Recycle Bin item inspection, item restore, and confirmed empty operation.
- **Advanced Search Engine**: Explicit user-scoped multi-folder/drive search by filename, wildcard/regex, extension, file type, size range, creation/modification dates, hidden files, empty folders, and UTF-8 text content with saved search profiles.
- **Batch File Renaming**: Live preview with prefix, suffix, find/replace, regex, case conversion, sequential numbering, date/EXIF metadata tokens (`{camera}`, `{exifdate}`, `{date}`, `{num}`), duplicate output collision detection, and full undo.
- **Duplicate File Finder**: Detection by filename, file size, SHA-256 hash, or exact byte-for-byte verification; smart selection helpers (*Select Older Copies*, *Select in Folder*), recoverable space metrics, CSV report export, and confirmed Recycle Bin deletion.
- **Storage Usage Analyzer**: Interactive clickable Treemap, Pie Chart, Bar Chart, Folder Hierarchy tree, Largest Files/Folders, Extension stats, Empty Folders, Old (>180 days) & Recent (<=7 days) files.
- **Archive Manager**: Create, inspect, extract (all or selected), and verify integrity for `ZIP`, `TAR`, `TAR.GZ`, `GZIP`, `BZIP2`, and `7Z`; AES-256 password-protected ZIP support and entry add/remove/rename via Zip4j; strict Zip-Slip path traversal protection.
- **Integrated File Preview**: Safe non-executing preview for Images (zoom/rotate/EXIF), Text/JSON/XML/CSV/Markdown/Code (syntax-styled), PDFs (page-by-page rendering via PDFBox), and Audio/Video playback via JavaFX Media.
- **File & Folder Comparison**: Side-by-side color-coded text diff and folder comparison (size + SHA-256) with CSV report export.
- **Rule-Based Automation Engine**: Extension routing, age-based archiving, extension auto-organization, and pattern renaming with explicit folder authorization, dry-run preview, scheduling, history logs, and undo.
- **Security Vault & Utilities**: AES-256-GCM + PBKDF2 local vault (never stores plaintext passwords), SHA-256/512/MD5/SHA-1 calculator & verifier, magic-byte format inspector, real `ImageIO` image converter, file splitter/merger, size converter, and optional multi-pass secure deletion.
- **Network & Cloud Provider Architecture**: UNC network share manager, mapped drive detection via OSHI, local cloud sync folder detection (OneDrive, Google Drive, Dropbox), and official OAuth2 client configuration.

---

## Architecture

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the full layered design.

- **Presentation**: JavaFX 21 + FXML + CSS (`com.filepilot.controllers`)
- **Background Workers**: `TaskManager` (`com.filepilot.workers`)
- **Services**: NIO filesystem, search, batch rename, archive, duplicate, storage, preview, comparison, automation, security, utilities (`com.filepilot.services.*`)
- **Persistence**: SQLite + JDBC + versioned migrations (`com.filepilot.database`, `com.filepilot.repositories`)

---

## Technology Stack

| Component | Technology |
|---|---|
| Language & Runtime | Java 21 LTS (Eclipse Temurin) |
| Desktop UI | JavaFX 21 (Controls, FXML, Media, Swing) |
| Build & Packaging | Apache Maven 3.9 + `jpackage` |
| Database | SQLite (`sqlite-jdbc`) via JDBC |
| Archives | Apache Commons Compress + XZ + Zip4j |
| System / Drives | OSHI (`oshi-core`) + JNA Platform (`Shell32`) |
| PDF & Metadata | Apache PDFBox 3 + `metadata-extractor` |
| JSON & Config | Jackson Databind + JSR-310 |
| Logging & Testing | SLF4J + Logback + JUnit 5 |

---

## Project Structure

```text
FilePilot-Pro/
├── pom.xml
├── README.md
├── DEVELOPMENT_STATUS.md
├── LICENSE
├── .gitignore
├── docs/
│   └── ARCHITECTURE.md
├── scripts/
│   ├── run-dev.ps1
│   └── build-installer.ps1
└── src/
    ├── main/
    │   ├── java/com/filepilot/
    │   │   ├── App.java
    │   │   ├── AppLauncher.java
    │   │   ├── config/
    │   │   ├── controllers/
    │   │   ├── database/
    │   │   ├── exceptions/
    │   │   ├── models/
    │   │   ├── repositories/
    │   │   ├── services/
    │   │   ├── utilities/
    │   │   └── workers/
    │   └── resources/
    │       ├── css/
    │       ├── fxml/
    │       ├── icons/
    │       ├── configuration/
    │       └── logback.xml
    └── test/java/com/filepilot/
```

---

## Setup & Running

### 1. Prerequisites
- **Java 21 LTS** (e.g., Eclipse Temurin JDK 21) with `JAVA_HOME` configured
- **Apache Maven 3.9+**
- **WiX Toolset 3.x** (optional, required by `jpackage` to build `.exe` / `.msi` installers; `.NET Framework 3.5` may be needed for WiX 3.x `candle.exe`/`light.exe`)

### 2. Clone the Repository
```powershell
git clone https://github.com/maniraja7806-afk/filepilot-pro.git
cd filepilot-pro
```

### 3. Run in Development Mode
```powershell
mvn javafx:run
```
Or run the helper script:
```powershell
.\scripts\run-dev.ps1
```

### 4. Run Automated Tests
```powershell
mvn test
```

### 5. Build Windows Package & Installer
```powershell
.\scripts\build-installer.ps1
```
Outputs are created in `target\dist\`:
- `target\dist\FilePilotPro\FilePilotPro.exe` (self-contained portable Windows application image)
- `target\dist\FilePilotPro-1.0.0.exe` (Windows executable installer when WiX Toolset 3.x is available)

---

## Keyboard Shortcuts

All shortcuts can be customized in **Settings -> Keyboard Shortcuts**:

| Action | Default Shortcut |
|---|---|
| Copy | `Ctrl+C` |
| Cut | `Ctrl+X` |
| Paste | `Ctrl+V` |
| Select All | `Ctrl+A` |
| Rename | `F2` |
| Move to Recycle Bin | `Delete` |
| Permanent Delete | `Shift+Delete` |
| New Tab | `Ctrl+N` |
| Close Tab | `Ctrl+W` |
| Reopen Closed Tab | `Ctrl+Shift+T` |
| Search | `Ctrl+F` |
| Back / Forward | `Alt+Left` / `Alt+Right` |
| Refresh | `F5` |
| Duplicate | `Ctrl+D` |
| New Folder | `Ctrl+Shift+N` |
| Switch Pane Focus | `Tab` |

---

## SQLite Database Schema

Stored locally at `%USERPROFILE%\.filepilot-pro\filepilot.db` and managed with versioned migrations in `DatabaseManager`:

- `application_settings` — Theme, accent color, font/icon size, behavior, shortcuts, vault verifier
- `recent_locations` — Visited directory history and visit frequency
- `bookmarks` — User favorites and pinned locations
- `saved_searches` — Reusable advanced search filters (JSON)
- `automation_rules` — Rule definitions, watch paths, and schedules
- `automation_history` — Automation execution logs, errors, and undo payloads
- `operation_history` — Audit log of copy, move, rename, recycle, and delete operations
- `recent_tabs` — Open tab session state and recently closed tabs per pane
- `file_tags` — Custom colored file tags
- `saved_comparisons` — Saved folder/file comparison summaries

---

## Supported Archive Formats

| Format | Create | Inspect | Extract | Password Protection | Edit Entries |
|---|---|---|---|---|---|
| ZIP (`.zip`) | Yes | Yes | Yes | Yes (AES-256 via Zip4j) | Add / Remove / Rename |
| TAR (`.tar`) | Yes | Yes | Yes | N/A | No |
| TAR.GZ (`.tar.gz`, `.tgz`) | Yes | Yes | Yes | N/A | No |
| GZIP (`.gz`) | Yes (single file) | Yes | Yes | N/A | No |
| BZIP2 (`.bz2`) | Yes (single file) | Yes | Yes | N/A | No |
| 7Z (`.7z`) | Yes | Yes | Yes | No | No |

All archive extractions validate entry paths through `PathSecurityUtils.resolveSafeArchiveEntry()` to block Zip-Slip path traversal attacks.

---

## Storage Analysis & Utilities

- **Storage Analyzer**: Recursive folder/drive sizing with clickable Treemap, Pie Chart, Bar Chart, Folder Hierarchy tree, Largest Files, Extension statistics, Empty Folders, Old Files (>180 days), and Recent Files (<=7 days).
- **Advanced Utilities Suite**: MD5/SHA-1/SHA-256/SHA-512 calculator and verifier, magic-byte file extension inspector, real `ImageIO` image format conversion (`PNG`, `JPG`, `BMP`, `GIF`), EXIF metadata viewer, binary/decimal file size converter, lossless file splitter & merger, and optional multi-pass secure deletion.

---

## Automation Examples

1. **Move Downloads PNGs to Pictures**: Watch `Downloads`, rule `Move matching extensions to folder`, extensions `png`, target `Pictures`.
2. **Archive Old Documents**: Watch `Documents`, rule `Move files older than N days to folder`, `90` days, target `Documents\Archive`.
3. **Auto-Organize by Extension**: Watch a staging folder, rule `Organize all files into extension subfolders`.

All automation watch folders require explicit user authorization before preview or execution.

---

## Security & Privacy

- Encryption uses **AES-256-GCM** with random 12-byte IVs and **PBKDF2WithHmacSHA256** (150,000 iterations, random 16-byte salt).
- Master vault passwords are verified via salted PBKDF2 digests and are **never** stored in plain text.
- Destructive operations require explicit confirmation and default to the Windows Recycle Bin.
- All user data (settings, bookmarks, history, logs) is stored locally under `%USERPROFILE%\.filepilot-pro\`.

---

## Troubleshooting & Known Limitations

- **Media Preview Codecs**: JavaFX Media natively supports MP3, WAV, AAC/M4A, and H.264 MP4; proprietary codecs (e.g., MKV/HEVC/FLAC) display a graceful fallback message.
- **Recycle Bin Restore**: Windows Shell COM `Restore` verb works on standard NTFS Recycle Bin items; if Windows restricts programmatic verb execution for a specific item, use the *Open in Windows Explorer* button.
- **Cloud Providers**: Google Drive, OneDrive, and Dropbox integrations detect local desktop sync folders automatically and provide OAuth2 Client ID configuration, but full remote cloud browsing requires registering official OAuth2 app credentials and completing browser sign-in.
- **Windows Application Control**: On systems enforcing strict code-signing policies, unsigned `jpackage` `.exe` executables must be signed with a trusted certificate or launched via `scripts\run-dev.ps1`.
- **WiX 3.x `.exe` Installer Packaging**: `jpackage --type exe` requires WiX Toolset 3.x (`candle.exe` and `light.exe`), which relies on `.NET Framework 3.5` on Windows 10/11 unless configured for .NET 4.x.
- **SSD Secure Delete**: Software multi-pass overwrites cannot guarantee physical block erasure on wear-leveled SSDs/NVMe drives; use the AES-256 Vault or BitLocker for sensitive data.

---

## Roadmap

- Full OAuth2 PKCE local loopback server for direct remote Google Drive / OneDrive / Dropbox folder browsing.
- Built-in syntax-highlighted code editor mode and hex viewer tab.
- Scheduled automated duplicate reports.

## Contributing & License

Contributions via pull requests are welcome. Licensed under the [MIT License](LICENSE).
