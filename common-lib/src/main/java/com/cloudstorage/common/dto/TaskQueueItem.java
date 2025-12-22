package com.cloudstorage.common.dto;

import java.util.UUID;

/**
 * Task queue item representing a file upload/processing task.
 * Tasks move through three stages: WAITING -> RUNNING -> COMPLETED
 */
public class TaskQueueItem {
    
    public enum TaskStatus {
        WAITING,    // Task is in waiting queue, waiting for resources
        RUNNING,    // Task is being processed (file servers, aggregator active)
        COMPLETED   // Task is completed, can clean up resources
    }
    
    private String taskId;
    private String fileId;
    private String filename;
    private Long ownerId;
    private TaskStatus status;
    private long createdAt;
    private long startedAt;
    private long completedAt;
    private String errorMessage;
    
    public TaskQueueItem() {
        this.taskId = UUID.randomUUID().toString();
        this.status = TaskStatus.WAITING;
        this.createdAt = System.currentTimeMillis();
    }
    
    public TaskQueueItem(String fileId, String filename, Long ownerId) {
        this();
        this.fileId = fileId;
        this.filename = filename;
        this.ownerId = ownerId;
    }
    
    public String getTaskId() { return taskId; }
    public void setTaskId(String taskId) { this.taskId = taskId; }
    
    public String getFileId() { return fileId; }
    public void setFileId(String fileId) { this.fileId = fileId; }
    
    public String getFilename() { return filename; }
    public void setFilename(String filename) { this.filename = filename; }
    
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    
    public TaskStatus getStatus() { return status; }
    public void setStatus(TaskStatus status) { 
        this.status = status;
        if (status == TaskStatus.RUNNING && startedAt == 0) {
            startedAt = System.currentTimeMillis();
        } else if (status == TaskStatus.COMPLETED && completedAt == 0) {
            completedAt = System.currentTimeMillis();
        }
    }
    
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    
    public long getStartedAt() { return startedAt; }
    public void setStartedAt(long startedAt) { this.startedAt = startedAt; }
    
    public long getCompletedAt() { return completedAt; }
    public void setCompletedAt(long completedAt) { this.completedAt = completedAt; }
    
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
}