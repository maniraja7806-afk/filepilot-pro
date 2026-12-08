package com.filepilot.repositories;

import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.FilePilotException;
import com.filepilot.models.SavedComparison;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class SavedComparisonRepository {

    private final DatabaseManager db;

    public SavedComparisonRepository(DatabaseManager db) {
        this.db = db;
    }

    public void save(String name, String leftPath, String rightPath, String mode, String summaryJson) {
        String sql = "INSERT INTO saved_comparisons (name, left_path, right_path, mode, summary_json, created_at) VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, leftPath);
            ps.setString(3, rightPath);
            ps.setString(4, mode);
            ps.setString(5, summaryJson);
            ps.setString(6, Instant.now().toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to save comparison", e);
        }
    }

    public List<SavedComparison> findAll() {
        String sql = "SELECT id, name, left_path, right_path, mode, summary_json, created_at FROM saved_comparisons ORDER BY id DESC";
        List<SavedComparison> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new SavedComparison(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("left_path"),
                        rs.getString("right_path"),
                        rs.getString("mode"),
                        rs.getString("summary_json"),
                        Instant.parse(rs.getString("created_at"))
                ));
            }
            return list;
        } catch (SQLException e) {
            throw new FilePilotException("Failed to load saved comparisons", e);
        }
    }
}
