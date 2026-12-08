package com.filepilot.repositories;

import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.FilePilotException;
import com.filepilot.models.OperationLogEntry;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class OperationHistoryRepository {

    private final DatabaseManager db;

    public OperationHistoryRepository(DatabaseManager db) {
        this.db = db;
    }

    public void record(String operationType, String sourcePath, String targetPath, String status, String details) {
        String sql = "INSERT INTO operation_history (operation_type, source_path, target_path, status, details, created_at) VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, operationType);
            ps.setString(2, sourcePath);
            ps.setString(3, targetPath);
            ps.setString(4, status);
            ps.setString(5, details);
            ps.setString(6, Instant.now().toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to record operation log", e);
        }
    }

    public List<OperationLogEntry> findRecent(int limit) {
        String sql = "SELECT id, operation_type, source_path, target_path, status, details, created_at FROM operation_history ORDER BY id DESC LIMIT ?";
        List<OperationLogEntry> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new OperationLogEntry(
                            rs.getLong("id"),
                            rs.getString("operation_type"),
                            rs.getString("source_path"),
                            rs.getString("target_path"),
                            rs.getString("status"),
                            rs.getString("details"),
                            Instant.parse(rs.getString("created_at"))
                    ));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new FilePilotException("Failed to load operation history", e);
        }
    }
}
