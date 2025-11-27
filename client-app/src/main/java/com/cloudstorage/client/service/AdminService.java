package com.cloudstorage.client.service;

import com.cloudstorage.client.database.DatabaseManager;
import com.cloudstorage.client.util.DialogUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Service for admin operations.
 */
public class AdminService {
    
    private final DatabaseManager databaseManager;
    
    public AdminService(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }
    
    /**
     * List all users.
     * 
     * @return List of user information
     */
    public List<UserInfo> listUsers() {
        List<UserInfo> users = new ArrayList<>();
        
        try (Connection conn = databaseManager.getConnection()) {
            // Check if blocked column exists
            String sql;
            try {
                // Try to select with blocked column
                sql = "SELECT id, username, email, role, created_at, blocked FROM users ORDER BY created_at DESC";
                try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                    try (ResultSet rs = stmt.executeQuery()) {
                        while (rs.next()) {
                            UserInfo user = new UserInfo();
                            user.setId(rs.getLong("id"));
                            user.setUsername(rs.getString("username"));
                            user.setEmail(rs.getString("email"));
                            user.setRole(rs.getString("role"));
                            user.setCreatedAt(rs.getLong("created_at"));
                            try {
                                int blocked = rs.getInt("blocked");
                                user.setBlocked(blocked == 1);
                            } catch (SQLException e) {
                                // blocked column doesn't exist yet
                                user.setBlocked(false);
                            }
                            
                            // Determine account status
                            String accountStatus = determineAccountStatus(conn, user.getUsername(), user.isBlocked());
                            user.setAccountStatus(accountStatus);
                            
                            users.add(user);
                        }
                    }
                }
            } catch (SQLException e) {
                // If blocked column doesn't exist, use query without it
                sql = "SELECT id, username, email, role, created_at FROM users ORDER BY created_at DESC";
                try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                    try (ResultSet rs = stmt.executeQuery()) {
                        while (rs.next()) {
                            UserInfo user = new UserInfo();
                            user.setId(rs.getLong("id"));
                            user.setUsername(rs.getString("username"));
                            user.setEmail(rs.getString("email"));
                            user.setRole(rs.getString("role"));
                            user.setCreatedAt(rs.getLong("created_at"));
                            user.setBlocked(false);
                            
                            // Determine account status
                            String accountStatus = determineAccountStatus(conn, user.getUsername(), false);
                            user.setAccountStatus(accountStatus);
                            
                            users.add(user);
                        }
                    }
                }
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to list users", e);
        }
        
        return users;
    }
    
    /**
     * Determine account status based on blocked status and login history.
     * 
     * @param conn Database connection
     * @param username Username
     * @param isBlocked Whether user is manually blocked
     * @return Account status string
     */
    private String determineAccountStatus(Connection conn, String username, boolean isBlocked) {
        if (isBlocked) {
            return "Blocked (Admin)";
        }
        
        // Check for login lockout (5+ failed attempts in last 15 minutes)
        try {
            long lockoutWindow = 15 * 60 * 1000; // 15 minutes
            long windowStart = System.currentTimeMillis() - lockoutWindow;
            
            String sql = """
                SELECT COUNT(*) as failed_count
                FROM login_history 
                WHERE username = ? AND success = 0 AND attempt_time > ?
            """;
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, username);
                stmt.setLong(2, windowStart);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        int failedCount = rs.getInt("failed_count");
                        if (failedCount >= 5) {
                            return "Locked (Login Attempts)";
                        }
                    }
                }
            }
        } catch (SQLException e) {
            // If login_history table doesn't exist or error, just return active
            System.err.println("Error checking login history: " + e.getMessage());
        }
        
        return "Active";
    }
    
    /**
     * Promote user to admin.
     * 
     * @param userId User ID
     * @return true if successful
     */
    public boolean promoteUser(Long userId) {
        return updateUserRole(userId, "admin");
    }
    
    /**
     * Demote admin to user.
     * 
     * @param userId User ID
     * @return true if successful
     */
    public boolean demoteUser(Long userId) {
        return updateUserRole(userId, "user");
    }
    
    /**
     * Update user role.
     */
    private boolean updateUserRole(Long userId, String role) {
        try (Connection conn = databaseManager.getConnection()) {
            String sql = "UPDATE users SET role = ? WHERE id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, role);
                stmt.setLong(2, userId);
                return stmt.executeUpdate() > 0;
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to update user role", e);
            return false;
        }
    }
    
    /**
     * Delete a user.
     * 
     * @param userId User ID
     * @return true if successful
     */
    public boolean deleteUser(Long userId) {
        try (Connection conn = databaseManager.getConnection()) {
            // First delete user's sessions
            String deleteSessions = "DELETE FROM sessions WHERE user_id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(deleteSessions)) {
                stmt.setLong(1, userId);
                stmt.executeUpdate();
            }
            
            // Then delete user
            String deleteUser = "DELETE FROM users WHERE id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(deleteUser)) {
                stmt.setLong(1, userId);
                return stmt.executeUpdate() > 0;
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to delete user", e);
            return false;
        }
    }
    
    /**
     * Block a user account.
     * 
     * @param userId User ID
     * @return true if successful
     */
    public boolean blockUser(Long userId) {
        return updateUserBlockedStatus(userId, true);
    }
    
    /**
     * Unblock a user account.
     * 
     * @param userId User ID
     * @return true if successful
     */
    public boolean unblockUser(Long userId) {
        return updateUserBlockedStatus(userId, false);
    }
    
    /**
     * Update user blocked status.
     */
    private boolean updateUserBlockedStatus(Long userId, boolean blocked) {
        try (Connection conn = databaseManager.getConnection()) {
            // Check if blocked column exists, if not add it
            try {
                String checkColumn = "SELECT blocked FROM users WHERE id = ?";
                try (PreparedStatement stmt = conn.prepareStatement(checkColumn)) {
                    stmt.setLong(1, userId);
                    stmt.executeQuery();
                }
            } catch (SQLException e) {
                // Column doesn't exist, add it
                String addColumn = "ALTER TABLE users ADD COLUMN blocked INTEGER DEFAULT 0";
                try (PreparedStatement stmt = conn.prepareStatement(addColumn)) {
                    stmt.execute();
                }
            }
            
            // Update blocked status
            String sql = "UPDATE users SET blocked = ? WHERE id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setInt(1, blocked ? 1 : 0);
                stmt.setLong(2, userId);
                return stmt.executeUpdate() > 0;
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to update user blocked status", e);
            return false;
        }
    }
    
    /**
     * Get blocked users.
     * 
     * @return List of blocked user information
     */
    public List<UserInfo> getBlockedUsers() {
        List<UserInfo> users = new ArrayList<>();
        
        try (Connection conn = databaseManager.getConnection()) {
            // Check if blocked column exists
            try {
                String sql = "SELECT id, username, email, role, created_at, blocked FROM users WHERE blocked = 1 ORDER BY created_at DESC";
                try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                    try (ResultSet rs = stmt.executeQuery()) {
                        while (rs.next()) {
                            UserInfo user = new UserInfo();
                            user.setId(rs.getLong("id"));
                            user.setUsername(rs.getString("username"));
                            user.setEmail(rs.getString("email"));
                            user.setRole(rs.getString("role"));
                            user.setCreatedAt(rs.getLong("created_at"));
                            user.setBlocked(true);
                            users.add(user);
                        }
                    }
                }
            } catch (SQLException e) {
                // Column doesn't exist yet, return empty list
                return users;
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to get blocked users", e);
        }
        
        return users;
    }
    
    /**
     * Get recent login lockouts (users with 5+ failed attempts in last 15 minutes).
     * 
     * @return List of lockout notifications
     */
    public List<LockoutNotification> getRecentLockouts() {
        List<LockoutNotification> lockouts = new ArrayList<>();
        long lockoutWindow = 15 * 60 * 1000; // 15 minutes
        long windowStart = System.currentTimeMillis() - lockoutWindow;
        
        try (Connection conn = databaseManager.getConnection()) {
            String sql = """
                SELECT username, COUNT(*) as failed_count, MAX(attempt_time) as last_attempt
                FROM login_history 
                WHERE success = 0 AND attempt_time > ?
                GROUP BY username
                HAVING failed_count >= 5
                ORDER BY last_attempt DESC
            """;
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setLong(1, windowStart);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        LockoutNotification lockout = new LockoutNotification();
                        lockout.setUsername(rs.getString("username"));
                        lockout.setFailedAttempts(rs.getInt("failed_count"));
                        lockout.setLastAttemptTime(rs.getLong("last_attempt"));
                        lockouts.add(lockout);
                    }
                }
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to get recent lockouts", e);
        }
        
        return lockouts;
    }
    
    /**
     * Clear login history for a user (unblock by clearing failed attempts).
     * 
     * @param username Username
     * @return true if successful
     */
    public boolean clearLoginHistory(String username) {
        try (Connection conn = databaseManager.getConnection()) {
            String sql = "DELETE FROM login_history WHERE username = ? AND success = 0";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, username);
                stmt.executeUpdate();
                return true;
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to clear login history", e);
            return false;
        }
    }
    
    /**
     * User information DTO.
     */
    public static class UserInfo {
        private Long id;
        private String username;
        private String email;
        private String role;
        private Long createdAt;
        private boolean blocked;
        private String accountStatus;
        
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        
        public String getRole() { return role; }
        public void setRole(String role) { this.role = role; }
        
        public Long getCreatedAt() { return createdAt; }
        public void setCreatedAt(Long createdAt) { this.createdAt = createdAt; }
        
        public boolean isBlocked() { return blocked; }
        public void setBlocked(boolean blocked) { this.blocked = blocked; }
        
        public String getAccountStatus() { return accountStatus != null ? accountStatus : "Active"; }
        public void setAccountStatus(String accountStatus) { this.accountStatus = accountStatus; }
    }
    
    /**
     * Lockout notification DTO.
     */
    public static class LockoutNotification {
        private String username;
        private int failedAttempts;
        private long lastAttemptTime;
        
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        
        public int getFailedAttempts() { return failedAttempts; }
        public void setFailedAttempts(int failedAttempts) { this.failedAttempts = failedAttempts; }
        
        public long getLastAttemptTime() { return lastAttemptTime; }
        public void setLastAttemptTime(long lastAttemptTime) { this.lastAttemptTime = lastAttemptTime; }
    }
    
    /**
     * Create a password reset request.
     * 
     * @param username Username requesting password reset
     * @return true if successful
     */
    public boolean createPasswordRequest(String username) {
        try (Connection conn = databaseManager.getConnection()) {
            // Check if table exists, create if not
            try {
                String checkTable = "SELECT 1 FROM password_requests LIMIT 1";
                try (PreparedStatement stmt = conn.prepareStatement(checkTable)) {
                    stmt.executeQuery();
                }
            } catch (SQLException e) {
                // Table doesn't exist, create it
                // Use SQLite-compatible syntax (client app uses SQLite)
                String createTable = """
                    CREATE TABLE IF NOT EXISTS password_requests (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        username TEXT NOT NULL,
                        requested_at INTEGER NOT NULL,
                        status TEXT NOT NULL DEFAULT 'pending',
                        temp_password TEXT,
                        temp_password_sent_at INTEGER,
                        resolved_at INTEGER,
                        resolved_by INTEGER,
                        shown_to_user INTEGER DEFAULT 0,
                        used INTEGER DEFAULT 0
                    )
                """;
                try (PreparedStatement stmt = conn.prepareStatement(createTable)) {
                    stmt.execute();
                }
                
                // Create indexes (SQLite syntax)
                try {
                    String createIndex1 = "CREATE INDEX IF NOT EXISTS idx_username ON password_requests(username)";
                    try (PreparedStatement stmt = conn.prepareStatement(createIndex1)) {
                        stmt.execute();
                    }
                    String createIndex2 = "CREATE INDEX IF NOT EXISTS idx_status ON password_requests(status)";
                    try (PreparedStatement stmt = conn.prepareStatement(createIndex2)) {
                        stmt.execute();
                    }
                    String createIndex3 = "CREATE INDEX IF NOT EXISTS idx_requested_at ON password_requests(requested_at)";
                    try (PreparedStatement stmt = conn.prepareStatement(createIndex3)) {
                        stmt.execute();
                    }
                } catch (SQLException idxEx) {
                    // Indexes might already exist, ignore
                    System.err.println("Note: Some indexes may already exist: " + idxEx.getMessage());
                }
            }
            
            // Insert password request
            String sql = """
                INSERT INTO password_requests (username, requested_at, status)
                VALUES (?, ?, 'pending')
            """;
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, username);
                stmt.setLong(2, System.currentTimeMillis());
                stmt.executeUpdate();
                return true;
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to create password request", e);
            return false;
        }
    }
    
    /**
     * Get all pending password requests.
     * 
     * @return List of password requests
     */
    public List<PasswordRequest> getPasswordRequests() {
        List<PasswordRequest> requests = new ArrayList<>();
        
        try (Connection conn = databaseManager.getConnection()) {
            // First ensure table exists
            try {
                String checkTable = "SELECT 1 FROM password_requests LIMIT 1";
                try (PreparedStatement stmt = conn.prepareStatement(checkTable)) {
                    stmt.executeQuery();
                }
            } catch (SQLException e) {
                // Table doesn't exist, create it
                String createTable = """
                    CREATE TABLE IF NOT EXISTS password_requests (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        username TEXT NOT NULL,
                        requested_at INTEGER NOT NULL,
                        status TEXT NOT NULL DEFAULT 'pending',
                        temp_password TEXT,
                        temp_password_sent_at INTEGER,
                        resolved_at INTEGER,
                        resolved_by INTEGER,
                        shown_to_user INTEGER DEFAULT 0,
                        used INTEGER DEFAULT 0
                    )
                """;
                try (PreparedStatement stmt = conn.prepareStatement(createTable)) {
                    stmt.execute();
                }
            }
            
            String sql = """
                SELECT id, username, requested_at, status, temp_password_sent_at
                FROM password_requests
                WHERE status = 'pending'
                ORDER BY requested_at DESC
            """;
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        PasswordRequest request = new PasswordRequest();
                        request.setId(rs.getLong("id"));
                        request.setUsername(rs.getString("username"));
                        request.setRequestedAt(rs.getLong("requested_at"));
                        request.setStatus(rs.getString("status"));
                        long sentAt = rs.getLong("temp_password_sent_at");
                        if (!rs.wasNull()) {
                            request.setTempPasswordSentAt(sentAt);
                        }
                        requests.add(request);
                    }
                }
            }
        } catch (SQLException e) {
            // Table might not exist yet
            System.err.println("Error getting password requests: " + e.getMessage());
        }
        
        return requests;
    }
    
    /**
     * Generate a random 6-character temporary password (mix of numbers, uppercase, lowercase).
     * 
     * @return Temporary password
     */
    public String generateTempPassword() {
        String numbers = "0123456789";
        String uppercase = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        String lowercase = "abcdefghijklmnopqrstuvwxyz";
        String allChars = numbers + uppercase + lowercase;
        
        java.util.Random random = new java.util.Random();
        StringBuilder password = new StringBuilder(6);
        
        // Ensure at least one of each type
        password.append(numbers.charAt(random.nextInt(numbers.length())));
        password.append(uppercase.charAt(random.nextInt(uppercase.length())));
        password.append(lowercase.charAt(random.nextInt(lowercase.length())));
        
        // Fill the rest randomly
        for (int i = 3; i < 6; i++) {
            password.append(allChars.charAt(random.nextInt(allChars.length())));
        }
        
        // Shuffle the password
        char[] passwordArray = password.toString().toCharArray();
        for (int i = passwordArray.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            char temp = passwordArray[i];
            passwordArray[i] = passwordArray[j];
            passwordArray[j] = temp;
        }
        
        return new String(passwordArray);
    }
    
    /**
     * Mark temporary password as used (after successful login).
     * 
     * @param username Username
     * @return true if successful
     */
    public boolean markTempPasswordAsUsed(String username) {
        try (Connection conn = databaseManager.getConnection()) {
            // First, try to add column if it doesn't exist (migration)
            try {
                String checkColumn = "SELECT used FROM password_requests LIMIT 1";
                try (PreparedStatement stmt = conn.prepareStatement(checkColumn)) {
                    stmt.executeQuery();
                }
            } catch (SQLException e) {
                // Column doesn't exist, add it
                try {
                    String addColumn = "ALTER TABLE password_requests ADD COLUMN used INTEGER DEFAULT 0";
                    try (PreparedStatement stmt = conn.prepareStatement(addColumn)) {
                        stmt.execute();
                    }
                } catch (SQLException ex) {
                    // Column might already exist, ignore
                }
            }
            
            String sql = """
                UPDATE password_requests 
                SET used = 1
                WHERE username = ? AND status = 'resolved' AND temp_password IS NOT NULL
            """;
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, username);
                stmt.executeUpdate();
                return true;
            }
        } catch (SQLException e) {
            System.err.println("Error marking temp password as used: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Send temporary password to user (update password and mark request as resolved).
     * 
     * @param requestId Password request ID
     * @param adminUserId Admin user ID who is sending the password
     * @return Temporary password if successful, null otherwise
     */
    public String sendTempPassword(Long requestId, Long adminUserId) {
        try (Connection conn = databaseManager.getConnection()) {
            // Get the request
            String getRequestSql = "SELECT username FROM password_requests WHERE id = ? AND status = 'pending'";
            String username = null;
            try (PreparedStatement stmt = conn.prepareStatement(getRequestSql)) {
                stmt.setLong(1, requestId);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        username = rs.getString("username");
                    } else {
                        return null;
                    }
                }
            }
            
            // Generate temp password
            String tempPassword = generateTempPassword();
            String tempPasswordHash = com.cloudstorage.common.util.PasswordUtil.hashPassword(tempPassword);
            
            // Update user's password
            String updatePasswordSql = "UPDATE users SET password_hash = ? WHERE username = ?";
            try (PreparedStatement stmt = conn.prepareStatement(updatePasswordSql)) {
                stmt.setString(1, tempPasswordHash);
                stmt.setString(2, username);
                stmt.executeUpdate();
            }
            
            // Update password request
            long now = System.currentTimeMillis();
            String updateRequestSql = """
                UPDATE password_requests 
                SET status = 'resolved', 
                    temp_password = ?,
                    temp_password_sent_at = ?,
                    resolved_at = ?,
                    resolved_by = ?
                WHERE id = ?
            """;
            try (PreparedStatement stmt = conn.prepareStatement(updateRequestSql)) {
                stmt.setString(1, tempPassword); // Store plain text for admin to see (in production, this should be encrypted)
                stmt.setLong(2, now);
                stmt.setLong(3, now);
                stmt.setLong(4, adminUserId);
                stmt.setLong(5, requestId);
                stmt.executeUpdate();
            }
            
            // Clear login history to unblock user
            clearLoginHistory(username);
            
            return tempPassword;
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to send temporary password", e);
            return null;
        }
    }
    
    /**
     * Get temporary password for a user (if one has been generated).
     * 
     * @param username Username
     * @return Temporary password if available, null otherwise
     */
    public String getTempPasswordForUser(String username) {
        try (Connection conn = databaseManager.getConnection()) {
            // First ensure table exists
            try {
                String checkTable = "SELECT 1 FROM password_requests LIMIT 1";
                try (PreparedStatement stmt = conn.prepareStatement(checkTable)) {
                    stmt.executeQuery();
                }
            } catch (SQLException e) {
                // Table doesn't exist, no temp password available
                return null;
            }
            
            // First, try to add columns if they don't exist (migration)
            try {
                String checkColumn = "SELECT shown_to_user FROM password_requests LIMIT 1";
                try (PreparedStatement stmt = conn.prepareStatement(checkColumn)) {
                    stmt.executeQuery();
                }
            } catch (SQLException e) {
                // Columns don't exist, add them
                try {
                    String addShownColumn = "ALTER TABLE password_requests ADD COLUMN shown_to_user INTEGER DEFAULT 0";
                    try (PreparedStatement stmt = conn.prepareStatement(addShownColumn)) {
                        stmt.execute();
                    }
                } catch (SQLException ex) {
                    // Column might already exist, ignore
                }
                try {
                    String addUsedColumn = "ALTER TABLE password_requests ADD COLUMN used INTEGER DEFAULT 0";
                    try (PreparedStatement stmt = conn.prepareStatement(addUsedColumn)) {
                        stmt.execute();
                    }
                } catch (SQLException ex) {
                    // Column might already exist, ignore
                }
            }
            
            String sql = """
                SELECT id, temp_password, temp_password_sent_at, shown_to_user, used
                FROM password_requests
                WHERE username = ? AND status = 'resolved' AND temp_password IS NOT NULL 
                  AND (used IS NULL OR used = 0)
                ORDER BY temp_password_sent_at DESC
                LIMIT 1
            """;
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, username);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        // Check if already shown
                        int shown = rs.getInt("shown_to_user");
                        if (shown == 1) {
                            // Already shown, don't show again
                            return null;
                        }
                        
                        String tempPassword = rs.getString("temp_password");
                        // Check if password was sent recently (within last 24 hours)
                        long sentAt = rs.getLong("temp_password_sent_at");
                        long now = System.currentTimeMillis();
                        long oneDayMs = 24 * 60 * 60 * 1000;
                        if (now - sentAt < oneDayMs) {
                            // Mark as shown
                            Long requestId = rs.getLong("id");
                            String updateShown = "UPDATE password_requests SET shown_to_user = 1 WHERE id = ?";
                            try (PreparedStatement updateStmt = conn.prepareStatement(updateShown)) {
                                updateStmt.setLong(1, requestId);
                                updateStmt.executeUpdate();
                            }
                            return tempPassword;
                        }
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("Error getting temp password: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * Password request DTO.
     */
    public static class PasswordRequest {
        private Long id;
        private String username;
        private long requestedAt;
        private String status;
        private Long tempPasswordSentAt;
        
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        
        public long getRequestedAt() { return requestedAt; }
        public void setRequestedAt(long requestedAt) { this.requestedAt = requestedAt; }
        
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        
        public Long getTempPasswordSentAt() { return tempPasswordSentAt; }
        public void setTempPasswordSentAt(Long tempPasswordSentAt) { this.tempPasswordSentAt = tempPasswordSentAt; }
    }
}
