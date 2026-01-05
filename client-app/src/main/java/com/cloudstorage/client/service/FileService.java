package com.cloudstorage.client.service;

import com.cloudstorage.client.database.DatabaseManager;
import com.cloudstorage.client.util.DialogUtil;
import com.cloudstorage.common.dto.FileChunk;
import com.cloudstorage.common.dto.FileMetadata;
import com.cloudstorage.common.util.CRC32Util;
import com.cloudstorage.common.util.FilenameValidator;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Service for file operations (upload, download, delete).
 */
public class FileService {
    
    private final HttpClientService httpClient;
    private final FileChunkingService chunkingService;
    private final DatabaseManager databaseManager;
    private final ObjectMapper objectMapper;
    private SyncService syncService; // Optional - for event-based sync
    
    public FileService(HttpClientService httpClient, FileChunkingService chunkingService, 
                      DatabaseManager databaseManager) {
        this.httpClient = httpClient;
        this.chunkingService = chunkingService;
        this.databaseManager = databaseManager;
        this.objectMapper = new ObjectMapper();
        initializeDatabase();
    }
    
    /**
     * Set sync service for event-based synchronization.
     */
    public void setSyncService(SyncService syncService) {
        this.syncService = syncService;
    }
    
    /**
     * Initialize file metadata table in SQLite.
     */
    private void initializeDatabase() {
        try (Connection conn = databaseManager.getConnection()) {
            String sql = """
                CREATE TABLE IF NOT EXISTS file_metadata (
                    file_id TEXT PRIMARY KEY,
                    filename TEXT NOT NULL,
                    owner_id INTEGER NOT NULL,
                    size INTEGER NOT NULL,
                    chunk_count INTEGER NOT NULL,
                    checksum INTEGER,
                    uploaded_at INTEGER NOT NULL,
                    modified_at INTEGER NOT NULL,
                    mime_type TEXT,
                    chunk_ids TEXT NOT NULL
                )
            """;
            conn.createStatement().execute(sql);
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to initialize file_metadata table", e);
        }
    }
    
    /**
     * Upload a file to the cloud storage system.
     * 
     * @param file The file to upload
     * @param ownerId The user ID of the file owner
     * @param deleteLocalAfterUpload Whether to delete the local file after successful upload
     * @param progressCallback Optional callback for progress updates (0.0 to 1.0)
     * @return FileMetadata of the uploaded file
     * @throws IOException If upload fails
     */
    public FileMetadata uploadFile(File file, Long ownerId, boolean deleteLocalAfterUpload, ProgressCallback progressCallback) throws IOException {
        if (file == null || !file.exists() || !file.isFile()) {
            throw new IllegalArgumentException("Invalid file");
        }
        
        // Validate filename
        if (!FilenameValidator.isValid(file.getName())) {
            throw new IllegalArgumentException("Invalid filename: " + file.getName());
        }
        
        // Generate file ID
        String fileId = UUID.randomUUID().toString();
        
        // Calculate file checksum
        byte[] fileBytes = java.nio.file.Files.readAllBytes(file.toPath());
        long fileChecksum = CRC32Util.calculate(fileBytes);
        
        // Ensure containers are running for upload (file servers needed for chunk storage)
        long fileSize = file.length();
        // Notify load balancer that containers are needed for upload
        // This MUST complete before attempting upload - do NOT proceed if containers aren't ready!
        httpClient.notifyContainersNeeded("upload", fileId, file.getName());
        System.out.println("Notified containers needed for upload: " + file.getName() + " (" + fileSize + " bytes)");
        
        // Wait for containers to be ready (blocking call - will throw IOException if timeout or failure)
        // This ensures containers are ACTUALLY ready before we try to upload
        httpClient.waitForContainersReady("upload");
        System.out.println("Containers confirmed ready - beginning upload...");
        
        // Chunk the file
        List<FileChunk> chunks = chunkingService.chunkFile(file, fileId);
        
        if (chunks.isEmpty()) {
            throw new IOException("Failed to chunk file");
        }
        
        // Upload chunks
        List<String> chunkIds = new ArrayList<>();
        int totalChunks = chunks.size();
        
        for (int i = 0; i < chunks.size(); i++) {
            FileChunk chunk = chunks.get(i);
            
            // Upload chunk via load balancer
            httpClient.uploadChunk(chunk);
            chunkIds.add(chunk.getChunkId());
            
            // Update progress
            if (progressCallback != null) {
                double progress = (double) (i + 1) / totalChunks;
                progressCallback.onProgress(progress);
            }
        }
        
        // Create file metadata
        FileMetadata metadata = new FileMetadata();
        metadata.setFileId(fileId);
        metadata.setFilename(file.getName());
        metadata.setOwnerId(ownerId);
        metadata.setSize(file.length());
        metadata.setChunkCount(chunks.size());
        metadata.setChunkIds(chunkIds);
        metadata.setChecksum(fileChecksum);
        metadata.setUploadedAt(System.currentTimeMillis());
        metadata.setModifiedAt(metadata.getUploadedAt());
        
        // Detect MIME type (simple detection)
        String mimeType = detectMimeType(file.getName());
        metadata.setMimeType(mimeType);
        
        // Save metadata to SQLite
        saveFileMetadata(metadata);
        
        // Delete local file after successful upload (only if user requested)
        if (deleteLocalAfterUpload) {
            try {
                if (file.exists() && file.delete()) {
                    System.out.println("Local file deleted after successful upload: " + file.getName());
                }
            } catch (Exception e) {
                // Log but don't fail the upload if local deletion fails
                System.err.println("Warning: Failed to delete local file after upload: " + e.getMessage());
            }
        } else {
            System.out.println("Local file kept as requested: " + file.getName());
        }
        
        // Notify that upload task is completed
        try {
            httpClient.notifyTaskCompleted("upload", fileId, true);
            System.out.println("Notified task completion for upload: " + file.getName());
        } catch (Exception e) {
            // Log but don't fail upload if notification fails
            System.err.println("Warning: Failed to notify task completion: " + e.getMessage());
        }
        
        // Trigger event-based sync after successful upload
        if (syncService != null) {
            syncService.syncAfterUpload(fileId);
        }
        
        return metadata;
    }
    
    /**
     * Download a file from the cloud storage system.
     * 
     * @param fileId The file ID to download
     * @param destinationFile The destination file to save to
     * @param progressCallback Optional callback for progress updates
     * @throws IOException If download fails
     */
    public void downloadFile(String fileId, File destinationFile, ProgressCallback progressCallback) throws IOException {
        // Load file metadata from SQLite
        FileMetadata metadata = loadFileMetadata(fileId);
        if (metadata == null) {
            throw new IOException("File not found: " + fileId);
        }
        
        // Validate metadata has chunk IDs
        if (metadata.getChunkIds() == null || metadata.getChunkIds().isEmpty()) {
            throw new IOException("File metadata has no chunks. File may be corrupted: " + fileId);
        }
        
        // Ensure containers are running for download (aggregator needed for reassembly)
        // This MUST complete before attempting download - do NOT proceed if containers aren't ready!
        httpClient.notifyContainersNeeded("download", fileId, metadata.getFilename());
        System.out.println("Notified containers needed for download: " + metadata.getFilename());
        
        // Wait for containers to be ready (blocking call - will throw IOException if timeout or failure)
        // This ensures containers are ACTUALLY ready before we try to download
        httpClient.waitForContainersReady("download");
        System.out.println("Containers confirmed ready - proceeding with download");
        
        // Request reassembly from aggregator
        if (progressCallback != null) {
            progressCallback.onProgress(0.1); // 10% - requesting reassembly
        }
        
        byte[] fileData;
        try {
            System.out.println("Starting file reassembly request...");
            fileData = httpClient.requestReassembly(metadata);
            System.out.println("File reassembly completed, received " + fileData.length + " bytes");
        } catch (IOException e) {
            System.err.println("File reassembly failed: " + e.getMessage());
            e.printStackTrace();
            throw e; // Re-throw to let caller handle
        }
        
        if (progressCallback != null) {
            progressCallback.onProgress(0.7); // 70% - received data from aggregator
        }
        
        // Save to destination file
        if (progressCallback != null) {
            progressCallback.onProgress(0.8); // 80% - saving to file
        }
        
        System.out.println("Saving file to: " + destinationFile.getAbsolutePath());
        try (FileOutputStream fos = new FileOutputStream(destinationFile)) {
            fos.write(fileData);
            fos.flush(); // Ensure data is written
        } catch (IOException e) {
            System.err.println("Failed to save file: " + e.getMessage());
            e.printStackTrace();
            throw new IOException("Failed to save downloaded file: " + e.getMessage(), e);
        }
        System.out.println("File saved successfully");
        
        if (progressCallback != null) {
            progressCallback.onProgress(1.0); // 100% - complete
        }
        
        // Notify that download task is completed
        try {
            httpClient.notifyTaskCompleted("download", fileId, true);
            System.out.println("Notified task completion for download: " + metadata.getFilename());
        } catch (Exception e) {
            // Log but don't fail download if notification fails
            System.err.println("Warning: Failed to notify task completion: " + e.getMessage());
        }
        
        // Trigger event-based sync after successful download
        if (syncService != null) {
            syncService.syncAfterDownload(fileId);
        }
    }
    
    /**
     * Update/edit a file in the cloud storage system.
     * 
     * @param fileId The file ID to update
     * @param newFile The new file content
     * @param ownerId The user ID of the file owner
     * @param progressCallback Optional callback for progress updates
     * @return Updated FileMetadata
     * @throws IOException If update fails
     */
    public FileMetadata updateFile(String fileId, File newFile, Long ownerId, ProgressCallback progressCallback) throws IOException {
        if (newFile == null || !newFile.exists() || !newFile.isFile()) {
            throw new IllegalArgumentException("Invalid file");
        }
        
        // Load existing metadata
        FileMetadata existingMetadata = loadFileMetadata(fileId);
        if (existingMetadata == null) {
            throw new IOException("File not found: " + fileId);
        }
        
        // Check ownership
        if (!existingMetadata.getOwnerId().equals(ownerId)) {
            throw new SecurityException("User does not have permission to edit this file");
        }
        
        // Ensure containers are running for file update (upload needed for new chunks)
        // This MUST complete before attempting upload - do NOT proceed if containers aren't ready!
        httpClient.notifyContainersNeeded("upload", fileId, existingMetadata.getFilename());
        System.out.println("Notified containers needed for file update: " + existingMetadata.getFilename());
        
        // Wait for containers to be ready (blocking call - will throw IOException if timeout or failure)
        // This ensures containers are ACTUALLY ready before we try to upload
        httpClient.waitForContainersReady("upload");
        System.out.println("Containers confirmed ready - proceeding with file update");
        
        String originalFilename = existingMetadata.getFilename();
        List<String> oldChunkIds = existingMetadata.getChunkIds() != null ? 
            new ArrayList<>(existingMetadata.getChunkIds()) : new ArrayList<>();
        
        // Calculate new file checksum
        byte[] fileBytes = java.nio.file.Files.readAllBytes(newFile.toPath());
        long fileChecksum = CRC32Util.calculate(fileBytes);
        
        // Chunk the file with the EXISTING fileId (not a new one)
        List<FileChunk> chunks = chunkingService.chunkFile(newFile, fileId);
        
        if (chunks.isEmpty()) {
            throw new IOException("Failed to chunk file");
        }
        
        // Upload new chunks with the existing fileId
        List<String> newChunkIds = new ArrayList<>();
        int totalChunks = chunks.size();
        
        try {
            for (int i = 0; i < chunks.size(); i++) {
                FileChunk chunk = chunks.get(i);
                
                // Upload chunk via load balancer (chunk already has correct fileId)
                httpClient.uploadChunk(chunk);
                newChunkIds.add(chunk.getChunkId());
                
                // Update progress
                if (progressCallback != null) {
                    double progress = (double) (i + 1) / totalChunks;
                    progressCallback.onProgress(progress);
                }
            }
            
            // Verify all chunks were uploaded successfully
            if (newChunkIds.size() != chunks.size()) {
                throw new IOException("Failed to upload all chunks. Expected: " + chunks.size() + ", Uploaded: " + newChunkIds.size());
            }
            
            // Now delete old chunks (after new ones are successfully uploaded)
            for (String oldChunkId : oldChunkIds) {
                try {
                    httpClient.deleteChunk(oldChunkId);
                } catch (IOException e) {
                    // Log but don't fail - old chunks will be cleaned up later
                    System.err.println("Warning: Failed to delete old chunk " + oldChunkId + ": " + e.getMessage());
                }
            }
        } catch (IOException e) {
            // If upload fails, try to clean up any partially uploaded chunks
            for (String newChunkId : newChunkIds) {
                try {
                    httpClient.deleteChunk(newChunkId);
                } catch (IOException cleanupError) {
                    System.err.println("Warning: Failed to cleanup chunk " + newChunkId + " after upload failure: " + cleanupError.getMessage());
                }
            }
            throw new IOException("Failed to upload file chunks: " + e.getMessage(), e);
        }
        
        // Update metadata with new chunks but keep same fileId and filename
        FileMetadata updatedMetadata = new FileMetadata();
        updatedMetadata.setFileId(fileId); // Keep same fileId
        updatedMetadata.setFilename(originalFilename); // Preserve original filename
        updatedMetadata.setOwnerId(ownerId);
        updatedMetadata.setSize(newFile.length());
        updatedMetadata.setChunkCount(chunks.size());
        updatedMetadata.setChunkIds(newChunkIds);
        updatedMetadata.setChecksum(fileChecksum);
        updatedMetadata.setUploadedAt(existingMetadata.getUploadedAt()); // Keep original upload time
        updatedMetadata.setModifiedAt(System.currentTimeMillis());
        
        // Detect MIME type
        String mimeType = detectMimeType(originalFilename);
        updatedMetadata.setMimeType(mimeType);
        
        // Save updated metadata (this will replace the old metadata)
        saveFileMetadata(updatedMetadata);
        
        // Notify that update task is completed
        try {
            httpClient.notifyTaskCompleted("update", fileId, true);
            System.out.println("Notified task completion for file update: " + originalFilename);
        } catch (Exception e) {
            // Log but don't fail update if notification fails
            System.err.println("Warning: Failed to notify task completion: " + e.getMessage());
        }
        
        // Trigger event-based sync after successful update
        if (syncService != null) {
            syncService.syncAfterUpload(fileId); // Use upload sync trigger since update is similar to upload
        }
        
        System.out.println("File updated successfully: fileId=" + fileId + ", filename=" + originalFilename + 
                          ", size=" + newFile.length() + ", chunks=" + newChunkIds.size());
        
        return updatedMetadata;
    }
    
    /**
     * Delete a file from the cloud storage system.
     * 
     * @param fileId The file ID to delete
     * @return true if deleted successfully
     */
    public boolean deleteFile(String fileId) {
        try {
            // Load metadata to get chunk IDs
            FileMetadata metadata = loadFileMetadata(fileId);
            if (metadata == null) {
                return false;
            }
            
            // Try to delete all chunks (best effort - chunks may be on different servers)
            // Don't fail if some chunks can't be found - they may have already been deleted
            int deletedCount = 0;
            int notFoundCount = 0;
            int errorCount = 0;
            
            if (metadata.getChunkIds() != null) {
                for (String chunkId : metadata.getChunkIds()) {
                    try {
                        boolean deleted = httpClient.deleteChunk(chunkId);
                        if (deleted) {
                            deletedCount++;
                        } else {
                            // Chunk not found - this is OK, it might be on a different server or already deleted
                            notFoundCount++;
                        }
                    } catch (IOException e) {
                        // Log but don't show dialog for each chunk
                        System.err.println("Failed to delete chunk " + chunkId + ": " + e.getMessage());
                        errorCount++;
                    }
                }
            }
            
            // Delete metadata from SQLite (this is the most important part)
            deleteFileMetadata(fileId);
            
            // Consider deletion successful if metadata is deleted
            // Chunks may not be found if they're on different servers or already deleted
            boolean success = false;
            if (deletedCount > 0 || notFoundCount > 0) {
                System.out.println("File deleted: " + fileId + " (chunks deleted: " + deletedCount + 
                                 ", not found: " + notFoundCount + ", errors: " + errorCount + ")");
                success = true;
            } else {
                success = true; // Metadata deleted, consider successful
            }
            
            // Trigger event-based sync after successful delete
            if (success && syncService != null) {
                syncService.syncAfterDelete(fileId);
            }
            
            return success;
        } catch (Exception e) {
            // Log error but don't show dialog - let the UI handle it
            System.err.println("Failed to delete file " + fileId + ": " + e.getMessage());
            e.printStackTrace();
            // Try to delete metadata anyway if possible
            try {
                deleteFileMetadata(fileId);
                return true; // Metadata deleted, consider it successful
            } catch (Exception e2) {
                return false; // Couldn't delete metadata either
            }
        }
    }
    
    /**
     * List all files for a user.
     * 
     * @param ownerId The user ID (null to list all files - admin only)
     * @return List of file metadata
     */
    public List<FileMetadata> listFiles(Long ownerId) {
        List<FileMetadata> files = new ArrayList<>();
        
        try (Connection conn = databaseManager.getConnection()) {
            String sql;
            PreparedStatement stmt;
            
            if (ownerId == null) {
                // Admin: list all files
                sql = "SELECT file_id, filename, owner_id, size, chunk_count, checksum, " +
                      "uploaded_at, modified_at, mime_type, chunk_ids " +
                      "FROM file_metadata ORDER BY uploaded_at DESC";
                stmt = conn.prepareStatement(sql);
            } else {
                // Regular user: list only their files
                sql = "SELECT file_id, filename, owner_id, size, chunk_count, checksum, " +
                      "uploaded_at, modified_at, mime_type, chunk_ids " +
                      "FROM file_metadata WHERE owner_id = ? ORDER BY uploaded_at DESC";
                stmt = conn.prepareStatement(sql);
                stmt.setLong(1, ownerId);
            }
            
            try (stmt) {
                try (ResultSet rs = stmt.executeQuery()) {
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
                        
                        // Parse chunk IDs from JSON string
                        String chunkIdsJson = rs.getString("chunk_ids");
                        if (chunkIdsJson != null && !chunkIdsJson.isEmpty()) {
                            List<String> chunkIds = objectMapper.readValue(chunkIdsJson, 
                                objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
                            metadata.setChunkIds(chunkIds);
                        }
                        
                        files.add(metadata);
                    }
                }
            }
        } catch (SQLException | IOException e) {
            DialogUtil.showException("Database Error", "Failed to list files", e);
        }
        
        return files;
    }
    
    /**
     * Save file metadata to SQLite.
     */
    private void saveFileMetadata(FileMetadata metadata) {
        try (Connection conn = databaseManager.getConnection()) {
            String sql = """
                INSERT OR REPLACE INTO file_metadata 
                (file_id, filename, owner_id, size, chunk_count, checksum, uploaded_at, modified_at, mime_type, chunk_ids)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, metadata.getFileId());
                stmt.setString(2, metadata.getFilename());
                stmt.setLong(3, metadata.getOwnerId());
                stmt.setLong(4, metadata.getSize());
                stmt.setInt(5, metadata.getChunkCount());
                stmt.setLong(6, metadata.getChecksum());
                stmt.setLong(7, metadata.getUploadedAt());
                stmt.setLong(8, metadata.getModifiedAt());
                stmt.setString(9, metadata.getMimeType());
                
                // Store chunk IDs as JSON array
                String chunkIdsJson = objectMapper.writeValueAsString(metadata.getChunkIds());
                stmt.setString(10, chunkIdsJson);
                
                stmt.executeUpdate();
            }
        } catch (SQLException | IOException e) {
            DialogUtil.showException("Database Error", "Failed to save file metadata", e);
            throw new RuntimeException("Failed to save file metadata", e);
        }
    }
    
    /**
     * Load file metadata from SQLite.
     */
    private FileMetadata loadFileMetadata(String fileId) {
        try (Connection conn = databaseManager.getConnection()) {
            String sql = "SELECT file_id, filename, owner_id, size, chunk_count, checksum, " +
                        "uploaded_at, modified_at, mime_type, chunk_ids " +
                        "FROM file_metadata WHERE file_id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, fileId);
                
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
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
                        
                        // Parse chunk IDs from JSON string
                        String chunkIdsJson = rs.getString("chunk_ids");
                        if (chunkIdsJson != null && !chunkIdsJson.isEmpty()) {
                            List<String> chunkIds = objectMapper.readValue(chunkIdsJson, 
                                objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
                            metadata.setChunkIds(chunkIds);
                        }
                        
                        return metadata;
                    }
                }
            }
        } catch (SQLException | IOException e) {
            DialogUtil.showException("Database Error", "Failed to load file metadata", e);
        }
        
        return null;
    }
    
    /**
     * Rename a file.
     * 
     * @param fileId The file ID to rename
     * @param newFilename The new filename
     * @return true if successful
     */
    public boolean renameFile(String fileId, String newFilename) {
        if (fileId == null || newFilename == null || newFilename.trim().isEmpty()) {
            return false;
        }
        
        // Validate filename
        if (!FilenameValidator.isValid(newFilename.trim())) {
            return false;
        }
        
        try (Connection conn = databaseManager.getConnection()) {
            // Update filename in database
            String sql = "UPDATE file_metadata SET filename = ?, modified_at = ? WHERE file_id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, newFilename.trim());
                stmt.setLong(2, System.currentTimeMillis());
                stmt.setString(3, fileId);
                
                int rowsAffected = stmt.executeUpdate();
                return rowsAffected > 0;
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to rename file", e);
            return false;
        }
    }
    
    /**
     * Delete file metadata from SQLite.
     */
    private void deleteFileMetadata(String fileId) {
        try (Connection conn = databaseManager.getConnection()) {
            String sql = "DELETE FROM file_metadata WHERE file_id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, fileId);
                stmt.executeUpdate();
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to delete file metadata", e);
        }
    }
    
    /**
     * Detect MIME type from filename extension.
     */
    private String detectMimeType(String filename) {
        String lower = filename.toLowerCase();
        if (lower.endsWith(".txt")) return "text/plain";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".zip")) return "application/zip";
        return "application/octet-stream";
    }
    
    /**
     * Progress callback interface.
     */
    public interface ProgressCallback {
        void onProgress(double progress); // 0.0 to 1.0
    }
}
