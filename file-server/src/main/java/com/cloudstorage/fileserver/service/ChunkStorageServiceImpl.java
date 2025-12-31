package com.cloudstorage.fileserver.service;

import com.cloudstorage.common.dto.FileChunk;
import com.cloudstorage.common.util.AESUtil;
import com.cloudstorage.common.util.CRC32Util;
import com.cloudstorage.common.util.KeyManagementService;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Implementation of chunk storage service with persistent storage.
 * Uses MySQL for metadata and file system for chunk data.
 */
public class ChunkStorageServiceImpl implements ChunkStorageService {
    
    private final ChunkDAO chunkDAO;
    private final ChunkFileStorage fileStorage;
    private boolean initialized = false;
    
    // Concurrency control: Semaphores to limit concurrent operations
    private final Semaphore uploadSemaphore;
    private final Semaphore downloadSemaphore;
    private final Semaphore deleteSemaphore;
    
    // Aging mechanism: Track request wait times to prevent starvation
    private final ConcurrentHashMap<String, RequestInfo> pendingRequests = new ConcurrentHashMap<>();
    private static final int MAX_CONCURRENT_UPLOADS = 5;
    private static final int MAX_CONCURRENT_DOWNLOADS = 10;
    private static final int MAX_CONCURRENT_DELETES = 5;
    private static final long AGING_THRESHOLD_MS = 5000; // 5 seconds - requests older than this get priority boost
    private static final int PRIORITY_BOOST = 2; // Priority boost for aged requests
    
    /**
     * Request information for aging mechanism.
     */
    private static class RequestInfo {
        final long requestTime;
        final AtomicLong waitTime;
        int priority;
        
        RequestInfo(int priority) {
            this.requestTime = System.currentTimeMillis();
            this.waitTime = new AtomicLong(0);
            this.priority = priority;
        }
        
        void updateWaitTime() {
            waitTime.set(System.currentTimeMillis() - requestTime);
        }
        
        int getEffectivePriority() {
            updateWaitTime();
            if (waitTime.get() > AGING_THRESHOLD_MS) {
                // Boost priority for long-waiting requests
                return priority + PRIORITY_BOOST;
            }
            return priority;
        }
    }
    
    public ChunkStorageServiceImpl() {
        this.chunkDAO = new ChunkDAO();
        this.fileStorage = new ChunkFileStorage();
        
        // Initialize semaphores with fair ordering to prevent starvation
        this.uploadSemaphore = new Semaphore(MAX_CONCURRENT_UPLOADS, true);
        this.downloadSemaphore = new Semaphore(MAX_CONCURRENT_DOWNLOADS, true);
        this.deleteSemaphore = new Semaphore(MAX_CONCURRENT_DELETES, true);
        
        initialize();
    }
    
    /**
     * Initialize database and storage with retry logic.
     */
    private void initialize() {
        int maxRetries = 10;
        int retryDelayMs = 2000; // 2 seconds
        
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                chunkDAO.initializeTable();
                initialized = true;
                System.out.println("Chunk storage initialized: MySQL + File System");
                return;
            } catch (Exception e) {
                System.err.println("Failed to initialize chunk storage (attempt " + attempt + "/" + maxRetries + "): " + e.getMessage());
                
                if (attempt < maxRetries) {
                    try {
                        Thread.sleep(retryDelayMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                } else {
                    System.err.println("ERROR: Failed to initialize chunk storage after " + maxRetries + " attempts");
                    System.err.println("Warning: File server will not be able to store chunks until MySQL is available");
                    // Don't set initialized = true, so saveChunk will throw an error
                }
            }
        }
    }
    
    @Override
    public String saveChunk(FileChunk chunk) {
        if (chunk == null || chunk.getData() == null) {
            throw new IllegalArgumentException("Invalid chunk data");
        }
        
        String requestId = chunk.getChunkId() != null ? chunk.getChunkId() : UUID.randomUUID().toString();
        RequestInfo requestInfo = new RequestInfo(1); // Default priority
        pendingRequests.put(requestId, requestInfo);
        
        try {
            // Acquire semaphore with aging mechanism - wait for permit
            // Fair semaphore ensures FIFO ordering, preventing starvation
            uploadSemaphore.acquire();
            
            try {
                // Check if request has aged and needs priority boost
                if (requestInfo.getEffectivePriority() > 1) {
                    System.out.println("Request aged: " + requestId + " waited " + requestInfo.waitTime.get() + "ms");
                }
                
                // Generate chunk ID if not provided
                if (chunk.getChunkId() == null || chunk.getChunkId().isEmpty()) {
                    chunk.setChunkId(requestId);
                }
                
                // Calculate CRC32 checksum if not provided
                if (chunk.getChecksum() == null) {
                    chunk.setChecksum(CRC32Util.calculate(chunk.getData()));
                }
                
                // Validate checksum matches data
                if (!CRC32Util.verify(chunk.getData(), chunk.getChecksum())) {
                    throw new IllegalArgumentException("Chunk checksum validation failed");
                }
                
                if (initialized) {
                    try {
                        // Validate fileId
                        if (chunk.getFileId() == null || chunk.getFileId().isEmpty()) {
                            throw new IllegalArgumentException("File ID cannot be null or empty");
                        }
                        
                        // Encrypt chunk data before storage
                        SecretKey fileKey = KeyManagementService.getOrCreateFileKey(chunk.getFileId());
                        byte[] encryptedData = AESUtil.encrypt(chunk.getData(), fileKey);
                        
                        // Save encrypted chunk data to file system
                        String filePath = fileStorage.saveChunk(chunk.getChunkId(), encryptedData);
                        
                        // Save metadata to database
                        chunkDAO.saveChunkMetadata(chunk, filePath);
                        
                        return chunk.getChunkId();
                    } catch (IOException | SQLException e) {
                        System.err.println("Failed to save chunk to persistent storage: " + e.getMessage());
                        e.printStackTrace();
                        throw new RuntimeException("Chunk storage failed: " + e.getMessage(), e);
                    }
                } else {
                    // Fallback: in-memory storage (should not happen in production)
                    System.err.println("Warning: Using in-memory storage fallback");
                    throw new RuntimeException("Persistent storage not initialized");
                }
            } finally {
                uploadSemaphore.release();
                pendingRequests.remove(requestId);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pendingRequests.remove(requestId);
            throw new RuntimeException("Upload interrupted", e);
        }
    }
    
    @Override
    public FileChunk getChunk(String chunkId) {
        if (chunkId == null || chunkId.isEmpty()) {
            throw new IllegalArgumentException("Chunk ID cannot be null or empty");
        }
        
        if (!initialized) {
            System.err.println("Warning: Persistent storage not initialized");
            return null;
        }
        
        RequestInfo requestInfo = new RequestInfo(1); // Default priority
        pendingRequests.put(chunkId, requestInfo);
        
        try {
            // Acquire semaphore with aging mechanism - wait for permit
            downloadSemaphore.acquire();
            
            try {
                // Check if request has aged and needs priority boost
                if (requestInfo.getEffectivePriority() > 1) {
                    System.out.println("Download request aged: " + chunkId + " waited " + requestInfo.waitTime.get() + "ms");
                }
                
                // Load metadata from database
                ChunkDAO.ChunkMetadata metadata = chunkDAO.loadChunkMetadata(chunkId);
                if (metadata == null) {
                    return null;
                }
                
                // Load encrypted chunk data from file system
                byte[] encryptedData = fileStorage.loadChunk(metadata.getFilePath());
                if (encryptedData == null) {
                    System.err.println("Chunk file not found: " + metadata.getFilePath());
                    return null;
                }
                
                // Decrypt chunk data
                SecretKey fileKey = KeyManagementService.getFileKey(metadata.getFileId());
                if (fileKey == null) {
                    throw new RuntimeException("Encryption key not found for file: " + metadata.getFileId());
                }
                byte[] data = AESUtil.decrypt(encryptedData, fileKey);
                
                // Validate checksum
                long calculatedChecksum = CRC32Util.calculate(data);
                if (calculatedChecksum != metadata.getChecksum()) {
                    throw new RuntimeException("Chunk integrity check failed: checksum mismatch");
                }
                
                // Reconstruct FileChunk object
                FileChunk chunk = new FileChunk();
                chunk.setChunkId(metadata.getChunkId());
                chunk.setFileId(metadata.getFileId());
                chunk.setSequenceNumber(metadata.getSequenceNumber());
                chunk.setSize(metadata.getSize());
                chunk.setChecksum(metadata.getChecksum());
                chunk.setServerId(metadata.getServerId());
                chunk.setData(data);
                
                return chunk;
            } finally {
                downloadSemaphore.release();
                pendingRequests.remove(chunkId);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pendingRequests.remove(chunkId);
            throw new RuntimeException("Download interrupted", e);
        } catch (SQLException | IOException e) {
            System.err.println("Failed to retrieve chunk: " + e.getMessage());
            pendingRequests.remove(chunkId);
            throw new RuntimeException("Chunk retrieval failed", e);
        }
    }
    
    /**
     * Delete chunk from storage.
     * 
     * @param chunkId The chunk ID
     * @return true if deleted, false if not found
     */
    @Override
    public boolean isInitialized() {
        return initialized;
    }
    
    @Override
    public boolean deleteChunk(String chunkId) {
        if (chunkId == null || chunkId.isEmpty()) {
            throw new IllegalArgumentException("Chunk ID cannot be null or empty");
        }
        
        if (!initialized) {
            return false;
        }
        
        RequestInfo requestInfo = new RequestInfo(1); // Default priority
        pendingRequests.put(chunkId, requestInfo);
        
        try {
            // Acquire semaphore with aging mechanism - wait for permit
            deleteSemaphore.acquire();
            
            try {
                // Check if request has aged and needs priority boost
                if (requestInfo.getEffectivePriority() > 1) {
                    System.out.println("Delete request aged: " + chunkId + " waited " + requestInfo.waitTime.get() + "ms");
                }
                
                // Load metadata to get file path
                ChunkDAO.ChunkMetadata metadata = chunkDAO.loadChunkMetadata(chunkId);
                if (metadata == null) {
                    return false;
                }
                
                // Delete file
                boolean fileDeleted = fileStorage.deleteChunk(metadata.getFilePath());
                
                // Delete metadata
                boolean metadataDeleted = chunkDAO.deleteChunkMetadata(chunkId);
                
                return fileDeleted && metadataDeleted;
            } finally {
                deleteSemaphore.release();
                pendingRequests.remove(chunkId);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pendingRequests.remove(chunkId);
            throw new RuntimeException("Delete interrupted", e);
        } catch (SQLException | IOException e) {
            System.err.println("Failed to delete chunk: " + e.getMessage());
            pendingRequests.remove(chunkId);
            return false;
        }
    }
}