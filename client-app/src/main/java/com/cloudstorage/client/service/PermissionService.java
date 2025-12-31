package com.cloudstorage.client.service;

import com.cloudstorage.client.database.DatabaseManager;
import com.cloudstorage.client.util.DialogUtil;
import com.cloudstorage.common.dto.Permission;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Service for managing file permissions.
 * Handles permission creation, deletion, and checking.
 */
public class PermissionService {
    
    private final DatabaseManager databaseManager;
    
    public PermissionService(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        initialize();
    }
    
    /**
     * Initialize permissions table.
     */
    private void initialize() {
        try (Connection conn = databaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement("""
                CREATE TABLE IF NOT EXISTS permissions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    file_id TEXT NOT NULL,
                    user_id INTEGER NOT NULL,
                    permission_type TEXT NOT NULL,
                    granted_by INTEGER,
                    granted_at INTEGER NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id),
                    FOREIGN KEY (granted_by) REFERENCES users(id),
                    UNIQUE(file_id, user_id, permission_type)
                )
            """)) {
            stmt.execute();
            
            // Create indexes
            try (PreparedStatement idxStmt = conn.prepareStatement("""
                CREATE INDEX IF NOT EXISTS idx_file_user ON permissions(file_id, user_id)
            """)) {
                idxStmt.execute();
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to initialize permissions table", e);
        }
    }
    
    /**
     * Grant permission to a user for a file.
     */
    public boolean grantPermission(String fileId, Long userId, Permission.PermissionType permissionType, Long grantedBy) {
        try (Connection conn = databaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement("""
                INSERT OR REPLACE INTO permissions (file_id, user_id, permission_type, granted_by, granted_at)
                VALUES (?, ?, ?, ?, ?)
            """)) {
            stmt.setString(1, fileId);
            stmt.setLong(2, userId);
            stmt.setString(3, permissionType.name());
            stmt.setLong(4, grantedBy);
            stmt.setLong(5, System.currentTimeMillis());
            stmt.executeUpdate();
            return true;
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to grant permission", e);
            return false;
        }
    }
    
    /**
     * Revoke permission from a user for a file.
     */
    public boolean revokePermission(String fileId, Long userId, Permission.PermissionType permissionType) {
        try (Connection conn = databaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement("""
                DELETE FROM permissions 
                WHERE file_id = ? AND user_id = ? AND permission_type = ?
            """)) {
            stmt.setString(1, fileId);
            stmt.setLong(2, userId);
            stmt.setString(3, permissionType.name());
            int rows = stmt.executeUpdate();
            return rows > 0;
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to revoke permission", e);
            return false;
        }
    }
    
    /**
     * Check if user has permission for a file.
     */
    public boolean hasPermission(String fileId, Long userId, Permission.PermissionType permissionType) {
        // Owner always has all permissions
        try (Connection conn = databaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement("""
                SELECT owner_id FROM file_metadata WHERE file_id = ?
            """)) {
            stmt.setString(1, fileId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    Long ownerId = rs.getLong("owner_id");
                    if (ownerId.equals(userId)) {
                        return true; // Owner has all permissions
                    }
                }
            }
        } catch (SQLException e) {
            // File might not exist in local DB, check permissions table
        }
        
        // Check explicit permissions
        try (Connection conn = databaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement("""
                SELECT permission_type FROM permissions 
                WHERE file_id = ? AND user_id = ?
            """)) {
            stmt.setString(1, fileId);
            stmt.setLong(2, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    String permType = rs.getString("permission_type");
                    if (permType.equals(permissionType.name()) || permType.equals("ADMIN")) {
                        return true;
                    }
                }
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to check permission", e);
        }
        
        return false;
    }
    
    /**
     * Get all permissions for a file.
     */
    public List<Permission> getFilePermissions(String fileId) {
        List<Permission> permissions = new ArrayList<>();
        try (Connection conn = databaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement("""
                SELECT id, file_id, user_id, permission_type, granted_by, granted_at
                FROM permissions WHERE file_id = ?
            """)) {
            stmt.setString(1, fileId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    Permission perm = new Permission();
                    perm.setId(rs.getLong("id"));
                    perm.setFileId(rs.getString("file_id"));
                    perm.setUserId(rs.getLong("user_id"));
                    perm.setPermissionType(Permission.PermissionType.valueOf(rs.getString("permission_type")));
                    perm.setGrantedBy(rs.getLong("granted_by"));
                    perm.setGrantedAt(rs.getLong("granted_at"));
                    permissions.add(perm);
                }
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to get file permissions", e);
        }
        return permissions;
    }
    
    /**
     * Get all permissions for a user.
     */
    public List<Permission> getUserPermissions(Long userId) {
        List<Permission> permissions = new ArrayList<>();
        try (Connection conn = databaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement("""
                SELECT id, file_id, user_id, permission_type, granted_by, granted_at
                FROM permissions WHERE user_id = ?
            """)) {
            stmt.setLong(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    Permission perm = new Permission();
                    perm.setId(rs.getLong("id"));
                    perm.setFileId(rs.getString("file_id"));
                    perm.setUserId(rs.getLong("user_id"));
                    perm.setPermissionType(Permission.PermissionType.valueOf(rs.getString("permission_type")));
                    perm.setGrantedBy(rs.getLong("granted_by"));
                    perm.setGrantedAt(rs.getLong("granted_at"));
                    permissions.add(perm);
                }
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to get user permissions", e);
        }
        return permissions;
    }
}
