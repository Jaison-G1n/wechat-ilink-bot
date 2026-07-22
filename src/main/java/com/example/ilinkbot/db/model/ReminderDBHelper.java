package com.example.ilinkbot.db.model;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class ReminderDBHelper {
    private static final String DB_URL = "jdbc:sqlite:reminder.db";
    private static ReminderDBHelper instance;

    private ReminderDBHelper() {
        initTable();
    }

    public static ReminderDBHelper getInstance() {
        if (instance == null) {
            instance = new ReminderDBHelper();
        }
        return instance;
    }

    private Connection getConn() throws SQLException {
        return DriverManager.getConnection(DB_URL);
    }

    // 初始化提醒表
    private void initTable() {
        String sql = """
                CREATE TABLE IF NOT EXISTS reminder (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    remind_at TEXT NOT NULL,
                    content TEXT,
                    created_at TEXT NOT NULL,
                    cancelled INTEGER DEFAULT 0
                )
                """;
        try (Connection conn = getConn();
             Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    /** 创建提醒 */
    public String createReminder(String title, String remindAt, String content) {
        String rid = UUID.randomUUID().toString();
        String now = LocalDateTime.now().toString();
        String sql = "INSERT INTO reminder(id, title, remind_at, content, created_at) VALUES (?,?,?,?,?)";
        try (Connection conn = getConn();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, rid);
            pstmt.setString(2, title);
            pstmt.setString(3, remindAt);
            pstmt.setString(4, content);
            pstmt.setString(5, now);
            pstmt.executeUpdate();
            return rid;
        } catch (SQLException e) {
            e.printStackTrace();
            return null;
        }
    }

    /** 取消提醒（逻辑删除） */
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

    /** 查询所有未取消提醒 */
    public List<ReminderRecord> listActiveReminders() {
        List<ReminderRecord> list = new ArrayList<>();
        String sql = "SELECT id,title,remind_at,content FROM reminder WHERE cancelled=0";
        try (Connection conn = getConn();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                ReminderRecord r = new ReminderRecord();
                r.id = rs.getString("id");
                r.title = rs.getString("title");
                r.remindAt = rs.getString("remind_at");
                r.content = rs.getString("content");
                list.add(r);
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return list;
    }

    // 内部数据库记录实体
    public static class ReminderRecord {
        public String id;
        public String title;
        public String remindAt;
        public String content;
    }
}