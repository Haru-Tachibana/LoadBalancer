package com.cloudstorage.fileserver.service;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * File system storage for chunk data.
 * Stores chunks in a directory structure: storage/chunks/{chunkId}
 */
public class ChunkFileStorage {
    
    private static final String STORAGE_BASE_DIR = System.getenv().getOrDefault("STORAGE_DIR", "/app/storage");
    private static final String CHUNKS_DIR = "chunks";
    
    private final Path storagePath;
    
    public ChunkFileStorage() {
        this.storagePath = Paths.get(STORAGE_BASE_DIR, CHUNKS_DIR);
        initializeStorage();
    }
    
    /**
     * Initialize storage directory structure.
     */
    private void initializeStorage() {
        try {
            Files.createDirectories(storagePath);
        } catch (IOException e) {
            System.err.println("Failed to create storage directory: " + e.getMessage());
            throw new RuntimeException("Storage initialization failed", e);
        }
    }
    
    /**
     * Save chunk data to file system.
     * 
     * @param chunkId The chunk ID
     * @param data The chunk data
     * @return File path where chunk was saved
     * @throws IOException If file write fails
     */
    public String saveChunk(String chunkId, byte[] data) throws IOException {
        Path chunkFile = storagePath.resolve(chunkId);
        
        // Create parent directories if needed
        Files.createDirectories(chunkFile.getParent());
        
        // Write chunk data
        Files.write(chunkFile, data);
        
        return chunkFile.toString();
    }
    
    /**
     * Load chunk data from file system.
     * 
     * @param filePath The file path
     * @return Chunk data
     * @throws IOException If file read fails
     */
    public byte[] loadChunk(String filePath) throws IOException {
        Path chunkFile = Paths.get(filePath);
        
        if (!Files.exists(chunkFile)) {
            return null;
        }
        
        return Files.readAllBytes(chunkFile);
    }
    
    /**
     * Delete chunk file from file system.
     * 
     * @param filePath The file path
     * @return true if deleted, false if not found
     * @throws IOException If deletion fails
     */
    public boolean deleteChunk(String filePath) throws IOException {
        Path chunkFile = Paths.get(filePath);
        
        if (!Files.exists(chunkFile)) {
            return false;
        }
        
        Files.delete(chunkFile);
        return true;
    }
    
    /**
     * Check if chunk file exists.
     */
    public boolean chunkExists(String filePath) {
        return Files.exists(Paths.get(filePath));
    }
    
    /**
     * Get storage directory path.
     */
    public Path getStoragePath() {
        return storagePath;
    }
}