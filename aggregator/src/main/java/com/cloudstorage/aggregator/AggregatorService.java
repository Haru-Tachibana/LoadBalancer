package com.cloudstorage.aggregator;

import com.cloudstorage.aggregator.service.ChunkReassemblyService;
import com.cloudstorage.aggregator.service.ChunkReassemblyServiceImpl;
import com.cloudstorage.common.dto.FileMetadata;
import com.cloudstorage.common.util.LogPublisher;
import com.fasterxml.jackson.databind.ObjectMapper;
import spark.Spark;

import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Properties;

/**
 * Aggregator service for chunk recombination.
 * 
 * Implemented features:
 * - Parallel chunk retrieval from multiple file servers
 * - Chunk validation and integrity checking (CRC32)
 * - Chunk ordering validation
 * - Duplicate chunk detection
 * - Error handling and reporting
 * 
 * Future enhancements:
 * - Streaming reassembly for very large files
 * - Progress tracking for long-running operations
 * - Error recovery with retry logic
 */
public class AggregatorService {
    
    private static final int DEFAULT_PORT = 8090;
    private final ChunkReassemblyService reassemblyService;
    private final ObjectMapper objectMapper;
    private final Map<String, ReassemblyStatus> statusMap = new ConcurrentHashMap<>();
    private final LogPublisher logger;
    
    // MySQL connection info
    private static final String DB_URL = System.getenv().getOrDefault("MYSQL_URL", 
        "jdbc:mysql://mysql:3306/cloudstorage");
    private static final String DB_USER = System.getenv().getOrDefault("MYSQL_USER", "clouduser");
    private static final String DB_PASSWORD = System.getenv().getOrDefault("MYSQL_PASSWORD", "cloudpass");
    
    public AggregatorService() {
        this.reassemblyService = new ChunkReassemblyServiceImpl();
        this.objectMapper = new ObjectMapper();
        
        // Initialize centralized logging
        String mqttBroker = System.getenv().getOrDefault("MQTT_BROKER", "tcp://mqtt-broker:1883");
        this.logger = new LogPublisher("aggregator", mqttBroker);
        this.logger.info("Aggregator Service initialized");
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
        return DriverManager.getConnection(DB_URL, props);
    }
    
    /**
     * Reassembly status tracking.
     */
    private static class ReassemblyStatus {
        String fileId;
        String status; // "pending", "in_progress", "completed", "failed"
        int chunksRetrieved;
        int totalChunks;
        String errorMessage;
        long startTime;
        long endTime;
        
        ReassemblyStatus(String fileId, int totalChunks) {
            this.fileId = fileId;
            this.status = "pending";
            this.totalChunks = totalChunks;
            this.chunksRetrieved = 0;
            this.startTime = System.currentTimeMillis();
        }
    }
    
    /**
     * Start the aggregator HTTP server.
     */
    public void start() {
        Spark.port(DEFAULT_PORT);
        
        // Health check endpoint
        Spark.get("/health", (req, res) -> {
            res.type("application/json");
            return "{\"status\":\"healthy\"}";
        });
        
        // Reassemble file from chunks
        Spark.post("/api/reassemble", (req, res) -> {
            try {
                // Parse FileMetadata from request body
                FileMetadata metadata = objectMapper.readValue(req.body(), FileMetadata.class);
                
                logger.info("File reassembly started", Map.of(
                    "fileId", metadata.getFileId(),
                    "filename", metadata.getFilename(),
                    "chunks", metadata.getChunkIds() != null ? metadata.getChunkIds().size() : 0
                ));
                
                // Track status
                ReassemblyStatus status = new ReassemblyStatus(
                    metadata.getFileId(), 
                    metadata.getChunkIds() != null ? metadata.getChunkIds().size() : 0
                );
                status.status = "in_progress";
                statusMap.put(metadata.getFileId(), status);
                
                try {
                    // Reassemble file (retrieves chunks, validates, combines)
                    byte[] fileData = reassemblyService.reassembleFile(metadata);
                    
                    // Update status
                    status.status = "completed";
                    status.chunksRetrieved = status.totalChunks;
                    status.endTime = System.currentTimeMillis();
                    
                    // Return file data as binary
                    res.type("application/octet-stream");
                    res.header("Content-Disposition", "attachment; filename=\"" + metadata.getFilename() + "\"");
                    res.header("Content-Length", String.valueOf(fileData.length));
                    
                    return fileData;
                } catch (Exception e) {
                    status.status = "failed";
                    status.errorMessage = e.getMessage();
                    status.endTime = System.currentTimeMillis();
                    throw e;
                }
            } catch (IllegalArgumentException e) {
                res.status(400);
                res.type("application/json");
                return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
            } catch (Exception e) {
                res.status(500);
                res.type("application/json");
                return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
            }
        });
        
        // Reassembly status endpoint
        Spark.get("/api/reassemble/:fileId/status", (req, res) -> {
            res.type("application/json");
            String fileId = req.params(":fileId");
            ReassemblyStatus status = statusMap.get(fileId);
            if (status == null) {
                res.status(404);
                return "{\"fileId\":\"" + fileId + "\",\"status\":\"not_found\"}";
            }
            return String.format(
                "{\"fileId\":\"%s\",\"status\":\"%s\",\"chunksRetrieved\":%d,\"totalChunks\":%d,\"errorMessage\":%s,\"duration\":%d}",
                status.fileId,
                status.status,
                status.chunksRetrieved,
                status.totalChunks,
                status.errorMessage != null ? "\"" + status.errorMessage + "\"" : "null",
                status.endTime > 0 ? (status.endTime - status.startTime) : (System.currentTimeMillis() - status.startTime)
            );
        });
        
        // Validate chunk integrity endpoint
        Spark.post("/api/validate", (req, res) -> {
            res.type("application/json");
            try {
                FileMetadata metadata = objectMapper.readValue(req.body(), FileMetadata.class);
                if (metadata == null || metadata.getChunkIds() == null) {
                    res.status(400);
                    return "{\"status\":\"error\",\"message\":\"Invalid metadata\"}";
                }
                
                // Validate chunks exist in database
                List<Map<String, Object>> chunkInfo = new ArrayList<>();
                try (Connection conn = getConnection()) {
                    String sql = "SELECT chunk_id, sequence_number, size, checksum, server_id FROM chunk_metadata WHERE file_id = ? ORDER BY sequence_number";
                    try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                        stmt.setString(1, metadata.getFileId());
                        try (ResultSet rs = stmt.executeQuery()) {
                            while (rs.next()) {
                                Map<String, Object> chunk = new HashMap<>();
                                chunk.put("chunkId", rs.getString("chunk_id"));
                                chunk.put("sequenceNumber", rs.getInt("sequence_number"));
                                chunk.put("size", rs.getInt("size"));
                                chunk.put("checksum", rs.getLong("checksum"));
                                chunk.put("serverId", rs.getString("server_id"));
                                chunkInfo.add(chunk);
                            }
                        }
                    }
                }
                
                boolean valid = chunkInfo.size() == metadata.getChunkIds().size();
                return String.format(
                    "{\"status\":\"%s\",\"fileId\":\"%s\",\"expectedChunks\":%d,\"foundChunks\":%d,\"chunks\":%s}",
                    valid ? "valid" : "invalid",
                    metadata.getFileId(),
                    metadata.getChunkIds().size(),
                    chunkInfo.size(),
                    objectMapper.writeValueAsString(chunkInfo)
                );
            } catch (Exception e) {
                res.status(500);
                return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
            }
        });
        
        // List chunks for a file endpoint
        Spark.get("/api/chunks/:fileId", (req, res) -> {
            res.type("application/json");
            String fileId = req.params(":fileId");
            try {
                List<Map<String, Object>> chunks = new ArrayList<>();
                try (Connection conn = getConnection()) {
                    String sql = "SELECT chunk_id, sequence_number, size, checksum, server_id, created_at FROM chunk_metadata WHERE file_id = ? ORDER BY sequence_number";
                    try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                        stmt.setString(1, fileId);
                        try (ResultSet rs = stmt.executeQuery()) {
                            while (rs.next()) {
                                Map<String, Object> chunk = new HashMap<>();
                                chunk.put("chunkId", rs.getString("chunk_id"));
                                chunk.put("sequenceNumber", rs.getInt("sequence_number"));
                                chunk.put("size", rs.getInt("size"));
                                chunk.put("checksum", rs.getLong("checksum"));
                                chunk.put("serverId", rs.getString("server_id"));
                                chunk.put("createdAt", rs.getLong("created_at"));
                                chunks.add(chunk);
                            }
                        }
                    }
                }
                return String.format(
                    "{\"fileId\":\"%s\",\"chunks\":%s,\"count\":%d}",
                    fileId,
                    objectMapper.writeValueAsString(chunks),
                    chunks.size()
                );
            } catch (Exception e) {
                res.status(500);
                return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
            }
        });
        
        // List files for a user endpoint (for database synchronization)
        Spark.get("/api/files/:userId", (req, res) -> {
            res.type("application/json");
            String userIdStr = req.params(":userId");
            try {
                Long userId = Long.parseLong(userIdStr);
                List<Map<String, Object>> files = new ArrayList<>();
                try (Connection conn = getConnection()) {
                    String sql = """
                        SELECT file_id, filename, owner_id, size, chunk_count, checksum, 
                               uploaded_at, modified_at, mime_type
                        FROM file_metadata 
                        WHERE owner_id = ?
                        ORDER BY modified_at DESC
                    """;
                    try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                        stmt.setLong(1, userId);
                        try (ResultSet rs = stmt.executeQuery()) {
                            while (rs.next()) {
                                Map<String, Object> file = new HashMap<>();
                                file.put("fileId", rs.getString("file_id"));
                                file.put("filename", rs.getString("filename"));
                                file.put("ownerId", rs.getLong("owner_id"));
                                file.put("size", rs.getLong("size"));
                                file.put("chunkCount", rs.getInt("chunk_count"));
                                file.put("checksum", rs.getLong("checksum"));
                                file.put("uploadedAt", rs.getLong("uploaded_at"));
                                file.put("modifiedAt", rs.getLong("modified_at"));
                                file.put("mimeType", rs.getString("mime_type"));
                                
                                // Get chunk IDs
                                String fileId = rs.getString("file_id");
                                List<String> chunkIds = new ArrayList<>();
                                String chunkSql = "SELECT chunk_id FROM chunk_metadata WHERE file_id = ? ORDER BY sequence_number";
                                try (PreparedStatement chunkStmt = conn.prepareStatement(chunkSql)) {
                                    chunkStmt.setString(1, fileId);
                                    try (ResultSet chunkRs = chunkStmt.executeQuery()) {
                                        while (chunkRs.next()) {
                                            chunkIds.add(chunkRs.getString("chunk_id"));
                                        }
                                    }
                                }
                                file.put("chunkIds", chunkIds);
                                files.add(file);
                            }
                        }
                    }
                }
                return objectMapper.writeValueAsString(files);
            } catch (Exception e) {
                res.status(500);
                return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
            }
        });
        
        System.out.println("Aggregator Service started on port " + DEFAULT_PORT);
    }
    
    public static void main(String[] args) {
        AggregatorService service = new AggregatorService();
        service.start();
    }
}
