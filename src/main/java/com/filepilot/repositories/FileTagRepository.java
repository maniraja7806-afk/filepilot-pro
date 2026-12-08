package com.filepilot.repositories;

import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.FilePilotException;
import com.filepilot.models.FileTag;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class FileTagRepository {

    private final DatabaseManager db;

    public FileTagRepository(DatabaseManager db) {
        this.db = db;
    }

    public void addTag(String filePath, String tag, String color) {
        String sql = """
                INSERT INTO file_tags (file_path, tag, color, created_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(file_path, tag) DO UPDATE SET color = excluded.color
                """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, filePath);
            ps.setString(2, tag.trim());
            ps.setString(3, color == null || color.isBlank() ? "#3B82F6" : color);
            ps.setString(4, Instant.now().toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to add file tag", e);
        }
    }

    public void removeTag(String filePath, String tag) {
        String sql = "DELETE FROM file_tags WHERE file_path = ? AND tag = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, filePath);
            ps.setString(2, tag);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to remove file tag", e);
        }
    }

    public List<FileTag> findByFile(String filePath) {
        String sql = "SELECT id, file_path, tag, color, created_at FROM file_tags WHERE file_path = ? ORDER BY tag ASC";
        List<FileTag> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, filePath);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new FileTag(
                            rs.getLong("id"),
                            rs.getString("file_path"),
                            rs.getString("tag"),
                            rs.getString("color"),
                            Instant.parse(rs.getString("created_at"))
                    ));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new FilePilotException("Failed to query file tags", e);
        }
    }
}
