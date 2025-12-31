package com.cloudstorage.client.service;

import com.cloudstorage.client.util.DialogUtil;
import com.cloudstorage.common.dto.FileChunk;
import com.cloudstorage.common.util.CRC32Util;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Service for splitting files into chunks for distributed storage.
 */
public class FileChunkingService {
    
    // Default chunk size: 1.44MB (changed from 1MB)
    private static final int DEFAULT_CHUNK_SIZE = (int) (1.44 * 1024 * 1024); // 1.44MB
    
    private final int chunkSize;
    
    public FileChunkingService() {
        String chunkSizeStr = System.getenv("CHUNK_SIZE");
        int size;
        if (chunkSizeStr != null && !chunkSizeStr.isEmpty()) {
            try {
                size = Integer.parseInt(chunkSizeStr);
            } catch (NumberFormatException e) {
                DialogUtil.showWarning("Configuration Warning", "Invalid CHUNK_SIZE", 
                    "Invalid CHUNK_SIZE: " + chunkSizeStr + ", using default: " + DEFAULT_CHUNK_SIZE);
                size = DEFAULT_CHUNK_SIZE;
            }
        } else {
            size = DEFAULT_CHUNK_SIZE;
        }
        this.chunkSize = size;
    }
    
    public FileChunkingService(int chunkSize) {
        this.chunkSize = chunkSize;
    }
    
    /**
     * Split a file into chunks.
     * 
     * Chunking strategy:
     * 1. Files < 1.44MB: 4 chunks (1 with data, 3 empty) for security
     * 2. Files >= 1.44MB but < 5.76MB (1.44*4): 4 chunks with data distributed across them
     * 3. Files >= 5.76MB: Normal chunking (ceil(fileSize / 1.44MB) chunks) - triggers scaling
     * 
     * @param file The file to chunk
     * @param fileId The file ID (UUID)
     * @return List of file chunks
     * @throws IOException If file reading fails
     */
    public List<FileChunk> chunkFile(File file, String fileId) throws IOException {
        if (file == null || !file.exists() || !file.isFile()) {
            throw new IllegalArgumentException("Invalid file");
        }
        
        if (fileId == null || fileId.isEmpty()) {
            fileId = UUID.randomUUID().toString();
        }
        
        List<FileChunk> chunks = new ArrayList<>();
        long fileSize = file.length();
        long fourChunkThreshold = chunkSize * 4L; // 1.44MB * 4 = 5.76MB
        
        // Strategy 1: Files < 1.44MB - 4 chunks (1 with data, 3 empty)
        if (fileSize < chunkSize) {
            byte[] fileData = java.nio.file.Files.readAllBytes(file.toPath());
            
            // Chunk 0: Contains actual file data
            String chunkId0 = UUID.randomUUID().toString();
            long checksum0 = CRC32Util.calculate(fileData);
            FileChunk chunk0 = new FileChunk();
            chunk0.setChunkId(chunkId0);
            chunk0.setFileId(fileId);
            chunk0.setSequenceNumber(0);
            chunk0.setData(fileData);
            chunk0.setSize(fileData.length);
            chunk0.setChecksum(checksum0);
            chunks.add(chunk0);
            
            // Chunks 1-3: Empty chunks (0 bytes) for security
            for (int i = 1; i < 4; i++) {
                String chunkId = UUID.randomUUID().toString();
                FileChunk emptyChunk = new FileChunk();
                emptyChunk.setChunkId(chunkId);
                emptyChunk.setFileId(fileId);
                emptyChunk.setSequenceNumber(i);
                emptyChunk.setData(new byte[0]);
                emptyChunk.setSize(0);
                emptyChunk.setChecksum(CRC32Util.calculate(new byte[0]));
                chunks.add(emptyChunk);
            }
            
            return chunks;
        }
        
        // Strategy 2: Files >= 1.44MB but < 5.76MB - 4 chunks with distributed data
        if (fileSize < fourChunkThreshold) {
            byte[] fileData = java.nio.file.Files.readAllBytes(file.toPath());
            
            // Distribute data across 4 chunks
            int chunkSizeForDistribution = (int) Math.ceil((double) fileSize / 4.0);
            
            for (int i = 0; i < 4; i++) {
                int startPos = i * chunkSizeForDistribution;
                int endPos = Math.min(startPos + chunkSizeForDistribution, (int) fileSize);
                
                if (startPos < fileSize) {
                    // This chunk has data
                    int chunkDataSize = endPos - startPos;
                    byte[] chunkData = new byte[chunkDataSize];
                    System.arraycopy(fileData, startPos, chunkData, 0, chunkDataSize);
                    
                    String chunkId = UUID.randomUUID().toString();
                    long checksum = CRC32Util.calculate(chunkData);
                    
                    FileChunk chunk = new FileChunk();
                    chunk.setChunkId(chunkId);
                    chunk.setFileId(fileId);
                    chunk.setSequenceNumber(i);
                    chunk.setData(chunkData);
                    chunk.setSize(chunkDataSize);
                    chunk.setChecksum(checksum);
                    chunks.add(chunk);
                } else {
                    // This chunk is empty (shouldn't happen for files < 5.76MB, but handle it)
                    String chunkId = UUID.randomUUID().toString();
                    FileChunk emptyChunk = new FileChunk();
                    emptyChunk.setChunkId(chunkId);
                    emptyChunk.setFileId(fileId);
                    emptyChunk.setSequenceNumber(i);
                    emptyChunk.setData(new byte[0]);
                    emptyChunk.setSize(0);
                    emptyChunk.setChecksum(CRC32Util.calculate(new byte[0]));
                    chunks.add(emptyChunk);
                }
            }
            
            return chunks;
        }
        
        // Strategy 3: Files >= 5.76MB - Normal chunking (triggers scaling)
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buffer = new byte[chunkSize];
            int sequenceNumber = 0;
            int bytesRead;
            
            while ((bytesRead = fis.read(buffer)) > 0) {
                byte[] chunkData = new byte[bytesRead];
                System.arraycopy(buffer, 0, chunkData, 0, bytesRead);
                
                String chunkId = UUID.randomUUID().toString();
                long checksum = CRC32Util.calculate(chunkData);
                
                FileChunk chunk = new FileChunk();
                chunk.setChunkId(chunkId);
                chunk.setFileId(fileId);
                chunk.setSequenceNumber(sequenceNumber);
                chunk.setData(chunkData);
                chunk.setSize(bytesRead);
                chunk.setChecksum(checksum);
                
                chunks.add(chunk);
                sequenceNumber++;
            }
        }
        
        return chunks;
    }
    
    /**
     * Check if file requires container scaling (fileSize >= 1.44MB * 4 = 5.76MB).
     * 
     * @param fileSize File size in bytes
     * @return true if scaling is needed
     */
    public boolean requiresScaling(long fileSize) {
        long fourChunkThreshold = chunkSize * 4L; // 5.76MB
        return fileSize >= fourChunkThreshold;
    }
    
    /**
     * Calculate the number of chunks needed for a file.
     * 
     * @param fileSize File size in bytes
     * @return Number of chunks
     */
    public int calculateChunkCount(long fileSize) {
        if (fileSize <= 0) {
            return 0;
        }
        return (int) Math.ceil((double) fileSize / chunkSize);
    }
    
    /**
     * Get the chunk size in bytes.
     * 
     * @return Chunk size
     */
    public int getChunkSize() {
        return chunkSize;
    }
}
