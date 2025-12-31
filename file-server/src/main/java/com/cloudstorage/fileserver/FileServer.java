package com.cloudstorage.fileserver;

import com.cloudstorage.common.dto.FileChunk;
import com.cloudstorage.common.util.LogPublisher;
import com.cloudstorage.fileserver.service.ChunkStorageService;
import com.cloudstorage.fileserver.service.ChunkStorageServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import spark.Spark;

import java.util.Map;

/**
 * File server for chunk storage (template module used by 4 containers).
 * 
 * Implemented features:
 * - Persistent storage to disk/database (MySQL + file system)
 * - AES-GCM encryption at rest
 * - CRC32 integrity verification
 * - Health check endpoint
 * 
 * Future enhancements:
 * - Chunk replication
 * - Chunk deduplication
 * - Storage quota management
 * - Chunk expiration policies
 * - Storage metrics and analytics
 */
public class FileServer {
    
    private static final int DEFAULT_PORT = 8081;
    private final ChunkStorageService storageService;
    private final ObjectMapper objectMapper;
    private final String serverId;
    private final LogPublisher logger;
    
    public FileServer() {
        this.storageService = new ChunkStorageServiceImpl();
        this.objectMapper = new ObjectMapper();
        this.serverId = generateServerId();
        
        // Initialize centralized logging
        String mqttBroker = System.getenv().getOrDefault("MQTT_BROKER", "tcp://mqtt-broker:1883");
        this.logger = new LogPublisher(serverId, mqttBroker);
        this.logger.info("File Server initialized", Map.of("serverId", serverId));
    }
    
    /**
     * Generate unique server ID for this instance.
     */
    private String generateServerId() {
        String serverId = System.getenv("SERVER_ID");
        if (serverId != null && !serverId.isEmpty()) {
            return serverId;
        }
        int port = getPort();
        return "file-server-" + port;
    }
    
    /**
     * Get server port from environment or use default.
     */
    private int getPort() {
        String portStr = System.getenv("SERVER_PORT");
        if (portStr != null && !portStr.isEmpty()) {
            try {
                return Integer.parseInt(portStr);
            } catch (NumberFormatException e) {
                System.err.println("Invalid SERVER_PORT: " + portStr + ", using default: " + DEFAULT_PORT);
            }
        }
        return DEFAULT_PORT;
    }
    
    /**
     * Start the file server HTTP service.
     */
    public void start() {
        int port = getPort();
        Spark.port(port);
        
        // Health check endpoint - verifies storage is initialized
        Spark.get("/health", (req, res) -> {
            res.type("application/json");
            if (storageService.isInitialized()) {
                return "{\"status\":\"healthy\",\"serverId\":\"" + serverId + "\"}";
            } else {
                res.status(503); // Service Unavailable
                return "{\"status\":\"initializing\",\"serverId\":\"" + serverId + "\",\"message\":\"Storage not yet initialized\"}";
            }
        });
        
        // Save chunk endpoint (MVP)
        Spark.post("/api/chunk", (req, res) -> {
            res.type("application/json");
            
            try {
                FileChunk chunk = objectMapper.readValue(req.body(), FileChunk.class);
                
                logger.info("Chunk upload received", Map.of(
                    "fileId", chunk.getFileId(),
                    "sequenceNumber", chunk.getSequenceNumber() != null ? chunk.getSequenceNumber() : 0,
                    "size", chunk.getData() != null ? chunk.getData().length : 0
                ));
                
                // Set server ID for this chunk
                chunk.setServerId(serverId);
                
                // Save to persistent storage (includes validation and checksum calculation)
                String chunkId = storageService.saveChunk(chunk);
                
                return "{\"status\":\"success\",\"chunkId\":\"" + chunkId + "\",\"serverId\":\"" + serverId + "\"}";
            } catch (Exception e) {
                res.status(500);
                System.err.println("Error saving chunk: " + e.getMessage());
                e.printStackTrace();
                // Escape JSON special characters in error message
                String errorMsg = e.getMessage() != null ? e.getMessage().replace("\"", "\\\"").replace("\n", " ").replace("\r", " ") : "Unknown error";
                return "{\"status\":\"error\",\"message\":\"" + errorMsg + "\"}";
            }
        });
        
        // Get chunk endpoint (MVP)
        Spark.get("/api/chunk/:chunkId", (req, res) -> {
            res.type("application/json");
            
            try {
                String chunkId = req.params(":chunkId");
                
                // Retrieve chunk from persistent storage (includes integrity validation)
                FileChunk chunk = storageService.getChunk(chunkId);
                
                if (chunk == null) {
                    res.status(404);
                    return "{\"status\":\"not_found\",\"message\":\"Chunk not found\"}";
                }
                
                return objectMapper.writeValueAsString(chunk);
            } catch (Exception e) {
                res.status(500);
                return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
            }
        });
        
        // Delete chunk endpoint
        Spark.delete("/api/chunk/:chunkId", (req, res) -> {
            res.type("application/json");
            
            try {
                String chunkId = req.params(":chunkId");
                
                boolean deleted = storageService.deleteChunk(chunkId);
                
                if (deleted) {
                    return "{\"status\":\"success\",\"message\":\"Chunk deleted\",\"chunkId\":\"" + chunkId + "\"}";
                } else {
                    res.status(404);
                    return "{\"status\":\"not_found\",\"message\":\"Chunk not found\"}";
                }
            } catch (Exception e) {
                res.status(500);
                return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
            }
        });
        
        System.out.println("File Server started on port " + port + " (ID: " + serverId + ")");
    }
    
    public static void main(String[] args) {
        FileServer server = new FileServer();
        server.start();
    }
}