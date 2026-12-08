package com.filepilot.repositories;

import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.FilePilotException;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

public class SettingsRepository {

    private final DatabaseManager db;

    public SettingsRepository(DatabaseManager db) {
        this.db = db;
    }

    public Optional<String> get(String key) {
        String sql = "SELECT value FROM application_settings WHERE key = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.ofNullable(rs.getString("value")) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new FilePilotException("Failed to read setting: " + key, e);
        }
    }

    public void set(String key, String value) {
        String sql = """
                INSERT INTO application_settings (key, value, updated_at)
                VALUES (?, ?, ?)
                ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at
                """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, key);
            ps.setString(2, value == null ? "" : value);
            ps.setString(3, Instant.now().toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to save setting: " + key, e);
        }
    }

    public Map<String, String> getAll() {
        String sql = "SELECT key, value FROM application_settings ORDER BY key";
        Map<String, String> map = new LinkedHashMap<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                map.put(rs.getString("key"), rs.getString("value"));
            }
            return map;
        } catch (SQLException e) {
            throw new FilePilotException("Failed to load settings", e);
        }
    }
}
