package com.cloudstorage.client.database;

import com.cloudstorage.client.util.DialogUtil;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * SQLite database manager for client application with connection pooling.
 * 
 * Database management features:
 * 1. SQLite database initialization
 * 2. Table creation with proper indexes
 * 3. Default admin user creation
 * 4. Session management tables
 * 5. Login history tracking
 * 6. Connection pooling using HikariCP
 * 
 * Future enhancements:
 * - Database migrations with versioning
 * - Backup and restore functionality
 * - Database encryption
 * - Query optimization
 * - Transaction management
 */
public class DatabaseManager {
    
    private static final String DB_URL = "jdbc:sqlite:cloud_storage_client.db";
    private HikariDataSource dataSource;
    
    /**
     * Initialize database and create tables if they don't exist.
     * Sets up connection pooling using HikariCP.
     */
    public void initialize() {
        try {
            // Configure HikariCP connection pool
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(DB_URL);
            config.setDriverClassName("org.sqlite.JDBC");
            config.setMaximumPoolSize(10);
            config.setMinimumIdle(2);
            config.setConnectionTimeout(30000); // 30 seconds
            config.setIdleTimeout(600000); // 10 minutes
            config.setMaxLifetime(1800000); // 30 minutes
            config.setLeakDetectionThreshold(60000); // 60 seconds
            config.setPoolName("SQLitePool");
            
            dataSource = new HikariDataSource(config);
            
            // Create tables if they don't exist
            createTables();
            
            // Default admin user is created in createTables() method
            
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to initialize database", e);
            throw new RuntimeException("Database initialization failed", e);
        }
    }
    
    /**
     * Create database tables.
     * 
     * Schema includes:
     * - Indexes for performance (username, token, login_history)
     * - Foreign key constraints where applicable
     * - Proper data types and constraints
     * - Database migrations for schema updates
     */
    private void createTables() throws SQLException {
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {
            
            // Users table
            String createUsersTable = """
                CREATE TABLE IF NOT EXISTS users (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    username TEXT UNIQUE NOT NULL,
                    password_hash TEXT NOT NULL,
                    email TEXT,
                    role TEXT NOT NULL DEFAULT 'user',
                    created_at INTEGER NOT NULL
                )
            """;
            stmt.execute(createUsersTable);
            
            // Migrate existing database: Add role column if it doesn't exist
            boolean roleColumnExists = false;
            try {
                // Check if role column exists using PRAGMA table_info
                String pragmaSql = "PRAGMA table_info(users)";
                try (var rs = stmt.executeQuery(pragmaSql)) {
                    while (rs.next()) {
                        String columnName = rs.getString("name");
                        if ("role".equals(columnName)) {
                            roleColumnExists = true;
                            break;
                        }
                    }
                }
            } catch (SQLException e) {
                // If PRAGMA fails, assume column doesn't exist
                roleColumnExists = false;
            }
            
            if (!roleColumnExists) {
                // Column doesn't exist, add it (SQLite doesn't support NOT NULL DEFAULT in ALTER TABLE)
                String addRoleColumn = "ALTER TABLE users ADD COLUMN role TEXT";
                stmt.execute(addRoleColumn);
                
                // Update existing users: set 'admin' role for admin user, 'user' for others
                String updateAdminRole = "UPDATE users SET role = 'admin' WHERE username = 'admin'";
                stmt.execute(updateAdminRole);
                
                String updateUserRole = "UPDATE users SET role = 'user' WHERE role IS NULL";
                stmt.execute(updateUserRole);
            }
            
            // Create index for username
            String createUsernameIndex = "CREATE INDEX IF NOT EXISTS idx_username ON users(username)";
            stmt.execute(createUsernameIndex);
            
            // Ensure default admin user exists (create or update if missing)
            String checkAdmin = "SELECT id, password_hash FROM users WHERE username = 'admin'";
            try (var rs = stmt.executeQuery(checkAdmin)) {
                if (!rs.next()) {
                    // Admin user doesn't exist, create it
                    String adminPasswordHash = com.cloudstorage.common.util.PasswordUtil.hashPassword("admin");
                    String insertAdmin = """
                        INSERT INTO users (username, password_hash, role, created_at)
                        VALUES ('admin', ?, 'admin', ?)
                    """;
                    try (PreparedStatement adminStmt = conn.prepareStatement(insertAdmin)) {
                        adminStmt.setString(1, adminPasswordHash);
                        adminStmt.setLong(2, System.currentTimeMillis());
                        adminStmt.executeUpdate();
                        // Default admin user created silently (no user notification needed)
                    }
                } else {
                    // Admin user exists, ensure it has admin role and correct password
                    long adminId = rs.getLong("id");
                    String currentHash = rs.getString("password_hash");
                    
                    // Verify admin password is correct, if not, update it
                    boolean passwordValid = com.cloudstorage.common.util.PasswordUtil.verifyPassword("admin", currentHash);
                    if (!passwordValid) {
                        // Update admin password hash
                        String adminPasswordHash = com.cloudstorage.common.util.PasswordUtil.hashPassword("admin");
                        String updateAdmin = "UPDATE users SET password_hash = ?, role = 'admin' WHERE id = ?";
                        try (PreparedStatement adminStmt = conn.prepareStatement(updateAdmin)) {
                            adminStmt.setString(1, adminPasswordHash);
                            adminStmt.setLong(2, adminId);
                            adminStmt.executeUpdate();
                        }
                    } else {
                        // Ensure admin has admin role
                        String updateRole = "UPDATE users SET role = 'admin' WHERE id = ? AND (role IS NULL OR role != 'admin')";
                        try (PreparedStatement roleStmt = conn.prepareStatement(updateRole)) {
                            roleStmt.setLong(1, adminId);
                            roleStmt.executeUpdate();
                        }
                    }
                }
            }
            
            // Sessions table
            String createSessionsTable = """
                CREATE TABLE IF NOT EXISTS sessions (
                    session_id TEXT PRIMARY KEY,
                    user_id INTEGER NOT NULL,
                    token TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    expires_at INTEGER NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id)
                )
            """;
            stmt.execute(createSessionsTable);
            
            // Create index for faster lookups
            String createSessionIndex = "CREATE INDEX IF NOT EXISTS idx_token ON sessions(token)";
            stmt.execute(createSessionIndex);
            
            // Login history table for throttling
            String createLoginHistoryTable = """
                CREATE TABLE IF NOT EXISTS login_history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    username TEXT NOT NULL,
                    success INTEGER NOT NULL,
                    attempt_time INTEGER NOT NULL,
                    ip_address TEXT
                )
            """;
            stmt.execute(createLoginHistoryTable);
            
            String createLoginHistoryIndex = "CREATE INDEX IF NOT EXISTS idx_username_time ON login_history(username, attempt_time)";
            stmt.execute(createLoginHistoryIndex);
            
            // Note: Username index already created above
            
        }
    }
    
    /**
     * Get database connection from connection pool.
     * 
     * Uses HikariCP connection pool for better performance and resource management.
     * Connections are automatically returned to the pool when closed.
     */
    public Connection getConnection() throws SQLException {
        if (dataSource == null) {
            throw new IllegalStateException("Database not initialized");
        }
        if (dataSource.isClosed()) {
            throw new SQLException("HikariDataSource is closed. Database connections are no longer available.");
        }
        return dataSource.getConnection();
    }
    
    /**
     * Check if database connection pool is closed.
     */
    public boolean isClosed() {
        return dataSource == null || dataSource.isClosed();
    }
    
    /**
     * Close database connection pool.
     * Shuts down HikariCP connection pool gracefully.
     * 
     * Note: This method should only be called during application shutdown.
     * Ensure all database operations complete before calling this method.
     */
    public void close() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }
    
    /**
     * Execute a prepared statement safely.
     * 
     * Future enhancements:
     * - Transaction support
     * - Retry logic for transient errors
     */
    public void executeUpdate(String sql, Object... params) throws SQLException {
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            // Set parameters
            for (int i = 0; i < params.length; i++) {
                stmt.setObject(i + 1, params[i]);
            }
            
            stmt.executeUpdate();
        }
    }
}
