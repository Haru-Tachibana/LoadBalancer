/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.dto;

/**
 * File permission model.
 * Represents access permissions for a file.
 */
public class Permission {
    
    public enum PermissionType {
        READ, WRITE, DELETE, ADMIN
    }
    
    private Long id;
    private String fileId;
    private Long userId;
    private PermissionType permissionType;
    private Long grantedBy;
    private Long grantedAt;
    
    public Permission() {
    }
    
    public Permission(String fileId, Long userId, PermissionType permissionType) {
        this.fileId = fileId;
        this.userId = userId;
        this.permissionType = permissionType;
        this.grantedAt = System.currentTimeMillis();
    }
    
    public Long getId() {
        return id;
    }
    
    public void setId(Long id) {
        this.id = id;
    }
    
    public String getFileId() {
        return fileId;
    }
    
    public void setFileId(String fileId) {
        this.fileId = fileId;
    }
    
    public Long getUserId() {
        return userId;
    }
    
    public void setUserId(Long userId) {
        this.userId = userId;
    }
    
    public PermissionType getPermissionType() {
        return permissionType;
    }
    
    public void setPermissionType(PermissionType permissionType) {
        this.permissionType = permissionType;
    }
    
    public Long getGrantedBy() {
        return grantedBy;
    }
    
    public void setGrantedBy(Long grantedBy) {
        this.grantedBy = grantedBy;
    }
    
    public Long getGrantedAt() {
        return grantedAt;
    }
    
    public void setGrantedAt(Long grantedAt) {
        this.grantedAt = grantedAt;
    }
}
