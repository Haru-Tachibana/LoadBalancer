package com.cloudstorage.fileserver.service;

import com.cloudstorage.common.dto.FileChunk;

/**
 * Service interface for chunk storage operations.
 * 
 * Future enhancements:
 * - Batch chunk operations
 * - Chunk replication
 * - Storage quota management
 * - Chunk expiration/cleanup
 * - Storage health checks
 */
public interface ChunkStorageService {
    
    /**
     * Save a chunk to storage.
     * 
     * @param chunk The chunk to save
     * @return Chunk ID
     */
    String saveChunk(FileChunk chunk);
    
    /**
     * Retrieve a chunk by ID.
     * 
     * @param chunkId The chunk ID
     * @return The chunk, or null if not found
     */
    FileChunk getChunk(String chunkId);
    
    /**
     * Delete a chunk by ID.
     * 
     * @param chunkId The chunk ID
     * @return true if deleted, false if not found
     */
    boolean deleteChunk(String chunkId);
    
    /**
     * Check if storage is initialized and ready to accept requests.
     * 
     * @return true if storage is initialized, false otherwise
     */
    boolean isInitialized();
    
    // Future enhancements:
    // - List<FileChunk> getChunksByFileId(String fileId)
    // - long getStorageUsed()
    // - boolean replicateChunk(String chunkId, String targetServer)
}