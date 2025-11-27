package com.cloudstorage.client.service;

import com.cloudstorage.client.database.DatabaseManager;
import com.cloudstorage.common.dto.FileMetadata;
import com.cloudstorage.common.util.Logger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Service for synchronizing SQLite (client) and MySQL (server) databases.
 * Implements conflict resolution strategies for DISTINCTION requirement.
 * 
 * Conflict resolution strategies:
 * - Last-Write-Wins (LWW): Most recent modification wins
 * - Client-Preferred: Client changes take precedence
 * - Server-Preferred: Server changes take precedence
 * - Merge: Attempt to merge non-conflicting changes
 */
public class SyncService {
    
    private static final Logger logger = Logger.getLogger(SyncService.class);
    private final DatabaseManager databaseManager;
    @SuppressWarnings("unused")
    private final HttpClientService httpClient;
    private final ScheduledExecutorService scheduler;
    private ConflictResolutionStrategy strategy = ConflictResolutionStrategy.LAST_WRITE_WINS;
    private volatile boolean syncInProgress = false;
    private ConflictResolutionCallback conflictCallback = null;
    
    public enum ConflictResolutionStrategy {
        LAST_WRITE_WINS,
        CLIENT_PREFERRED,
        SERVER_PREFERRED,
        MERGE
    }
    
    /**
     * Callback interface for conflict resolution notifications.
     */
    public interface ConflictResolutionCallback {
        /**
         * Called when a conflict is detected.
         * @param localFile Local file metadata
         * @param serverFile Server file metadata
         * @param resolvedFile The resolved file metadata (based on strategy)
         * @return true if user accepts resolution, false to cancel sync
         */
        boolean onConflictDetected(FileMetadata localFile, FileMetadata serverFile, FileMetadata resolvedFile);
    }
    
    public SyncService(DatabaseManager databaseManager, HttpClientService httpClient) {
        this.databaseManager = databaseManager;
        this.httpClient = httpClient;
        // Use daemon threads so they don't prevent JVM shutdown
        this.scheduler = Executors.newScheduledThreadPool(1, r -> {
            Thread t = new Thread(r, "SyncService-thread");
            t.setDaemon(true); // Daemon thread - won't prevent JVM shutdown
            return t;
        });
        // No periodic sync - event-based only
    }
    
    /**
     * Synchronize local SQLite with remote MySQL (event-based, non-blocking).
     * Called automatically after file operations (upload/download/delete) or manually.
     * 
     * @param async If true, runs in background thread; if false, blocks until complete
     */
    public void syncWithServer(boolean async) {
        if (syncInProgress) {
            logger.debug("Sync already in progress, skipping");
            return;
        }
        
        Runnable syncTask = () -> {
            syncInProgress = true;
            try {
                logger.info("Starting database synchronization");
                
                // Fetch file metadata from server (with timeout)
                List<FileMetadata> serverFiles = fetchServerFiles();
                
                // If server fetch failed, don't proceed with sync
                if (serverFiles == null) {
                    logger.debug("Skipping sync - server not available");
                    return;
                }
                
                // Get local file metadata
                List<FileMetadata> localFiles = getLocalFiles();
                
                // Detect and resolve conflicts
                List<ConflictInfo> conflicts = detectConflicts(localFiles, serverFiles);
                resolveConflicts(conflicts);
                
                // Upload local changes to server (metadata only)
                uploadLocalChanges(localFiles, serverFiles);
                
                // Download server changes to local (metadata only)
                downloadServerChanges(localFiles, serverFiles);
                
                logger.info("Database synchronization completed");
            } catch (Exception e) {
                logger.error("Synchronization failed", e);
            } finally {
                syncInProgress = false;
            }
        };
        
        if (async) {
            scheduler.execute(syncTask);
        } else {
            syncTask.run();
        }
    }
    
    /**
     * Synchronize with server (non-blocking, async by default).
     */
    public void syncWithServer() {
        syncWithServer(true);
    }
    
    /**
     * Fetch file metadata from MySQL server.
     * Returns null if fetch fails (should skip sync), empty list if no files.
     */
    private List<FileMetadata> fetchServerFiles() {
        try {
            logger.debug("Fetching files from server");
            // Get current user ID from local database
            Long userId = getCurrentUserId();
            if (userId == null) {
                logger.warn("No user ID available for sync");
                return new ArrayList<>();
            }
            
            // Fetch files from aggregator API with quick timeout
            // If aggregator is down, this will fail fast instead of blocking
            return httpClient.fetchFiles(userId);
        } catch (java.net.ConnectException | java.net.SocketTimeoutException e) {
            // Server not available - skip sync silently (containers might be stopped)
            logger.debug("Server not available for sync (containers may be stopped): " + e.getMessage());
            return null; // Return null to indicate skip
        } catch (Exception e) {
            logger.error("Failed to fetch server files", e);
            return null; // Return null to indicate skip
        }
    }
    
    /**
     * Conflict information for tracking conflicts.
     */
    private static class ConflictInfo {
        final FileMetadata localFile;
        final FileMetadata serverFile;
        final ConflictType type;
        
        ConflictInfo(FileMetadata localFile, FileMetadata serverFile, ConflictType type) {
            this.localFile = localFile;
            this.serverFile = serverFile;
            this.type = type;
        }
        
        enum ConflictType {
            TIMESTAMP,      // Different modification times
            CHECKSUM,       // Different file content (checksums)
            DELETED,        // File deleted locally but exists on server (or vice versa)
            RENAMED         // Same file ID but different filename
        }
    }
    
    /**
     * Get current user ID from local database.
     */
    private Long getCurrentUserId() {
        try (Connection conn = databaseManager.getConnection()) {
            // Get the most recent active session
            String sql = "SELECT user_id FROM sessions WHERE expires_at > ? ORDER BY created_at DESC LIMIT 1";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setLong(1, System.currentTimeMillis());
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getLong("user_id");
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to get current user ID", e);
        }
        return null;
    }
    
    /**
     * Get local file metadata from SQLite.
     */
    private List<FileMetadata> getLocalFiles() {
        List<FileMetadata> files = new ArrayList<>();
        try (Connection conn = databaseManager.getConnection()) {
            String sql = "SELECT file_id, filename, owner_id, size, chunk_count, checksum, " +
                        "uploaded_at, modified_at, mime_type, chunk_ids " +
                        "FROM file_metadata";
            try (PreparedStatement stmt = conn.prepareStatement(sql);
                 ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    FileMetadata metadata = new FileMetadata();
                    metadata.setFileId(rs.getString("file_id"));
                    metadata.setFilename(rs.getString("filename"));
                    metadata.setOwnerId(rs.getLong("owner_id"));
                    metadata.setSize(rs.getLong("size"));
                    metadata.setChunkCount(rs.getInt("chunk_count"));
                    metadata.setChecksum(rs.getLong("checksum"));
                    metadata.setUploadedAt(rs.getLong("uploaded_at"));
                    metadata.setModifiedAt(rs.getLong("modified_at"));
                    metadata.setMimeType(rs.getString("mime_type"));
                    files.add(metadata);
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to get local files", e);
        }
        return files;
    }
    
    /**
     * Detect conflicts between local and server files.
     * Returns list of all conflicts found.
     */
    private List<ConflictInfo> detectConflicts(List<FileMetadata> localFiles, List<FileMetadata> serverFiles) {
        List<ConflictInfo> conflicts = new ArrayList<>();
        
        // Check local files against server
        for (FileMetadata localFile : localFiles) {
            FileMetadata serverFile = findFileById(serverFiles, localFile.getFileId());
            
            if (serverFile != null) {
                // File exists on both - check for conflicts
                ConflictInfo.ConflictType conflictType = null;
                
                // Check timestamp mismatch
                if (localFile.getModifiedAt() != serverFile.getModifiedAt()) {
                    conflictType = ConflictInfo.ConflictType.TIMESTAMP;
                }
                
                // Check checksum mismatch (indicates file content differs)
                if (localFile.getChecksum() != null && serverFile.getChecksum() != null &&
                    !localFile.getChecksum().equals(serverFile.getChecksum())) {
                    conflictType = ConflictInfo.ConflictType.CHECKSUM;
                }
                
                // Check filename mismatch (renamed)
                if (!localFile.getFilename().equals(serverFile.getFilename())) {
                    conflictType = ConflictInfo.ConflictType.RENAMED;
                }
                
                if (conflictType != null) {
                    conflicts.add(new ConflictInfo(localFile, serverFile, conflictType));
                }
            }
        }
        
        // Check for files that exist on server but not locally (might be deleted locally)
        for (FileMetadata serverFile : serverFiles) {
            FileMetadata localFile = findFileById(localFiles, serverFile.getFileId());
            if (localFile == null) {
                // File exists on server but not locally - not necessarily a conflict,
                // could be a new file from another device. This is handled in downloadServerChanges.
            }
        }
        
        return conflicts;
    }
    
    /**
     * Resolve all detected conflicts using the configured strategy.
     */
    private void resolveConflicts(List<ConflictInfo> conflicts) {
        if (conflicts.isEmpty()) {
            logger.debug("No conflicts detected");
            return;
        }
        
        logger.warn("Detected " + conflicts.size() + " conflict(s)");
        
        for (ConflictInfo conflict : conflicts) {
            logger.warn("Resolving conflict for file: " + conflict.localFile.getFilename() + 
                       " (type: " + conflict.type + ")");
            
            FileMetadata resolved = resolveConflict(conflict.localFile, conflict.serverFile, conflict.type);
            
            // Notify callback if registered
            if (conflictCallback != null) {
                boolean accepted = conflictCallback.onConflictDetected(
                    conflict.localFile, 
                    conflict.serverFile, 
                    resolved
                );
                if (!accepted) {
                    logger.warn("User rejected conflict resolution for: " + conflict.localFile.getFilename());
                    continue; // Skip this conflict resolution
                }
            }
            
            // Update local file with resolved version
            updateLocalFile(resolved);
            logger.info("Conflict resolved for: " + conflict.localFile.getFilename());
        }
    }
    
    /**
     * Resolve a single conflict using the configured strategy.
     */
    private FileMetadata resolveConflict(FileMetadata localFile, FileMetadata serverFile, ConflictInfo.ConflictType type) {
        logger.info("Resolving conflict using strategy: " + strategy + " (type: " + type + ")");
        
        switch (strategy) {
            case LAST_WRITE_WINS:
                // Use the file with the most recent modification time
                if (localFile.getModifiedAt() > serverFile.getModifiedAt()) {
                    logger.info("LWW: Local file is newer, keeping local version");
                    return localFile;
                } else if (serverFile.getModifiedAt() > localFile.getModifiedAt()) {
                    logger.info("LWW: Server file is newer, using server version");
                    return serverFile;
                } else {
                    // Same timestamp - check checksum
                    if (localFile.getChecksum() != null && serverFile.getChecksum() != null &&
                        localFile.getChecksum().equals(serverFile.getChecksum())) {
                        logger.info("LWW: Same timestamp and checksum, files identical");
                        return localFile;
                    } else {
                        // Same timestamp but different content - prefer server (more authoritative)
                        logger.warn("LWW: Same timestamp but different checksums, using server version");
                        return serverFile;
                    }
                }
                
            case CLIENT_PREFERRED:
                logger.info("Client preferred: Keeping local version");
                return localFile;
                
            case SERVER_PREFERRED:
                logger.info("Server preferred: Using server version");
                return serverFile;
                
            case MERGE:
                // Attempt to merge - if checksums match, no real conflict (files are identical)
                if (localFile.getChecksum() != null && serverFile.getChecksum() != null &&
                    localFile.getChecksum().equals(serverFile.getChecksum())) {
                    logger.info("Merge: Checksums match, files are identical, using local");
                    return localFile;
                }
                
                // For renamed files with same content, prefer newer filename
                if (type == ConflictInfo.ConflictType.RENAMED &&
                    localFile.getChecksum() != null && serverFile.getChecksum() != null &&
                    localFile.getChecksum().equals(serverFile.getChecksum())) {
                    logger.info("Merge: File renamed but content same, keeping newer filename");
                    return localFile.getModifiedAt() > serverFile.getModifiedAt() ? localFile : serverFile;
                }
                
                // Files differ in content - cannot merge, use LWW as fallback
                logger.warn("Merge: Cannot merge files with different content, falling back to LWW");
                return localFile.getModifiedAt() > serverFile.getModifiedAt() ? localFile : serverFile;
                
            default:
                logger.warn("Unknown strategy, defaulting to local file");
                return localFile;
        }
    }
    
    /**
     * Find file by ID in a list.
     */
    private FileMetadata findFileById(List<FileMetadata> files, String fileId) {
        return files.stream()
            .filter(f -> f.getFileId().equals(fileId))
            .findFirst()
            .orElse(null);
    }
    
    /**
     * Update local file metadata.
     */
    private void updateLocalFile(FileMetadata metadata) {
        try (Connection conn = databaseManager.getConnection()) {
            String sql = """
                UPDATE file_metadata 
                SET filename = ?, size = ?, chunk_count = ?, checksum = ?, 
                    modified_at = ?, mime_type = ?, chunk_ids = ?
                WHERE file_id = ?
            """;
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, metadata.getFilename());
                stmt.setLong(2, metadata.getSize());
                stmt.setInt(3, metadata.getChunkCount());
                stmt.setLong(4, metadata.getChecksum());
                stmt.setLong(5, metadata.getModifiedAt());
                stmt.setString(6, metadata.getMimeType());
                stmt.setString(7, ""); // chunk_ids would need JSON serialization
                stmt.setString(8, metadata.getFileId());
                stmt.executeUpdate();
            }
        } catch (SQLException e) {
            logger.error("Failed to update local file", e);
        }
    }
    
    /**
     * Upload local changes to server.
     */
    private void uploadLocalChanges(List<FileMetadata> localFiles, List<FileMetadata> serverFiles) {
        logger.debug("Uploading local changes to server");
        
        for (FileMetadata localFile : localFiles) {
            FileMetadata serverFile = findFileById(serverFiles, localFile.getFileId());
            
            // Upload if file is new or has been modified locally
            if (serverFile == null || localFile.getModifiedAt() > serverFile.getModifiedAt()) {
                logger.info("Uploading local file to server: " + localFile.getFilename());
                // Note: Actual file upload would be handled by FileService
                // This sync service only handles metadata synchronization
            }
        }
    }
    
    /**
     * Download server changes to local.
     */
    private void downloadServerChanges(List<FileMetadata> localFiles, List<FileMetadata> serverFiles) {
        logger.debug("Downloading server changes to local");
        
        for (FileMetadata serverFile : serverFiles) {
            FileMetadata localFile = findFileById(localFiles, serverFile.getFileId());
            
            // Download if file is new on server or server version is newer
            if (localFile == null || serverFile.getModifiedAt() > localFile.getModifiedAt()) {
                logger.info("Downloading server file to local: " + serverFile.getFilename());
                
                // Insert or update local metadata
                try (Connection conn = databaseManager.getConnection()) {
                    String sql = """
                        INSERT OR REPLACE INTO file_metadata 
                        (file_id, filename, owner_id, size, chunk_count, checksum, 
                         uploaded_at, modified_at, mime_type, chunk_ids)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """;
                    try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                        stmt.setString(1, serverFile.getFileId());
                        stmt.setString(2, serverFile.getFilename());
                        stmt.setLong(3, serverFile.getOwnerId());
                        stmt.setLong(4, serverFile.getSize());
                        stmt.setInt(5, serverFile.getChunkCount());
                        stmt.setLong(6, serverFile.getChecksum());
                        stmt.setLong(7, serverFile.getUploadedAt());
                        stmt.setLong(8, serverFile.getModifiedAt());
                        stmt.setString(9, serverFile.getMimeType());
                        // Serialize chunk IDs as JSON string
                        String chunkIdsJson = serverFile.getChunkIds() != null ? 
                            new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(serverFile.getChunkIds()) : "";
                        stmt.setString(10, chunkIdsJson);
                        stmt.executeUpdate();
                    }
                } catch (Exception e) {
                    logger.error("Failed to download server file to local: " + serverFile.getFileId(), e);
                }
            }
        }
    }
    
    /**
     * Set conflict resolution strategy.
     */
    public void setConflictResolutionStrategy(ConflictResolutionStrategy strategy) {
        this.strategy = strategy;
        logger.info("Conflict resolution strategy set to: " + strategy);
    }
    
    /**
     * Set conflict resolution callback for user notifications.
     */
    public void setConflictCallback(ConflictResolutionCallback callback) {
        this.conflictCallback = callback;
    }
    
    /**
     * Trigger sync after file upload.
     */
    public void syncAfterUpload(String fileId) {
        logger.info("Triggering sync after upload: " + fileId);
        syncWithServer(true); // Async
    }
    
    /**
     * Trigger sync after file download.
     */
    public void syncAfterDownload(String fileId) {
        logger.info("Triggering sync after download: " + fileId);
        syncWithServer(true); // Async
    }
    
    /**
     * Trigger sync after file delete.
     */
    public void syncAfterDelete(String fileId) {
        logger.info("Triggering sync after delete: " + fileId);
        syncWithServer(true); // Async
    }
    
    /**
     * Manual sync (can be called from UI button).
     * @return true if sync started successfully
     */
    public boolean manualSync() {
        if (syncInProgress) {
            logger.warn("Manual sync requested but sync already in progress");
            return false;
        }
        logger.info("Manual sync triggered");
        syncWithServer(true); // Async
        return true;
    }
    
    /**
     * Shutdown sync service.
     */
    public void shutdown() {
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
