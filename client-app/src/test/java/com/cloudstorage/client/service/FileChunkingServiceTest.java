package com.cloudstorage.client.service;

import com.cloudstorage.common.dto.FileChunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * Unit tests for FileChunkingService.
 */
public class FileChunkingServiceTest {
    
    @TempDir
    Path tempDir;
    
    @Test
    public void testChunkFileSmallFile() throws IOException {
        FileChunkingService service = new FileChunkingService();
        File testFile = createTestFile("small test data", "test.txt");
        String fileId = UUID.randomUUID().toString();
        
        List<FileChunk> chunks = service.chunkFile(testFile, fileId);
        
        assertEquals(4, chunks.size(), "Small files should produce 4 chunks");
        assertEquals(0, chunks.get(0).getSequenceNumber(), "First chunk should have sequence 0");
        assertTrue(chunks.get(0).getSize() > 0, "First chunk should contain data");
        assertEquals(0, chunks.get(1).getSize(), "Second chunk should be empty");
        assertEquals(0, chunks.get(2).getSize(), "Third chunk should be empty");
        assertEquals(0, chunks.get(3).getSize(), "Fourth chunk should be empty");
        assertEquals(fileId, chunks.get(0).getFileId(), "Chunks should have correct fileId");
    }
    
    @Test
    public void testChunkFileMediumFile() throws IOException {
        FileChunkingService service = new FileChunkingService();
        // Create file between 1.44MB and 5.76MB (4 chunks with distributed data)
        int fileSize = 2 * 1024 * 1024; // 2MB
        File testFile = createTestFileWithSize(fileSize, "medium.txt");
        String fileId = UUID.randomUUID().toString();
        
        List<FileChunk> chunks = service.chunkFile(testFile, fileId);
        
        assertEquals(4, chunks.size(), "Medium files should produce 4 chunks");
        // Check that at least some chunks contain data (distribution may vary)
        int chunksWithData = 0;
        for (FileChunk chunk : chunks) {
            if (chunk.getSize() > 0) {
                chunksWithData++;
            }
        }
        assertTrue(chunksWithData >= 2, "At least 2 chunks should contain data");
    }
    
    @Test
    public void testChunkFileLargeFile() throws IOException {
        FileChunkingService service = new FileChunkingService();
        // Create file larger than 5.76MB (normal chunking)
        int fileSize = 10 * 1024 * 1024; // 10MB
        File testFile = createTestFileWithSize(fileSize, "large.txt");
        String fileId = UUID.randomUUID().toString();
        
        List<FileChunk> chunks = service.chunkFile(testFile, fileId);
        
        assertTrue(chunks.size() >= 7, "Large files should produce multiple chunks (10MB / 1.44MB = ~7 chunks)");
        for (FileChunk chunk : chunks) {
            assertNotNull(chunk.getChunkId(), "Each chunk should have a chunkId");
            assertEquals(fileId, chunk.getFileId(), "Each chunk should have correct fileId");
            assertNotNull(chunk.getSequenceNumber(), "Each chunk should have sequence number");
            assertNotNull(chunk.getChecksum(), "Each chunk should have checksum");
        }
    }
    
    @Test
    public void testChunkFileWithNullFileId() throws IOException {
        FileChunkingService service = new FileChunkingService();
        File testFile = createTestFile("test data", "test.txt");
        
        List<FileChunk> chunks = service.chunkFile(testFile, null);
        
        assertFalse(chunks.isEmpty(), "Should produce chunks even with null fileId");
        assertNotNull(chunks.get(0).getFileId(), "FileId should be generated");
    }
    
    @Test
    public void testChunkFileThrowsExceptionForNullFile() {
        FileChunkingService service = new FileChunkingService();
        assertThrows(IllegalArgumentException.class, () -> {
            service.chunkFile(null, UUID.randomUUID().toString());
        }, "Should throw exception for null file");
    }
    
    @Test
    public void testChunkFileThrowsExceptionForNonExistentFile() {
        FileChunkingService service = new FileChunkingService();
        File nonExistentFile = new File(tempDir.toFile(), "nonexistent.txt");
        
        assertThrows(IllegalArgumentException.class, () -> {
            service.chunkFile(nonExistentFile, UUID.randomUUID().toString());
        }, "Should throw exception for non-existent file");
    }
    
    @Test
    public void testChunkFileSequenceNumbers() throws IOException {
        FileChunkingService service = new FileChunkingService();
        File testFile = createTestFile("test data", "test.txt");
        String fileId = UUID.randomUUID().toString();
        
        List<FileChunk> chunks = service.chunkFile(testFile, fileId);
        
        for (int i = 0; i < chunks.size(); i++) {
            assertEquals(i, chunks.get(i).getSequenceNumber(), 
                "Chunk " + i + " should have sequence number " + i);
        }
    }
    
    @Test
    public void testChunkFileChecksums() throws IOException {
        FileChunkingService service = new FileChunkingService();
        File testFile = createTestFile("test data for checksum", "test.txt");
        String fileId = UUID.randomUUID().toString();
        
        List<FileChunk> chunks = service.chunkFile(testFile, fileId);
        
        for (FileChunk chunk : chunks) {
            assertNotNull(chunk.getChecksum(), "Each chunk should have a checksum");
            assertTrue(chunk.getChecksum() >= 0, "Checksum should be non-negative");
        }
    }
    
    @Test
    public void testCalculateChunkCount() {
        FileChunkingService service = new FileChunkingService();
        int chunkSize = service.getChunkSize();
        
        assertEquals(1, service.calculateChunkCount(1024), "Small file should need 1 chunk");
        assertEquals(1, service.calculateChunkCount(chunkSize), "File at chunk size should need 1 chunk");
        assertEquals(2, service.calculateChunkCount(chunkSize + 1), "File slightly larger than chunk size should need 2 chunks");
        assertEquals(10, service.calculateChunkCount(chunkSize * 10), "Large file should need multiple chunks");
    }
    
    @Test
    public void testGetChunkSize() {
        FileChunkingService service = new FileChunkingService();
        int chunkSize = service.getChunkSize();
        assertEquals((int)(1.44 * 1024 * 1024), chunkSize, "Default chunk size should be 1.44MB");
    }
    
    @Test
    public void testCustomChunkSize() {
        int customSize = 2 * 1024 * 1024; // 2MB
        FileChunkingService service = new FileChunkingService(customSize);
        assertEquals(customSize, service.getChunkSize(), "Service should use custom chunk size");
    }
    
    // Helper methods
    private File createTestFile(String content, String filename) throws IOException {
        File file = tempDir.resolve(filename).toFile();
        try (FileWriter writer = new FileWriter(file)) {
            writer.write(content);
        }
        return file;
    }
    
    private File createTestFileWithSize(int sizeBytes, String filename) throws IOException {
        File file = tempDir.resolve(filename).toFile();
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(file)) {
            byte[] data = new byte[Math.min(sizeBytes, 1024)];
            java.util.Random random = new java.util.Random();
            int written = 0;
            while (written < sizeBytes) {
                random.nextBytes(data);
                int toWrite = Math.min(data.length, sizeBytes - written);
                fos.write(data, 0, toWrite);
                written += toWrite;
            }
        }
        return file;
    }
}

