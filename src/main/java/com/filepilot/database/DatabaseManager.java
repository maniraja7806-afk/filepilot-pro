package com.filepilot.database;

import com.filepilot.exceptions.FilePilotException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Manages the SQLite connection pool/factory and runs versioned database migrations.
 */
public class DatabaseManager {

    private static final Logger LOG = LoggerFactory.getLogger(DatabaseManager.class);

    private final Path dbPath;
    private final String jdbcUrl;

    public DatabaseManager() {
        this(Paths.get(System.getProperty("user.home"), ".filepilot-pro", "filepilot.db"));
    }

    public DatabaseManager(Path dbPath) {
        this.dbPath = dbPath.toAbsolutePath().normalize();
        this.jdbcUrl = "jdbc:sqlite:" + this.dbPath;
        initialize();
    }

    public Path getDbPath() {
        return dbPath;
    }

    public Connection getConnection() throws SQLException {
        Connection conn = DriverManager.getConnection(jdbcUrl);
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON;");
            st.execute("PRAGMA busy_timeout = 5000;");
        }
        return conn;
    }

    private void initialize() {
        try {
            if (dbPath.getParent() != null) {
                Files.createDirectories(dbPath.getParent());
            }
            try (Connection conn = getConnection(); Statement st = conn.createStatement()) {
                st.execute("PRAGMA journal_mode = WAL;");
            }
            runMigrations();
            LOG.info("SQLite database initialized at {}", dbPath);
        } catch (IOException | SQLException e) {
            throw new FilePilotException("Failed to initialize SQLite database at " + dbPath, e);
        }
    }

    private void runMigrations() throws SQLException {
        try (Connection conn = getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (Statement st = conn.createStatement()) {
                    st.execute("""
                        CREATE TABLE IF NOT EXISTS schema_migrations (
                            version INTEGER PRIMARY KEY,
                            description TEXT NOT NULL,
                            applied_at TEXT NOT NULL
                        );
                        """);
                }

                Map<Integer, Migration> migrations = buildMigrations();
                for (Map.Entry<Integer, Migration> entry : migrations.entrySet()) {
                    int version = entry.getKey();
                    if (!isMigrationApplied(conn, version)) {
                        Migration m = entry.getValue();
                        LOG.info("Applying database migration v{}: {}", version, m.description());
                        try (Statement st = conn.createStatement()) {
                            for (String sql : m.statements()) {
                                st.execute(sql);
                            }
                        }
                        try (PreparedStatement ps = conn.prepareStatement(
                                "INSERT INTO schema_migrations (version, description, applied_at) VALUES (?, ?, ?)")) {
                            ps.setInt(1, version);
                            ps.setString(2, m.description());
                            ps.setString(3, Instant.now().toString());
                            ps.executeUpdate();
                        }
                    }
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    private boolean isMigrationApplied(Connection conn, int version) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM schema_migrations WHERE version = ?")) {
            ps.setInt(1, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private Map<Integer, Migration> buildMigrations() {
        Map<Integer, Migration> migrations = new LinkedHashMap<>();

        migrations.put(1, new Migration("Create core application tables", new String[]{
                """
                CREATE TABLE IF NOT EXISTS application_settings (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );
                """,
                """
                CREATE TABLE IF NOT EXISTS recent_locations (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    path TEXT NOT NULL UNIQUE,
                    last_visited TEXT NOT NULL,
                    visit_count INTEGER NOT NULL DEFAULT 1
                );
                """,
                """
                CREATE TABLE IF NOT EXISTS bookmarks (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    path TEXT NOT NULL UNIQUE,
                    category TEXT NOT NULL DEFAULT 'Favorites',
                    sort_order INTEGER NOT NULL DEFAULT 0,
                    created_at TEXT NOT NULL
                );
                """,
                """
                CREATE TABLE IF NOT EXISTS saved_searches (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE,
                    filter_json TEXT NOT NULL,
                    created_at TEXT NOT NULL
                );
                """,
                """
                CREATE TABLE IF NOT EXISTS automation_rules (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    enabled INTEGER NOT NULL DEFAULT 1,
                    watch_path TEXT NOT NULL,
                    rule_json TEXT NOT NULL,
                    schedule_minutes INTEGER NOT NULL DEFAULT 0,
                    last_run TEXT,
                    created_at TEXT NOT NULL
                );
                """,
                """
                CREATE TABLE IF NOT EXISTS automation_history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    rule_id INTEGER,
                    rule_name TEXT NOT NULL,
                    action_summary TEXT NOT NULL,
                    undo_json TEXT,
                    status TEXT NOT NULL,
                    error_message TEXT,
                    executed_at TEXT NOT NULL,
                    FOREIGN KEY (rule_id) REFERENCES automation_rules(id) ON DELETE SET NULL
                );
                """,
                """
                CREATE TABLE IF NOT EXISTS operation_history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    operation_type TEXT NOT NULL,
                    source_path TEXT,
                    target_path TEXT,
                    status TEXT NOT NULL,
                    details TEXT,
                    created_at TEXT NOT NULL
                );
                """,
                """
                CREATE TABLE IF NOT EXISTS recent_tabs (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    pane_side TEXT NOT NULL,
                    title TEXT NOT NULL,
                    path TEXT NOT NULL,
                    tab_order INTEGER NOT NULL DEFAULT 0,
                    is_active INTEGER NOT NULL DEFAULT 0,
                    closed_at TEXT
                );
                """,
                """
                CREATE TABLE IF NOT EXISTS file_tags (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    file_path TEXT NOT NULL,
                    tag TEXT NOT NULL,
                    color TEXT NOT NULL DEFAULT '#3B82F6',
                    created_at TEXT NOT NULL,
                    UNIQUE(file_path, tag)
                );
                """,
                """
                CREATE TABLE IF NOT EXISTS saved_comparisons (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    left_path TEXT NOT NULL,
                    right_path TEXT NOT NULL,
                    mode TEXT NOT NULL,
                    summary_json TEXT NOT NULL,
                    created_at TEXT NOT NULL
                );
                """
        }));

        migrations.put(2, new Migration("Add indexes for history, tags, and tabs", new String[]{
                "CREATE INDEX IF NOT EXISTS idx_recent_locations_visited ON recent_locations(last_visited DESC);",
                "CREATE INDEX IF NOT EXISTS idx_operation_history_created ON operation_history(created_at DESC);",
                "CREATE INDEX IF NOT EXISTS idx_file_tags_path ON file_tags(file_path);",
                "CREATE INDEX IF NOT EXISTS idx_recent_tabs_pane ON recent_tabs(pane_side, closed_at);"
        }));

        return migrations;
    }

    private record Migration(String description, String[] statements) {
    }
}
