package com.filepilot.repositories;

import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.FilePilotException;
import com.filepilot.models.RecentLocation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class RecentLocationRepository {

    private final DatabaseManager db;

    public RecentLocationRepository(DatabaseManager db) {
        this.db = db;
    }

    public void recordVisit(String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        String sql = """
                INSERT INTO recent_locations (path, last_visited, visit_count)
                VALUES (?, ?, 1)
                ON CONFLICT(path) DO UPDATE SET
                    last_visited = excluded.last_visited,
                    visit_count = recent_locations.visit_count + 1
                """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, path);
            ps.setString(2, Instant.now().toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to record recent location: " + path, e);
        }
    }

    public List<RecentLocation> findRecent(int limit) {
        String sql = "SELECT id, path, last_visited, visit_count FROM recent_locations ORDER BY last_visited DESC LIMIT ?";
        List<RecentLocation> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new RecentLocation(
                            rs.getLong("id"),
                            rs.getString("path"),
                            Instant.parse(rs.getString("last_visited")),
                            rs.getInt("visit_count")
                    ));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new FilePilotException("Failed to load recent locations", e);
        }
    }

    public void clearAll() {
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement("DELETE FROM recent_locations")) {
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to clear recent locations", e);
        }
    }
}
