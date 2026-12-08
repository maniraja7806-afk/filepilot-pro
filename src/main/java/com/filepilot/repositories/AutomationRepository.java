package com.filepilot.repositories;

import com.filepilot.database.DatabaseManager;
import com.filepilot.exceptions.FilePilotException;
import com.filepilot.models.AutomationHistoryEntry;
import com.filepilot.models.AutomationRule;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class AutomationRepository {

    private final DatabaseManager db;

    public AutomationRepository(DatabaseManager db) {
        this.db = db;
    }

    public long insertRule(String name, boolean enabled, String watchPath, String ruleJson, int scheduleMinutes) {
        String sql = "INSERT INTO automation_rules (name, enabled, watch_path, rule_json, schedule_minutes, created_at) VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setInt(2, enabled ? 1 : 0);
            ps.setString(3, watchPath);
            ps.setString(4, ruleJson);
            ps.setInt(5, scheduleMinutes);
            ps.setString(6, Instant.now().toString());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : -1L;
            }
        } catch (SQLException e) {
            throw new FilePilotException("Failed to insert automation rule: " + name, e);
        }
    }

    public void updateRule(long id, String name, boolean enabled, String watchPath, String ruleJson, int scheduleMinutes) {
        String sql = "UPDATE automation_rules SET name = ?, enabled = ?, watch_path = ?, rule_json = ?, schedule_minutes = ? WHERE id = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setInt(2, enabled ? 1 : 0);
            ps.setString(3, watchPath);
            ps.setString(4, ruleJson);
            ps.setInt(5, scheduleMinutes);
            ps.setLong(6, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to update automation rule: " + id, e);
        }
    }

    public void markRuleRun(long id) {
        String sql = "UPDATE automation_rules SET last_run = ? WHERE id = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, Instant.now().toString());
            ps.setLong(2, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to update last_run for rule: " + id, e);
        }
    }

    public void deleteRule(long id) {
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement("DELETE FROM automation_rules WHERE id = ?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to delete automation rule: " + id, e);
        }
    }

    public List<AutomationRule> findAllRules() {
        String sql = "SELECT id, name, enabled, watch_path, rule_json, schedule_minutes, last_run, created_at FROM automation_rules ORDER BY id ASC";
        List<AutomationRule> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String lastRunStr = rs.getString("last_run");
                list.add(new AutomationRule(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getInt("enabled") == 1,
                        rs.getString("watch_path"),
                        rs.getString("rule_json"),
                        rs.getInt("schedule_minutes"),
                        lastRunStr != null && !lastRunStr.isBlank() ? Instant.parse(lastRunStr) : null,
                        Instant.parse(rs.getString("created_at"))
                ));
            }
            return list;
        } catch (SQLException e) {
            throw new FilePilotException("Failed to load automation rules", e);
        }
    }

    public long recordHistory(Long ruleId, String ruleName, String actionSummary, String undoJson, String status, String errorMessage) {
        String sql = "INSERT INTO automation_history (rule_id, rule_name, action_summary, undo_json, status, error_message, executed_at) VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            if (ruleId == null || ruleId <= 0) {
                ps.setNull(1, Types.INTEGER);
            } else {
                ps.setLong(1, ruleId);
            }
            ps.setString(2, ruleName);
            ps.setString(3, actionSummary);
            ps.setString(4, undoJson);
            ps.setString(5, status);
            ps.setString(6, errorMessage);
            ps.setString(7, Instant.now().toString());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : -1L;
            }
        } catch (SQLException e) {
            throw new FilePilotException("Failed to record automation history", e);
        }
    }

    public void updateHistoryStatus(long historyId, String newStatus, String undoJson) {
        String sql = "UPDATE automation_history SET status = ?, undo_json = ? WHERE id = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, newStatus);
            ps.setString(2, undoJson);
            ps.setLong(3, historyId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new FilePilotException("Failed to update automation history: " + historyId, e);
        }
    }

    public List<AutomationHistoryEntry> findHistory(int limit) {
        String sql = "SELECT id, rule_id, rule_name, action_summary, undo_json, status, error_message, executed_at FROM automation_history ORDER BY id DESC LIMIT ?";
        List<AutomationHistoryEntry> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long rid = rs.getLong("rule_id");
                    Long ruleId = rs.wasNull() ? null : rid;
                    list.add(new AutomationHistoryEntry(
                            rs.getLong("id"),
                            ruleId,
                            rs.getString("rule_name"),
                            rs.getString("action_summary"),
                            rs.getString("undo_json"),
                            rs.getString("status"),
                            rs.getString("error_message"),
                            Instant.parse(rs.getString("executed_at"))
                    ));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new FilePilotException("Failed to load automation history", e);
        }
    }
}
