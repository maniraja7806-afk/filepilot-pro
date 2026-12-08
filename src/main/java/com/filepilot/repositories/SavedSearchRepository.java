package com.filepilot.repositories;

import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.FilePilotException;
import com.filepilot.models.SavedSearch;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class SavedSearchRepository {

    private final DatabaseManager db;

    public SavedSearchRepository(DatabaseManager db) {
        this.db = db;
    }

    public void save(String name, String filterJson) {
        String sql = """
                INSERT INTO saved_searches (name, filter_json, created_at)
                VALUES (?, ?, ?)
                ON CONFLICT(name) DO UPDATE SET filter_json = excluded.filter_json
                """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, filterJson);
            ps.setString(3, Instant.now().toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to save search: " + name, e);
        }
    }

    public List<SavedSearch> findAll() {
        String sql = "SELECT id, name, filter_json, created_at FROM saved_searches ORDER BY name ASC";
        List<SavedSearch> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new SavedSearch(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("filter_json"),
                        Instant.parse(rs.getString("created_at"))
                ));
            }
            return list;
        } catch (SQLException e) {
            throw new FilePilotException("Failed to list saved searches", e);
        }
    }

    public void delete(long id) {
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement("DELETE FROM saved_searches WHERE id = ?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to delete saved search: " + id, e);
        }
    }
}
