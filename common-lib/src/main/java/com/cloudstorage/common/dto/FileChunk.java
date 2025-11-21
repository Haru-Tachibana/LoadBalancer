/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * File chunk DTO representing a portion of a file.
 * 
 * Note: Chunk ordering/sequence number validation is implemented in ChunkReassemblyServiceImpl.
 * Future enhancements:
 * chunk replication metadata, chunk health status,
 * and chunk expiration/cleanup policies.
 */
public class FileChunk {
    @JsonProperty("chunkId")
    private String chunkId; // UUID
    
    @JsonProperty("fileId")
    private String fileId; // Parent file ID
    
    @JsonProperty("sequenceNumber")
    private Integer sequenceNumber; // Order in file
    
    @JsonProperty("data")
    private byte[] data; // Chunk binary data
    
    @JsonProperty("size")
    private Integer size; // Chunk size in bytes
    
    @JsonProperty("checksum")
    private Long checksum; // CRC32 checksum of chunk
    
    @JsonProperty("serverId")
    private String serverId; // Which file-server stored this chunk
    
    // Future enhancements: replicaCount, healthStatus, createdAt, etc.

    public FileChunk() {
    }

    public FileChunk(String chunkId, String fileId, Integer sequenceNumber, byte[] data) {
        this.chunkId = chunkId;
        this.fileId = fileId;
        this.sequenceNumber = sequenceNumber;
        this.data = data;
        this.size = data != null ? data.length : 0;
    }

    public String getChunkId() {
        return chunkId;
    }

    public void setChunkId(String chunkId) {
        this.chunkId = chunkId;
    }

    public String getFileId() {
        return fileId;
    }

    public void setFileId(String fileId) {
        this.fileId = fileId;
    }

    public Integer getSequenceNumber() {
        return sequenceNumber;
    }

    public void setSequenceNumber(Integer sequenceNumber) {
        this.sequenceNumber = sequenceNumber;
    }

    public byte[] getData() {
        return data;
    }

    public void setData(byte[] data) {
        this.data = data;
        this.size = data != null ? data.length : 0;
    }

    public Integer getSize() {
        return size;
    }

    public void setSize(Integer size) {
        this.size = size;
    }

    public Long getChecksum() {
        return checksum;
    }

    public void setChecksum(Long checksum) {
        this.checksum = checksum;
    }

    public String getServerId() {
        return serverId;
    }

    public void setServerId(String serverId) {
        this.serverId = serverId;
    }
}
