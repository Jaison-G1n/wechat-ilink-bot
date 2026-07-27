package com.example.ilinkbot.service.reminder;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class ReminderService {
    private static final String DB_URL = "jdbc:sqlite:reminder.db";
    private static ReminderService instance;
    private ReminderService() {
        initTable();
    }
    public static ReminderService getInstance() {
        if (instance == null) {
            instance = new ReminderService();
        }
        return instance;
    }
    private Connection getConn() throws SQLException {
        return DriverManager.getConnection(DB_URL);
    }
    private void initTable() {
        String sql = """
                CREATE TABLE IF NOT EXISTS reminder (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    remind_at TEXT NOT NULL,
                    content TEXT,
                    created_at TEXT NOT NULL,
                    cancelled INTEGER DEFAULT 0,
                    notified INTEGER DEFAULT 0
                )
                """;
        try (Connection conn = getConn();
             Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public String createReminder(String userId, String title, String remindAt, String content) {
        String rid = UUID.randomUUID().toString();
        String now = LocalDateTime.now().toString();
        String sql = "INSERT INTO reminder(id, user_id, title, remind_at, content, created_at) VALUES (?,?,?,?,?,?)";
        try (Connection conn = getConn();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, rid);
            pstmt.setString(2, userId);
            pstmt.setString(3, title);
            pstmt.setString(4, remindAt);
            pstmt.setString(5, content);
            pstmt.setString(6, now);
            pstmt.executeUpdate();
            return rid;
        } catch (SQLException e) {
            e.printStackTrace();
            return null;
        }
    }

    public boolean cancelReminder(String reminderId) {
        String sql = "UPDATE reminder SET cancelled=1 WHERE id=?";
        try (Connection conn = getConn();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, reminderId);
            int affected = pstmt.executeUpdate();
            return affected > 0;
        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    // 修复：select 增加 notified 字段
    public List<ReminderRecord> listActiveReminders() {
        List<ReminderRecord> list = new ArrayList<>();
        String sql = "SELECT id,user_id,title,remind_at,content,notified FROM reminder WHERE cancelled=0";
        try (Connection conn = getConn();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                ReminderRecord r = new ReminderRecord();
                r.id = rs.getString("id");
                r.userId = rs.getString("user_id");
                r.title = rs.getString("title");
                r.remindAt = rs.getString("remind_at");
                r.content = rs.getString("content");
                // 现在可以正常读取notified
                r.notified = rs.getInt("notified");
                list.add(r);
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return list;
    }

    // 修复：select 增加 notified 字段
    public List<ReminderRecord> listExpiredUnNotifiedReminders() {
        List<ReminderRecord> list = new ArrayList<>();
        String sql = "SELECT id,user_id,title,remind_at,content,notified FROM reminder WHERE cancelled=0 AND notified=0";
        try (Connection conn = getConn();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            ResultSet rs = pstmt.executeQuery();
            while (rs.next()) {
                ReminderRecord r = new ReminderRecord();
                r.id = rs.getString("id");
                r.userId = rs.getString("user_id");
                r.title = rs.getString("title");
                r.remindAt = rs.getString("remind_at");
                r.content = rs.getString("content");
                r.notified = rs.getInt("notified");
                list.add(r);
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return list;
    }

    public boolean markNotified(String reminderId) {
        String sql = "UPDATE reminder SET notified=1 WHERE id=?";
        try (Connection conn = getConn();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, reminderId);
            int row = pstmt.executeUpdate();
            return row > 0;
        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    public static class ReminderRecord {
        public String id;
        public String userId;
        public String title;
        public String remindAt;
        public String content;
        public int notified;
    }
}
