package com.filepilot.repositories;

import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.FilePilotException;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class RecentTabRepository {

    public record SavedTabRecord(long id, String paneSide, String title, String path, int tabOrder, boolean active, Instant closedAt) {
    }

    private final DatabaseManager db;

    public RecentTabRepository(DatabaseManager db) {
        this.db = db;
    }

    public void replaceOpenTabs(String paneSide, List<SavedTabRecord> tabs) {
        try (Connection conn = db.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement del = conn.prepareStatement("DELETE FROM recent_tabs WHERE pane_side = ? AND closed_at IS NULL")) {
                    del.setString(1, paneSide);
                    del.executeUpdate();
                }
                String insSql = "INSERT INTO recent_tabs (pane_side, title, path, tab_order, is_active, closed_at) VALUES (?, ?, ?, ?, ?, NULL)";
                try (PreparedStatement ins = conn.prepareStatement(insSql)) {
                    for (int i = 0; i < tabs.size(); i++) {
                        SavedTabRecord t = tabs.get(i);
                        ins.setString(1, paneSide);
                        ins.setString(2, t.title());
                        ins.setString(3, t.path());
                        ins.setInt(4, i);
                        ins.setInt(5, t.active() ? 1 : 0);
                        ins.addBatch();
                    }
                    ins.executeBatch();
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new FilePilotException("Failed to persist open tabs for " + paneSide, e);
        }
    }

    public List<SavedTabRecord> getOpenTabs(String paneSide) {
        String sql = "SELECT id, pane_side, title, path, tab_order, is_active FROM recent_tabs WHERE pane_side = ? AND closed_at IS NULL ORDER BY tab_order ASC";
        List<SavedTabRecord> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, paneSide);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new SavedTabRecord(
                            rs.getLong("id"),
                            rs.getString("pane_side"),
                            rs.getString("title"),
                            rs.getString("path"),
                            rs.getInt("tab_order"),
                            rs.getInt("is_active") == 1,
                            null
                    ));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new FilePilotException("Failed to load open tabs for " + paneSide, e);
        }
    }

    public void recordClosedTab(String paneSide, String title, String path) {
        String sql = "INSERT INTO recent_tabs (pane_side, title, path, tab_order, is_active, closed_at) VALUES (?, ?, ?, 0, 0, ?)";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, paneSide);
            ps.setString(2, title);
            ps.setString(3, path);
            ps.setString(4, Instant.now().toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to record closed tab", e);
        }
    }

    public SavedTabRecord popMostRecentlyClosedTab(String paneSide) {
        String selectSql = "SELECT id, pane_side, title, path, tab_order, is_active, closed_at FROM recent_tabs WHERE pane_side = ? AND closed_at IS NOT NULL ORDER BY id DESC LIMIT 1";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(selectSql)) {
            ps.setString(1, paneSide);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                long id = rs.getLong("id");
                SavedTabRecord rec = new SavedTabRecord(
                        id,
                        rs.getString("pane_side"),
                        rs.getString("title"),
                        rs.getString("path"),
                        rs.getInt("tab_order"),
                        false,
                        Instant.parse(rs.getString("closed_at"))
                );
                try (PreparedStatement del = conn.prepareStatement("DELETE FROM recent_tabs WHERE id = ?")) {
                    del.setLong(1, id);
                    del.executeUpdate();
                }
                return rec;
            }
        } catch (SQLException e) {
            throw new FilePilotException("Failed to reopen recently closed tab", e);
        }
    }
}
