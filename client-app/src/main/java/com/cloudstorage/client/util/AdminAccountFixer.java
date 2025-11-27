package com.cloudstorage.client.util;

import com.cloudstorage.client.database.DatabaseManager;
import com.cloudstorage.common.util.PasswordUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Utility to fix admin account issues.
 * This can be used to reset the admin password or verify the admin account exists.
 */
public class AdminAccountFixer {
    
    private final DatabaseManager databaseManager;
    
    public AdminAccountFixer(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }
    
    /**
     * Ensure admin account exists with correct password.
     * This method will:
     * 1. Create admin user if it doesn't exist
     * 2. Reset password to "admin" if it's incorrect
     * 3. Ensure admin has "admin" role
     * 
     * @return true if admin account is now valid
     */
    public boolean ensureAdminAccount() {
        System.out.println("[ADMIN FIXER] Starting admin account verification...");
        try (Connection conn = databaseManager.getConnection()) {
            // First check if blocked column exists
            boolean hasBlockedColumn = false;
            try {
                String checkColumn = "SELECT blocked FROM users LIMIT 1";
                try (PreparedStatement checkStmt = conn.prepareStatement(checkColumn);
                     ResultSet checkRs = checkStmt.executeQuery()) {
                    hasBlockedColumn = true;
                }
            } catch (SQLException e) {
                hasBlockedColumn = false;
            }
            
            // Check if admin user exists
            String checkAdmin;
            if (hasBlockedColumn) {
                checkAdmin = "SELECT id, password_hash, role, blocked FROM users WHERE username = 'admin'";
            } else {
                checkAdmin = "SELECT id, password_hash, role FROM users WHERE username = 'admin'";
            }
            System.out.println("[ADMIN FIXER] Query: " + checkAdmin);
            try (PreparedStatement stmt = conn.prepareStatement(checkAdmin)) {
                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        // Admin user doesn't exist, create it
                        System.out.println("[ADMIN FIXER] Admin user not found. Creating admin account...");
                        createAdminAccount(conn);
                        System.out.println("[ADMIN FIXER] Admin account created successfully!");
                        return true;
                    } else {
                        // Admin user exists, verify and fix if needed
                        long adminId = rs.getLong("id");
                        String currentHash = rs.getString("password_hash");
                        String role = rs.getString("role");
                        
                        // Check if blocked
                        boolean blocked = false;
                        if (hasBlockedColumn) {
                            try {
                                int blockedInt = rs.getInt("blocked");
                                blocked = (blockedInt == 1);
                            } catch (SQLException e) {
                                // Should not happen if we checked
                                System.out.println("[ADMIN FIXER] Error reading blocked: " + e.getMessage());
                            }
                        }
                        
                        System.out.println("[ADMIN FIXER] Admin user found:");
                        System.out.println("[ADMIN FIXER]   ID: " + adminId);
                        System.out.println("[ADMIN FIXER]   Role: " + role);
                        System.out.println("[ADMIN FIXER]   Blocked: " + blocked);
                        System.out.println("[ADMIN FIXER]   Hash exists: " + (currentHash != null && !currentHash.isEmpty()));
                        System.out.println("[ADMIN FIXER]   Hash length: " + (currentHash != null ? currentHash.length() : 0));
                        
                        if (blocked) {
                            System.out.println("[ADMIN FIXER] Admin account is blocked. Unblocking...");
                            unblockAdmin(conn, adminId);
                        }
                        
                        // Verify password
                        System.out.println("[ADMIN FIXER] Verifying admin password...");
                        boolean passwordValid = PasswordUtil.verifyPassword("admin", currentHash);
                        System.out.println("[ADMIN FIXER] Password verification result: " + passwordValid);
                        if (!passwordValid) {
                            System.out.println("[ADMIN FIXER] Admin password is incorrect. Resetting to 'admin'...");
                            resetAdminPassword(conn, adminId);
                            System.out.println("[ADMIN FIXER] Password reset complete. Verifying new password...");
                            // Verify the new password
                            String newHash = getAdminPasswordHash(conn, adminId);
                            boolean newPasswordValid = PasswordUtil.verifyPassword("admin", newHash);
                            System.out.println("[ADMIN FIXER] New password verification: " + newPasswordValid);
                        }
                        
                        // Ensure admin role
                        if (!"admin".equals(role)) {
                            System.out.println("[ADMIN FIXER] Admin role is incorrect. Fixing...");
                            setAdminRole(conn, adminId);
                        }
                        
                        System.out.println("[ADMIN FIXER] Admin account verified and fixed!");
                        return true;
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("Error fixing admin account: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }
    
    /**
     * Create admin account.
     */
    private void createAdminAccount(Connection conn) throws SQLException {
        String adminPasswordHash = PasswordUtil.hashPassword("admin");
        String insertAdmin = """
            INSERT INTO users (username, password_hash, role, created_at, blocked)
            VALUES ('admin', ?, 'admin', ?, 0)
        """;
        try (PreparedStatement stmt = conn.prepareStatement(insertAdmin)) {
            stmt.setString(1, adminPasswordHash);
            stmt.setLong(2, System.currentTimeMillis());
            stmt.executeUpdate();
            System.out.println("Admin account created successfully!");
        }
    }
    
    /**
     * Reset admin password to "admin".
     */
    private void resetAdminPassword(Connection conn, long adminId) throws SQLException {
        String adminPasswordHash = PasswordUtil.hashPassword("admin");
        String updateAdmin = "UPDATE users SET password_hash = ? WHERE id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(updateAdmin)) {
            stmt.setString(1, adminPasswordHash);
            stmt.setLong(2, adminId);
            stmt.executeUpdate();
            System.out.println("Admin password reset successfully!");
        }
    }
    
    /**
     * Set admin role.
     */
    private void setAdminRole(Connection conn, long adminId) throws SQLException {
        String updateRole = "UPDATE users SET role = 'admin' WHERE id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(updateRole)) {
            stmt.setLong(1, adminId);
            stmt.executeUpdate();
            System.out.println("Admin role set successfully!");
        }
    }
    
    /**
     * Get admin password hash for verification.
     */
    private String getAdminPasswordHash(Connection conn, long adminId) throws SQLException {
        String sql = "SELECT password_hash FROM users WHERE id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, adminId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("password_hash");
                }
            }
        }
        return null;
    }
    
    /**
     * Unblock admin account.
     */
    private void unblockAdmin(Connection conn, long adminId) throws SQLException {
        // Check if blocked column exists
        try {
            String updateBlocked = "UPDATE users SET blocked = 0 WHERE id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(updateBlocked)) {
                stmt.setLong(1, adminId);
                stmt.executeUpdate();
                System.out.println("Admin account unblocked successfully!");
            }
        } catch (SQLException e) {
            // blocked column doesn't exist, that's fine
            System.out.println("Blocked column doesn't exist, skipping unblock.");
        }
    }
    
    /**
     * Verify admin account status.
     */
    public void verifyAdminAccount() {
        try (Connection conn = databaseManager.getConnection()) {
            String checkAdmin = "SELECT id, username, role, blocked FROM users WHERE username = 'admin'";
            try (PreparedStatement stmt = conn.prepareStatement(checkAdmin)) {
                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        System.out.println("ERROR: Admin account does NOT exist!");
                        System.out.println("Run ensureAdminAccount() to create it.");
                    } else {
                        System.out.println("SUCCESS: Admin account exists:");
                        System.out.println("   ID: " + rs.getLong("id"));
                        System.out.println("   Username: " + rs.getString("username"));
                        System.out.println("   Role: " + rs.getString("role"));
                        try {
                            int blocked = rs.getInt("blocked");
                            System.out.println("   Blocked: " + (blocked == 1 ? "YES" : "NO"));
                        } catch (SQLException e) {
                            System.out.println("   Blocked: N/A (column doesn't exist)");
                        }
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("Error verifying admin account: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
