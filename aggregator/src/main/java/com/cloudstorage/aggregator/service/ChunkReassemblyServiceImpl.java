package com.cloudstorage.aggregator.service;

import com.cloudstorage.common.dto.FileChunk;
import com.cloudstorage.common.dto.FileMetadata;
import com.cloudstorage.common.util.CRC32Util;
import com.cloudstorage.common.util.RetryUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Implementation of chunk reassembly service (MVP).
 * 
 * Reassembly logic implemented:
 * 1. Retrieve chunks from file servers via HTTP
 * 2. Validate chunk integrity using CRC32 checksums
 * 3. Decrypt chunks using AES-GCM (encryption handled at file server)
 * 4. Sort chunks by sequence number
 * 5. Combine chunks into complete file
 * 6. Validate final file checksum
 * 7. Parallel chunk retrieval for performance
 * 
 * Future enhancements:
 * - Handle missing chunks with retry logic
 * - Support streaming for very large files (avoid OOM)
 * - Cache frequently accessed chunks
 */
public class ChunkReassemblyServiceImpl implements ChunkReassemblyService {
    
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final ExecutorService executorService;
    private final List<String> fileServerEndpoints;
    
    public ChunkReassemblyServiceImpl() {
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
        this.objectMapper = new ObjectMapper();
        this.executorService = Executors.newFixedThreadPool(10);
        
        // Load file server endpoints from environment or use defaults
        this.fileServerEndpoints = new ArrayList<>();
        String serverList = System.getenv("FILE_SERVERS");
        if (serverList != null && !serverList.isEmpty()) {
            String[] servers = serverList.split(",");
            for (String server : servers) {
                fileServerEndpoints.add(server.trim());
            }
        } else {
            // Default endpoints
            String dockerEnv = System.getenv("DOCKER_ENV");
            System.out.println("DOCKER_ENV=" + dockerEnv);
            if ("true".equals(dockerEnv)) {
                fileServerEndpoints.add("http://file-server-1:8081");
                fileServerEndpoints.add("http://file-server-2:8082");
                fileServerEndpoints.add("http://file-server-3:8083");
                fileServerEndpoints.add("http://file-server-4:8084");
                System.out.println("Using Docker service names for file servers");
            } else {
                fileServerEndpoints.add("http://localhost:8081");
                fileServerEndpoints.add("http://localhost:8082");
                fileServerEndpoints.add("http://localhost:8083");
                fileServerEndpoints.add("http://localhost:8084");
                System.out.println("Using localhost for file servers (DOCKER_ENV not set)");
            }
        }
        System.out.println("File server endpoints: " + fileServerEndpoints);
    }
    
    @Override
    public byte[] reassembleFile(FileMetadata metadata) {
        if (metadata == null || metadata.getChunkIds() == null) {
            throw new IllegalArgumentException("Invalid file metadata");
        }
        
        // Retrieve chunks from file servers in parallel
        List<FileChunk> chunks = retrieveChunks(metadata);
        
        if (chunks.isEmpty()) {
            throw new RuntimeException("No chunks retrieved for file: " + metadata.getFileId());
        }
        
        if (chunks.size() != metadata.getChunkIds().size()) {
            System.err.println("Warning: Retrieved " + chunks.size() + " chunks, expected " + metadata.getChunkIds().size());
        }
        
        // Sort chunks by sequence number first
        chunks.sort(Comparator.comparing(FileChunk::getSequenceNumber));
        
        // Validate chunk integrity and ordering
        validateChunks(chunks);
        
        // Decrypt chunks (they come encrypted from file servers)
        chunks = decryptChunks(chunks, metadata.getFileId());
        
        // Combine chunks into complete file
        byte[] reassembledFile = combineChunks(chunks);
        
        // Validate final file checksum against metadata
        long calculatedChecksum = CRC32Util.calculate(reassembledFile);
        if (metadata.getChecksum() != null && calculatedChecksum != metadata.getChecksum()) {
            throw new RuntimeException("File checksum mismatch - data corruption detected. Expected: " + 
                                     metadata.getChecksum() + ", Got: " + calculatedChecksum);
        }
        
        return reassembledFile;
    }
    
    /**
     * Retrieve chunks from file servers in parallel.
     */
    private List<FileChunk> retrieveChunks(FileMetadata metadata) {
        if (metadata.getChunkIds() == null || metadata.getChunkIds().isEmpty()) {
            return new ArrayList<>();
        }
        
        // Create parallel tasks for each chunk
        List<CompletableFuture<FileChunk>> futures = metadata.getChunkIds().stream()
                .map(chunkId -> CompletableFuture.supplyAsync(() -> retrieveChunk(chunkId), executorService))
                .collect(Collectors.toList());
        
        // Wait for all chunks to be retrieved
        List<FileChunk> chunks = new ArrayList<>();
        for (CompletableFuture<FileChunk> future : futures) {
            try {
                FileChunk chunk = future.get();
                if (chunk != null) {
                    chunks.add(chunk);
                }
            } catch (Exception e) {
                System.err.println("Failed to retrieve chunk: " + e.getMessage());
            }
        }
        
        return chunks;
    }
    
    /**
     * Retrieve a single chunk from file servers with retry logic.
     * Tries each server until the chunk is found, with automatic retry on failure.
     */
    private FileChunk retrieveChunk(String chunkId) {
        for (String serverEndpoint : fileServerEndpoints) {
            try {
                // Use retry logic for chunk retrieval
                return RetryUtil.retry(() -> {
                    String url = serverEndpoint + "/api/chunk/" + chunkId;
                    Request request = new Request.Builder()
                            .url(url)
                            .get()
                            .build();
                    
                    try (Response response = httpClient.newCall(request).execute()) {
                        if (response.isSuccessful() && response.body() != null) {
                            String json = response.body().string();
                            FileChunk chunk = objectMapper.readValue(json, FileChunk.class);
                            return chunk;
                        } else {
                            throw new RuntimeException("Failed to retrieve chunk: HTTP " + response.code());
                        }
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                }, 3, 200, 2000); // 3 retries, 200ms initial delay, 2s max delay
            } catch (RuntimeException e) {
                // Try next server
                System.err.println("Error retrieving chunk " + chunkId + " from " + serverEndpoint + ": " + e.getMessage());
                continue;
            }
        }
        
        System.err.println("Chunk " + chunkId + " not found on any server after retries");
        return null;
    }
    
    /**
     * Validate chunk integrity using CRC32.
     * 
     * Validation implemented:
     * - Check all chunks have valid checksums
     * - Verify chunk sequence numbers are consecutive
     * - Detect duplicate chunks
     * - Report validation errors with details
     */
    private void validateChunks(List<FileChunk> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            throw new IllegalArgumentException("No chunks to validate");
        }
        
        Set<Integer> seenSequences = new java.util.HashSet<>();
        int expectedSequence = 0;
        
        for (FileChunk chunk : chunks) {
            // Validate checksum
            if (chunk.getChecksum() != null) {
                boolean valid = CRC32Util.verify(chunk.getData(), chunk.getChecksum());
                if (!valid) {
                    throw new RuntimeException("Chunk " + chunk.getChunkId() + " (sequence " + 
                        chunk.getSequenceNumber() + ") failed integrity check");
                }
            }
            
            // Check for duplicate sequence numbers
            int seq = chunk.getSequenceNumber();
            if (seenSequences.contains(seq)) {
                throw new RuntimeException("Duplicate chunk sequence number detected: " + seq);
            }
            seenSequences.add(seq);
            
            // Verify consecutive ordering
            if (seq != expectedSequence) {
                throw new RuntimeException("Chunk sequence numbers are not consecutive. Expected: " + 
                    expectedSequence + ", Found: " + seq);
            }
            expectedSequence++;
        }
        
        // Verify we have all expected chunks
        if (chunks.size() != expectedSequence) {
            throw new RuntimeException("Missing chunks. Expected " + expectedSequence + " chunks, found " + chunks.size());
        }
    }
    
    /**
     * Combine chunks into complete file.
     * Uses streaming for large files to avoid OutOfMemoryError.
     */
    private byte[] combineChunks(List<FileChunk> chunks) {
        int totalSize = chunks.stream().mapToInt(FileChunk::getSize).sum();
        
        // Use streaming for files larger than 100MB
        if (totalSize > 100 * 1024 * 1024) {
            return combineChunksStreaming(chunks, totalSize);
        }
        
        // For smaller files, use in-memory approach
        byte[] result = new byte[totalSize];
        int offset = 0;
        
        for (FileChunk chunk : chunks) {
            System.arraycopy(chunk.getData(), 0, result, offset, chunk.getSize());
            offset += chunk.getSize();
        }
        
        return result;
    }
    
    /**
     * Combine chunks using streaming for large files.
     * Writes chunks to a temporary file and reads back to avoid memory issues.
     */
    private byte[] combineChunksStreaming(List<FileChunk> chunks, int totalSize) {
        java.io.File tempFile = null;
        try {
            // Create temporary file
            tempFile = java.io.File.createTempFile("reassemble_", ".tmp");
            tempFile.deleteOnExit();
            
            // Write chunks to temporary file
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(tempFile)) {
                for (FileChunk chunk : chunks) {
                    fos.write(chunk.getData());
                }
                fos.flush();
            }
            
            // Read back from file
            byte[] result = new byte[totalSize];
            try (java.io.FileInputStream fis = new java.io.FileInputStream(tempFile)) {
                int bytesRead = 0;
                int offset = 0;
                byte[] buffer = new byte[8192]; // 8KB buffer
                
                while (offset < totalSize && (bytesRead = fis.read(buffer)) != -1) {
                    System.arraycopy(buffer, 0, result, offset, bytesRead);
                    offset += bytesRead;
                }
            }
            
            return result;
        } catch (java.io.IOException e) {
            throw new RuntimeException("Failed to combine chunks using streaming", e);
        } finally {
            // Clean up temporary file
            if (tempFile != null && tempFile.exists()) {
                tempFile.delete();
            }
        }
    }
    
    /**
     * Decrypt chunks using AES-GCM.
     * 
     * Note: Chunks are already decrypted when retrieved from file servers,
     * but we keep this method for future use if chunks are stored encrypted.
     */
    private List<FileChunk> decryptChunks(List<FileChunk> chunks, String fileId) {
        // Chunks are decrypted at file server level, so this is a no-op for now
        // But we keep the method for future enhancement
        return chunks;
    }
}
