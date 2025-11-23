/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.util;

import javax.crypto.SecretKey;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Base64;

/**
 * Key management service for encryption keys.
 * Stores keys in MySQL database for sharing across file servers.
 * 
 * Current implementation: MySQL-based key storage
 * 
 * Future enhancements:
 * - Key derivation from user password (PBKDF2/Argon2)
 * - Secure key storage (key vault integration)
 * - Key rotation policies
 * - Per-user keys
 */
public class KeyManagementService {
    
    private static final String DB_URL = System.getenv().getOrDefault("MYSQL_URL", 
        "jdbc:mysql://mysql:3306/cloudstorage");
    private static final String DB_USER = System.getenv().getOrDefault("MYSQL_USER", "clouduser");
    private static final String DB_PASSWORD = System.getenv().getOrDefault("MYSQL_PASSWORD", "cloudpass");
    
    /**
     * Get database connection.
     */
    private static Connection getConnection() throws SQLException {
        java.util.Properties props = new java.util.Properties();
        props.setProperty("user", DB_USER);
        props.setProperty("password", DB_PASSWORD);
        props.setProperty("useSSL", "false");
        props.setProperty("serverTimezone", "UTC");
        props.setProperty("allowPublicKeyRetrieval", "true");
        return java.sql.DriverManager.getConnection(DB_URL, props);
    }
    
    /**
     * Initialize encryption keys table.
     */
    public static void initializeTable() {
        try (Connection conn = getConnection()) {
            String sql = """
                CREATE TABLE IF NOT EXISTS encryption_keys (
                    file_id VARCHAR(255) PRIMARY KEY,
                    key_data TEXT NOT NULL,
                    created_at BIGINT NOT NULL,
                    INDEX idx_file_id (file_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
            """;
            conn.createStatement().execute(sql);
        } catch (SQLException e) {
            System.err.println("Failed to initialize encryption_keys table: " + e.getMessage());
        }
    }
    
    /**
     * Generate and store a key for a file.
     * 
     * @param fileId File ID
     * @return Secret key
     */
    public static SecretKey getOrCreateFileKey(String fileId) {
        if (fileId == null || fileId.isEmpty()) {
            throw new IllegalArgumentException("File ID cannot be null");
        }
        
        // Try to get existing key
        SecretKey key = getFileKey(fileId);
        if (key != null) {
            return key;
        }
        
        // Generate new key
        key = AESUtil.generateKey();
        storeFileKey(fileId, key);
        return key;
    }
    
    /**
     * Get key for a file from database.
     * 
     * @param fileId File ID
     * @return Secret key, or null if not found
     */
    public static SecretKey getFileKey(String fileId) {
        try (Connection conn = getConnection()) {
            String sql = "SELECT key_data FROM encryption_keys WHERE file_id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, fileId);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        String keyString = rs.getString("key_data");
                        return stringToKey(keyString);
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("Failed to get encryption key: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * Store a key for a file in database.
     */
    public static void storeFileKey(String fileId, SecretKey key) {
        try (Connection conn = getConnection()) {
            String sql = """
                INSERT INTO encryption_keys (file_id, key_data, created_at)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE key_data = VALUES(key_data)
            """;
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, fileId);
                stmt.setString(2, keyToString(key));
                stmt.setLong(3, System.currentTimeMillis());
                stmt.executeUpdate();
            }
        } catch (SQLException e) {
            System.err.println("Failed to store encryption key: " + e.getMessage());
            throw new RuntimeException("Key storage failed", e);
        }
    }
    
    /**
     * Delete key for a file.
     */
    public static void deleteFileKey(String fileId) {
        try (Connection conn = getConnection()) {
            String sql = "DELETE FROM encryption_keys WHERE file_id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, fileId);
                stmt.executeUpdate();
            }
        } catch (SQLException e) {
            System.err.println("Failed to delete encryption key: " + e.getMessage());
        }
    }
    
    /**
     * Convert key to base64 string for storage.
     */
    public static String keyToString(SecretKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }
    
    /**
     * Convert base64 string to key.
     */
    public static SecretKey stringToKey(String keyString) {
        byte[] keyBytes = Base64.getDecoder().decode(keyString);
        return AESUtil.keyFromBytes(keyBytes);
    }
}