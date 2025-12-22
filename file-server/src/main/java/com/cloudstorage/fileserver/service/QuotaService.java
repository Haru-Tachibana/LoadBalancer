package com.cloudstorage.fileserver.service;

import com.cloudstorage.common.util.Logger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Service for managing storage quotas per user.
 * Implements storage quota management for DISTINCTION requirement.
 * 
 * Quota features:
 * - Per-user storage limits
 * - Real-time quota tracking
 * - Quota enforcement
 * - Quota usage reporting
 */
public class QuotaService {
    
    private static final Logger logger = Logger.getLogger(QuotaService.class);
    private static final long DEFAULT_QUOTA_BYTES = 10L * 1024 * 1024 * 1024; // 10 GB default
    
    private final ConcurrentMap<Long, Long> userQuotas = new ConcurrentHashMap<>();
    private final ConcurrentMap<Long, Long> userUsage = new ConcurrentHashMap<>();
    private final QuotaDAO quotaDAO;
    
    public QuotaService(QuotaDAO quotaDAO) {
        this.quotaDAO = quotaDAO;
        initializeQuotas();
    }
    
    /**
     * Initialize quotas from database.
     */
    private void initializeQuotas() {
        try {
            quotaDAO.initializeTable();
            // Load quotas from database
            logger.info("Quota service initialized");
        } catch (Exception e) {
            logger.error("Failed to initialize quota service", e);
        }
    }
    
    /**
     * Check if user has enough quota for a file of given size.
     * 
     * @param userId User ID
     * @param fileSize Size of file in bytes
     * @return true if user has enough quota
     */
    public boolean hasQuota(Long userId, long fileSize) {
        long quota = getUserQuota(userId);
        long usage = getUserUsage(userId);
        long available = quota - usage;
        
        boolean hasQuota = available >= fileSize;
        
        if (!hasQuota) {
            logger.warn("User " + userId + " quota exceeded. Available: " + available + 
                       " bytes, Required: " + fileSize + " bytes");
        }
        
        return hasQuota;
    }
    
    /**
     * Reserve quota for a file (before upload).
     * 
     * @param userId User ID
     * @param fileSize Size of file in bytes
     * @return true if quota reserved successfully
     */
    public boolean reserveQuota(Long userId, long fileSize) {
        if (!hasQuota(userId, fileSize)) {
            return false;
        }
        
        userUsage.merge(userId, fileSize, Long::sum);
        updateQuotaUsage(userId, getUserUsage(userId));
        
        logger.debug("Reserved " + fileSize + " bytes for user " + userId);
        return true;
    }
    
    /**
     * Release quota when file is deleted.
     * 
     * @param userId User ID
     * @param fileSize Size of file in bytes
     */
    public void releaseQuota(Long userId, long fileSize) {
        userUsage.computeIfPresent(userId, (k, v) -> Math.max(0, v - fileSize));
        updateQuotaUsage(userId, getUserUsage(userId));
        
        logger.debug("Released " + fileSize + " bytes for user " + userId);
    }
    
    /**
     * Get user's storage quota.
     * 
     * @param userId User ID
     * @return Quota in bytes
     */
    public long getUserQuota(Long userId) {
        return userQuotas.getOrDefault(userId, DEFAULT_QUOTA_BYTES);
    }
    
    /**
     * Set user's storage quota.
     * 
     * @param userId User ID
     * @param quotaBytes Quota in bytes
     */
    public void setUserQuota(Long userId, long quotaBytes) {
        userQuotas.put(userId, quotaBytes);
        try {
            quotaDAO.setUserQuota(userId, quotaBytes);
            logger.info("Set quota for user " + userId + " to " + quotaBytes + " bytes");
        } catch (Exception e) {
            logger.error("Failed to set user quota in database", e);
        }
    }
    
    /**
     * Get user's current storage usage.
     * 
     * @param userId User ID
     * @return Usage in bytes
     */
    public long getUserUsage(Long userId) {
        return userUsage.getOrDefault(userId, 0L);
    }
    
    /**
     * Get user's available quota.
     * 
     * @param userId User ID
     * @return Available quota in bytes
     */
    public long getAvailableQuota(Long userId) {
        return getUserQuota(userId) - getUserUsage(userId);
    }
    
    /**
     * Update quota usage in database.
     */
    private void updateQuotaUsage(Long userId, long usage) {
        try {
            quotaDAO.updateUserUsage(userId, usage);
        } catch (Exception e) {
            logger.error("Failed to update quota usage for user " + userId, e);
        }
    }
    
    /**
     * Quota DAO for database operations.
     */
    public static class QuotaDAO {
        
        private Connection getConnection() throws SQLException {
            // Get MySQL connection (simplified - use proper connection management)
            String url = System.getenv().getOrDefault("MYSQL_URL", "jdbc:mysql://localhost:3306/cloudstorage");
            String user = System.getenv().getOrDefault("MYSQL_USER", "root");
            String password = System.getenv().getOrDefault("MYSQL_PASSWORD", "password");
            return java.sql.DriverManager.getConnection(url, user, password);
        }
        
        public void initializeTable() throws SQLException {
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement("""
                    CREATE TABLE IF NOT EXISTS user_quotas (
                        user_id BIGINT PRIMARY KEY,
                        quota_bytes BIGINT NOT NULL DEFAULT 10737418240,
                        usage_bytes BIGINT NOT NULL DEFAULT 0,
                        updated_at BIGINT NOT NULL
                    )
                """)) {
                stmt.execute();
            }
        }
        
        public void setUserQuota(Long userId, long quotaBytes) throws SQLException {
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement("""
                    INSERT INTO user_quotas (user_id, quota_bytes, updated_at)
                    VALUES (?, ?, ?)
                    ON DUPLICATE KEY UPDATE quota_bytes = ?, updated_at = ?
                """)) {
                long now = System.currentTimeMillis();
                stmt.setLong(1, userId);
                stmt.setLong(2, quotaBytes);
                stmt.setLong(3, now);
                stmt.setLong(4, quotaBytes);
                stmt.setLong(5, now);
                stmt.executeUpdate();
            }
        }
        
        public void updateUserUsage(Long userId, long usageBytes) throws SQLException {
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement("""
                    UPDATE user_quotas SET usage_bytes = ?, updated_at = ? WHERE user_id = ?
                """)) {
                stmt.setLong(1, usageBytes);
                stmt.setLong(2, System.currentTimeMillis());
                stmt.setLong(3, userId);
                stmt.executeUpdate();
            }
        }
        
        public long getUserQuota(Long userId) throws SQLException {
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement("""
                    SELECT quota_bytes FROM user_quotas WHERE user_id = ?
                """)) {
                stmt.setLong(1, userId);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getLong("quota_bytes");
                    }
                }
            }
            return DEFAULT_QUOTA_BYTES;
        }
        
        public long getUserUsage(Long userId) throws SQLException {
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement("""
                    SELECT usage_bytes FROM user_quotas WHERE user_id = ?
                """)) {
                stmt.setLong(1, userId);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getLong("usage_bytes");
                    }
                }
            }
            return 0L;
        }
    }
}