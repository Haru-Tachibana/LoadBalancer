package com.cloudstorage.fileserver.service;

import com.cloudstorage.common.dto.FileChunk;

import java.sql.*;
import java.util.Properties;

/**
 * Data Access Object for chunk metadata in MySQL database.
 * Uses PreparedStatement for all queries to prevent SQL injection.
 */
public class ChunkDAO {
    
    private static final String DB_URL = System.getenv().getOrDefault("MYSQL_URL", 
        "jdbc:mysql://mysql:3306/cloudstorage");
    private static final String DB_USER = System.getenv().getOrDefault("MYSQL_USER", "clouduser");
    private static final String DB_PASSWORD = System.getenv().getOrDefault("MYSQL_PASSWORD", "cloudpass");
    
    /**
     * Get database connection.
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
     * Initialize chunk metadata table if it doesn't exist.
     */
    public void initializeTable() {
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {
            
            // Test connection first
            stmt.execute("SELECT 1");
            System.out.println("MySQL connection successful");
            
            // Create chunk_metadata table
            String sql = """
                CREATE TABLE IF NOT EXISTS chunk_metadata (
                    chunk_id VARCHAR(255) PRIMARY KEY,
                    file_id VARCHAR(255) NOT NULL,
                    sequence_number INT NOT NULL,
                    size INT NOT NULL,
                    checksum BIGINT,
                    server_id VARCHAR(255) NOT NULL,
                    created_at BIGINT NOT NULL,
                    file_path VARCHAR(500) NOT NULL,
                    INDEX idx_file_id (file_id),
                    INDEX idx_server_id (server_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
            """;
            stmt.execute(sql);
            System.out.println("chunk_metadata table created/verified");
            
            // Migrate existing table: add file_path column if it doesn't exist
            try {
                // Check if file_path column exists by querying information_schema
                String checkColumnSql = """
                    SELECT COUNT(*) FROM information_schema.COLUMNS 
                    WHERE TABLE_SCHEMA = DATABASE() 
                    AND TABLE_NAME = 'chunk_metadata' 
                    AND COLUMN_NAME = 'file_path'
                """;
                try (ResultSet rs = stmt.executeQuery(checkColumnSql)) {
                    if (rs.next() && rs.getInt(1) == 0) {
                        // Column doesn't exist, add it
                        System.out.println("Adding file_path column to existing chunk_metadata table...");
                        // Add as nullable first, then update existing rows, then make NOT NULL
                        stmt.execute("ALTER TABLE chunk_metadata ADD COLUMN file_path VARCHAR(500) NULL");
                        // Update any existing rows (should be empty, but just in case)
                        stmt.execute("UPDATE chunk_metadata SET file_path = CONCAT('/app/storage/chunks/', chunk_id) WHERE file_path IS NULL");
                        // Make it NOT NULL
                        stmt.execute("ALTER TABLE chunk_metadata MODIFY COLUMN file_path VARCHAR(500) NOT NULL");
                        System.out.println("file_path column added successfully");
                    }
                }
            } catch (SQLException e) {
                // If information_schema query fails, try the simple approach
                System.err.println("Warning: Could not check for file_path column: " + e.getMessage());
                // Try to add it anyway - will fail if it already exists, which is fine
                try {
                    stmt.execute("ALTER TABLE chunk_metadata ADD COLUMN file_path VARCHAR(500) NOT NULL DEFAULT ''");
                    System.out.println("file_path column added successfully");
                } catch (SQLException e2) {
                    if (!e2.getMessage().contains("Duplicate column name")) {
                        throw e2;
                    }
                    // Column already exists, that's fine
                }
            }
            
            // Remove foreign key constraint if it exists (allows chunks to be uploaded before file metadata)
            try {
                // Check if foreign key constraint exists
                String checkFkSql = """
                    SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS 
                    WHERE TABLE_SCHEMA = DATABASE() 
                    AND TABLE_NAME = 'chunk_metadata' 
                    AND CONSTRAINT_TYPE = 'FOREIGN KEY'
                    AND CONSTRAINT_NAME LIKE '%file_id%'
                """;
                try (ResultSet rs = stmt.executeQuery(checkFkSql)) {
                    if (rs.next()) {
                        String fkName = rs.getString("CONSTRAINT_NAME");
                        System.out.println("Removing foreign key constraint: " + fkName);
                        stmt.execute("ALTER TABLE chunk_metadata DROP FOREIGN KEY " + fkName);
                        System.out.println("Foreign key constraint removed successfully");
                    }
                }
            } catch (SQLException e) {
                // Foreign key might not exist, which is fine
                System.out.println("No foreign key constraint to remove (or already removed)");
            }
            
            // Initialize encryption keys table
            com.cloudstorage.common.util.KeyManagementService.initializeTable();
            System.out.println("Encryption keys table initialized");
            
            System.out.println("Chunk metadata table initialized successfully");
            
        } catch (SQLException e) {
            System.err.println("Failed to initialize chunk_metadata table: " + e.getMessage());
            System.err.println("Connection URL: " + DB_URL);
            System.err.println("User: " + DB_USER);
            e.printStackTrace();
            throw new RuntimeException("Database initialization failed: " + e.getMessage(), e);
        }
    }
    
    /**
     * Save chunk metadata to database.
     */
    public void saveChunkMetadata(FileChunk chunk, String filePath) throws SQLException {
        String sql = """
            INSERT INTO chunk_metadata 
            (chunk_id, file_id, sequence_number, size, checksum, server_id, created_at, file_path)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE
            file_id = VALUES(file_id),
            sequence_number = VALUES(sequence_number),
            size = VALUES(size),
            checksum = VALUES(checksum),
            server_id = VALUES(server_id),
            created_at = VALUES(created_at),
            file_path = VALUES(file_path)
        """;
        
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, chunk.getChunkId());
            stmt.setString(2, chunk.getFileId());
            stmt.setInt(3, chunk.getSequenceNumber());
            stmt.setInt(4, chunk.getSize());
            stmt.setLong(5, chunk.getChecksum() != null ? chunk.getChecksum() : 0);
            stmt.setString(6, chunk.getServerId());
            stmt.setLong(7, System.currentTimeMillis());
            stmt.setString(8, filePath);
            
            stmt.executeUpdate();
        }
    }
    
    /**
     * Load chunk metadata from database.
     */
    public ChunkMetadata loadChunkMetadata(String chunkId) throws SQLException {
        String sql = "SELECT chunk_id, file_id, sequence_number, size, checksum, server_id, file_path " +
                     "FROM chunk_metadata WHERE chunk_id = ?";
        
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, chunkId);
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return new ChunkMetadata(
                        rs.getString("chunk_id"),
                        rs.getString("file_id"),
                        rs.getInt("sequence_number"),
                        rs.getInt("size"),
                        rs.getLong("checksum"),
                        rs.getString("server_id"),
                        rs.getString("file_path")
                    );
                }
            }
        }
        return null;
    }
    
    /**
     * Delete chunk metadata from database.
     */
    public boolean deleteChunkMetadata(String chunkId) throws SQLException {
        String sql = "DELETE FROM chunk_metadata WHERE chunk_id = ?";
        
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, chunkId);
            return stmt.executeUpdate() > 0;
        }
    }
    
    /**
     * Chunk metadata record.
     */
    public static class ChunkMetadata {
        private final String chunkId;
        private final String fileId;
        private final int sequenceNumber;
        private final int size;
        private final long checksum;
        private final String serverId;
        private final String filePath;
        
        public ChunkMetadata(String chunkId, String fileId, int sequenceNumber, 
                           int size, long checksum, String serverId, String filePath) {
            this.chunkId = chunkId;
            this.fileId = fileId;
            this.sequenceNumber = sequenceNumber;
            this.size = size;
            this.checksum = checksum;
            this.serverId = serverId;
            this.filePath = filePath;
        }
        
        public String getChunkId() { return chunkId; }
        public String getFileId() { return fileId; }
        public int getSequenceNumber() { return sequenceNumber; }
        public int getSize() { return size; }
        public long getChecksum() { return checksum; }
        public String getServerId() { return serverId; }
        public String getFilePath() { return filePath; }
    }
}