package com.cloudstorage.aggregator.service;

import com.cloudstorage.common.dto.FileMetadata;

/**
 * Service interface for chunk reassembly operations.
 * 
 * Future enhancements:
 * - Streaming reassembly for large files
 * - Partial reassembly (specific byte ranges)
 * - Reassembly progress tracking
 * - Chunk validation without full reassembly
 */
public interface ChunkReassemblyService {
    
    /**
     * Reassemble a file from its chunks.
     * 
     * @param metadata File metadata containing chunk information
     * @return Reassembled file data
     */
    byte[] reassembleFile(FileMetadata metadata);
    
    // Note: Chunk validation is implemented in ChunkReassemblyServiceImpl
    // 
    // Future enhancements:
    // - byte[] reassembleFileRange(FileMetadata metadata, long startByte, long endByte)
    // - ReassemblyProgress getReassemblyProgress(String fileId)
    // - boolean validateChunks(FileMetadata metadata) - public method
}
