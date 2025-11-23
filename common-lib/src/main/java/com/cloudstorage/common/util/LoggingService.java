/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.util;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Properties;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Service for storing logs in MySQL database.
 * Provides asynchronous logging to prevent blocking operations.
 */
public class LoggingService {
    
    private static final String DB_URL = System.getenv().getOrDefault("MYSQL_URL", 
        "jdbc:mysql://mysql:3306/cloudstorage");
    private static final String DB_USER = System.getenv().getOrDefault("MYSQL_USER", "clouduser");
    private static final String DB_PASSWORD = System.getenv().getOrDefault("MYSQL_PASSWORD", "cloudpass");
    
    private static LoggingService instance;
    private final ExecutorService executor;
    private volatile boolean enabled = true;
    
    private LoggingService() {
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "logging-service");
            t.setDaemon(true);
            return t;
        });
    }
    
    public static synchronized LoggingService getInstance() {
        if (instance == null) {
            instance = new LoggingService();
        }
        return instance;
    }
    
    /**
     * Enable or disable MySQL logging.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
    
    /**
     * Log an event to MySQL database asynchronously.
     */
    public void logToDatabase(Logger.Level level, String loggerName, String message, 
                              String threadName, Long userId, String actionType, 
                              String resourceId, Throwable throwable) {
        if (!enabled) {
            return;
        }
        
        executor.submit(() -> {
            try {
                String exceptionStack = null;
                if (throwable != null) {
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    throwable.printStackTrace(pw);
                    exceptionStack = sw.toString();
                }
                
                try (Connection conn = getConnection()) {
                    String sql = """
                        INSERT INTO system_logs 
                        (log_level, logger_name, message, thread_name, timestamp, 
                         exception_stack, user_id, action_type, resource_id)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """;
                    try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                        stmt.setString(1, level.name());
                        stmt.setString(2, loggerName);
                        stmt.setString(3, message);
                        stmt.setString(4, threadName);
                        stmt.setLong(5, System.currentTimeMillis());
                        stmt.setString(6, exceptionStack);
                        if (userId != null) {
                            stmt.setLong(7, userId);
                        } else {
                            stmt.setNull(7, java.sql.Types.BIGINT);
                        }
                        stmt.setString(8, actionType);
                        stmt.setString(9, resourceId);
                        stmt.executeUpdate();
                    }
                }
            } catch (SQLException e) {
                // Silently fail - don't break application if logging fails
                System.err.println("Failed to log to MySQL: " + e.getMessage());
            }
        });
    }
    
    /**
     * Get MySQL connection.
     */
    private Connection getConnection() throws SQLException {
        Properties props = new Properties();
        props.setProperty("user", DB_USER);
        props.setProperty("password", DB_PASSWORD);
        props.setProperty("useSSL", "false");
        props.setProperty("serverTimezone", "UTC");
        props.setProperty("allowPublicKeyRetrieval", "true");
        return DriverManager.getConnection(DB_URL, props);
    }
    
    /**
     * Shutdown logging service.
     */
    public void shutdown() {
        executor.shutdown();
    }
}

