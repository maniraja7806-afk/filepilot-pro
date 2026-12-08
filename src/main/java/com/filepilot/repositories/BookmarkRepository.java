package com.filepilot.repositories;

import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.FilePilotException;
import com.filepilot.models.BookmarkItem;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class BookmarkRepository {

    private final DatabaseManager db;

    public BookmarkRepository(DatabaseManager db) {
        this.db = db;
    }

    public void addOrUpdate(String name, String path, String category) {
        String sql = """
                INSERT INTO bookmarks (name, path, category, sort_order, created_at)
                VALUES (?, ?, ?, (SELECT COALESCE(MAX(sort_order), 0) + 1 FROM bookmarks), ?)
                ON CONFLICT(path) DO UPDATE SET name = excluded.name, category = excluded.category
                """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, path);
            ps.setString(3, category == null || category.isBlank() ? "Favorites" : category);
            ps.setString(4, Instant.now().toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to save bookmark: " + path, e);
        }
    }

    public void removeByPath(String path) {
        String sql = "DELETE FROM bookmarks WHERE path = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, path);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to delete bookmark: " + path, e);
        }
    }

    public boolean exists(String path) {
        String sql = "SELECT 1 FROM bookmarks WHERE path = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, path);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new FilePilotException("Failed to check bookmark: " + path, e);
        }
    }

    public List<BookmarkItem> findAll() {
        String sql = "SELECT id, name, path, category, sort_order, created_at FROM bookmarks ORDER BY sort_order ASC, id ASC";
        List<BookmarkItem> result = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new BookmarkItem(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("path"),
                        rs.getString("category"),
                        rs.getInt("sort_order"),
                        Instant.parse(rs.getString("created_at"))
                ));
            }
            return result;
        } catch (SQLException e) {
            throw new FilePilotException("Failed to load bookmarks", e);
        }
    }
}
