/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * File metadata DTO for tracking file information across the system.
 * 
 * Future enhancements: versioning support, file tags, sharing permissions,
 * access control lists (ACL), file history/audit trail, and
 * metadata indexing for search functionality.
 */
public class FileMetadata {
    @JsonProperty("fileId")
    private String fileId; // UUID
    
    @JsonProperty("filename")
    private String filename;
    
    @JsonProperty("ownerId")
    private Long ownerId;
    
    @JsonProperty("size")
    private Long size; // File size in bytes
    
    @JsonProperty("chunkCount")
    private Integer chunkCount;
    
    @JsonProperty("chunkIds")
    private List<String> chunkIds; // List of chunk identifiers
    
    @JsonProperty("checksum")
    private Long checksum; // CRC32 checksum
    
    @JsonProperty("uploadedAt")
    private Long uploadedAt; // Unix timestamp
    
    @JsonProperty("modifiedAt")
    private Long modifiedAt; // Unix timestamp
    
    @JsonProperty("mimeType")
    private String mimeType; // e.g., "text/plain", "image/png"
    
    // Future enhancements: version, tags, permissions, encryptionKeyId, etc.

    public FileMetadata() {
    }

    public FileMetadata(String fileId, String filename, Long ownerId, Long size) {
        this.fileId = fileId;
        this.filename = filename;
        this.ownerId = ownerId;
        this.size = size;
        this.uploadedAt = System.currentTimeMillis();
        this.modifiedAt = this.uploadedAt;
    }

    public String getFileId() {
        return fileId;
    }

    public void setFileId(String fileId) {
        this.fileId = fileId;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public Long getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(Long ownerId) {
        this.ownerId = ownerId;
    }

    public Long getSize() {
        return size;
    }

    public void setSize(Long size) {
        this.size = size;
    }

    public Integer getChunkCount() {
        return chunkCount;
    }

    public void setChunkCount(Integer chunkCount) {
        this.chunkCount = chunkCount;
    }

    public List<String> getChunkIds() {
        return chunkIds;
    }

    public void setChunkIds(List<String> chunkIds) {
        this.chunkIds = chunkIds;
    }

    public Long getChecksum() {
        return checksum;
    }

    public void setChecksum(Long checksum) {
        this.checksum = checksum;
    }

    public Long getUploadedAt() {
        return uploadedAt;
    }

    public void setUploadedAt(Long uploadedAt) {
        this.uploadedAt = uploadedAt;
    }

    public Long getModifiedAt() {
        return modifiedAt;
    }

    public void setModifiedAt(Long modifiedAt) {
        this.modifiedAt = modifiedAt;
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }
}
