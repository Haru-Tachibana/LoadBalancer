package com.cloudstorage.client.service;

import com.cloudstorage.common.dto.FileChunk;
import com.cloudstorage.common.dto.FileMetadata;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * HTTP client service for communicating with load balancer and aggregator.
 */
public class HttpClientService {
    
    private static final String DEFAULT_LOAD_BALANCER_URL = "http://localhost:8080";
    private static final String DEFAULT_AGGREGATOR_URL = "http://localhost:8090";
    
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String loadBalancerUrl;
    private final String aggregatorUrl;
    
    public HttpClientService() {
        this.loadBalancerUrl = System.getenv().getOrDefault("LOAD_BALANCER_URL", DEFAULT_LOAD_BALANCER_URL);
        this.aggregatorUrl = System.getenv().getOrDefault("AGGREGATOR_URL", DEFAULT_AGGREGATOR_URL);
        this.objectMapper = new ObjectMapper();
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .connectionPool(new okhttp3.ConnectionPool(10, 5, TimeUnit.MINUTES)) // Reuse connections
                .retryOnConnectionFailure(true) // Retry on connection failures
                .build();
    }
    
    /**
     * Upload a chunk to the load balancer.
     * 
     * @param chunk The chunk to upload
     * @return Response JSON string
     * @throws IOException If upload fails
     */
    public String uploadChunk(FileChunk chunk) throws IOException {
        String json = objectMapper.writeValueAsString(chunk);
        okhttp3.RequestBody body = okhttp3.RequestBody.create(
            json,
            okhttp3.MediaType.parse("application/json")
        );
        
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url(loadBalancerUrl + "/api/chunk")
                .post(body)
                .header("Content-Type", "application/json")
                .build();
        
        try (okhttp3.Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                String errorBody = "";
                if (response.body() != null) {
                    try {
                        errorBody = response.body().string();
                    } catch (Exception e) {
                        errorBody = "Could not read error response";
                    }
                }
                throw new IOException("Upload failed: " + response.code() + " " + response.message() + 
                    (errorBody.isEmpty() ? "" : "\nServer response: " + errorBody));
            }
            return response.body() != null ? response.body().string() : "";
        }
    }
    
    /**
     * Request file reassembly from aggregator.
     * Includes retry logic with exponential backoff to wait for container startup.
     * 
     * @param metadata File metadata containing chunk information
     * @return Reassembled file data
     * @throws IOException If reassembly fails
     */
    public byte[] requestReassembly(FileMetadata metadata) throws IOException {
        String json = objectMapper.writeValueAsString(metadata);
        okhttp3.RequestBody body = okhttp3.RequestBody.create(
            json,
            okhttp3.MediaType.parse("application/json")
        );
        
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url(aggregatorUrl + "/api/reassemble")
                .post(body)
                .header("Content-Type", "application/json")
                .build();
        
        // Retry logic for connection issues (e.g., "new connection" errors)
        int maxRetries = 3;
        int retryDelay = 500; // 500ms between retries
        
        for (int attempt = 0; attempt < maxRetries; attempt++) {
            try {
                try (okhttp3.Response response = httpClient.newCall(request).execute()) {
                    if (!response.isSuccessful()) {
                        String errorBody = "";
                        if (response.body() != null) {
                            try {
                                errorBody = response.body().string();
                            } catch (Exception e) {
                                errorBody = "Could not read error response";
                            }
                        }
                        
                        // If it's a server error (5xx), retry; if client error (4xx), don't retry
                        if (response.code() >= 500 && attempt < maxRetries - 1) {
                            System.out.println("Server error " + response.code() + ", retrying... (attempt " + (attempt + 1) + "/" + maxRetries + ")");
                            Thread.sleep(retryDelay * (attempt + 1)); // Exponential backoff
                            continue;
                        }
                    
                        // Provide more helpful error message
                        String errorMsg = "Reassembly failed: " + response.code() + " " + response.message();
                        if (!errorBody.isEmpty()) {
                            errorMsg += "\nServer response: " + errorBody;
                        }
                        
                        // Check if it's a connection error (aggregator not running)
                        if (response.code() == 0 || errorMsg.contains("Connection refused") || errorMsg.contains("Failed to connect")) {
                            errorMsg += "\n\nThe aggregator service is not running. " +
                                       "Containers should start automatically when needed. " +
                                       "If this error persists, please start containers manually: docker compose --profile processing up -d";
                        }
                        
                        // If chunks are missing, suggest re-uploading
                        if (errorBody.contains("No chunks retrieved") || errorBody.contains("not found on any server") || 
                            errorBody.contains("Missing chunks") || errorBody.contains("Chunk") && errorBody.contains("not found")) {
                            errorMsg += "\n\nThis file's chunks are missing from the storage servers. " +
                                       "This may have occurred if the file was created/updated with an older version of the app. " +
                                       "Please try re-uploading the file.";
                        }
                        
                        throw new IOException(errorMsg);
                    }
                    
                    // Success! Return the reassembled file data
                    return response.body() != null ? response.body().bytes() : new byte[0];
                }
            } catch (java.net.ConnectException | java.net.SocketTimeoutException e) {
                // Connection errors - retry if we have attempts left
                if (attempt < maxRetries - 1) {
                    System.out.println("Connection error: " + e.getMessage() + ", retrying... (attempt " + (attempt + 1) + "/" + maxRetries + ")");
                    try {
                        Thread.sleep(retryDelay * (attempt + 1)); // Exponential backoff
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted during retry", ie);
                    }
                    continue;
                } else {
                    throw new IOException("Failed to connect to aggregator after " + maxRetries + " attempts: " + e.getMessage(), e);
                }
            } catch (IOException e) {
                // Re-throw IOExceptions on last attempt
                if (attempt == maxRetries - 1) {
                    throw e;
                }
                // Retry on other IOExceptions if it's a connection-related error
                String errorMsg = e.getMessage();
                if (errorMsg != null && (errorMsg.contains("Connection") || errorMsg.contains("timeout"))) {
                    System.out.println("IO error: " + errorMsg + ", retrying... (attempt " + (attempt + 1) + "/" + maxRetries + ")");
                    try {
                        Thread.sleep(retryDelay * (attempt + 1));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted during retry", ie);
                    }
                    continue;
                }
                // Don't retry on other IOExceptions
                throw e;
            } catch (Exception e) {
                throw new IOException("Unexpected error during reassembly: " + e.getMessage(), e);
            }
        }
        
        throw new IOException("Failed to reassemble file after " + maxRetries + " attempts");
    }
    
    /**
     * Delete a chunk via load balancer.
     * 
     * @param chunkId The chunk ID to delete
     * @return true if deleted successfully
     * @throws IOException If deletion fails
     */
    public boolean deleteChunk(String chunkId) throws IOException {
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url(loadBalancerUrl + "/api/chunk/" + chunkId)
                .delete()
                .build();
        
        try (okhttp3.Response response = httpClient.newCall(request).execute()) {
            return response.isSuccessful();
        }
    }
    
    /**
     * Notify load balancer that scaling is needed for a large file upload.
     * This triggers container startup (aggregator, file servers).
     * 
     * @param fileId File ID
     * @param filename Filename
     * @param fileSize File size in bytes
     * @throws IOException If notification fails
     */
    public void notifyScalingNeeded(String fileId, String filename, long fileSize) throws IOException {
        // Create a simple JSON payload
        String json = String.format(
            "{\"fileId\":\"%s\",\"filename\":\"%s\",\"fileSize\":%d,\"requiresScaling\":true}",
            fileId, filename.replace("\"", "\\\""), fileSize
        );
        
        okhttp3.RequestBody body = okhttp3.RequestBody.create(
            json,
            okhttp3.MediaType.parse("application/json")
        );
        
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url(loadBalancerUrl + "/api/scale/notify")
                .post(body)
                .header("Content-Type", "application/json")
                .build();
        
        try (okhttp3.Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                // Don't throw - scaling notification is best-effort
                System.err.println("Scaling notification failed: " + response.code() + " " + response.message());
            }
        }
    }
    
    /**
     * Notify load balancer that containers are needed for an operation (download, etc.).
     * This triggers container startup (aggregator, file servers) if not already running.
     * 
     * @param operationType Type of operation ("download", "upload", etc.)
     * @param fileId File ID
     * @param filename Filename
     * @throws IOException If notification fails
     */
    public void notifyContainersNeeded(String operationType, String fileId, String filename) throws IOException {
        // Create a simple JSON payload
        String json = String.format(
            "{\"operationType\":\"%s\",\"fileId\":\"%s\",\"filename\":\"%s\",\"containersNeeded\":true}",
            operationType, fileId, filename.replace("\"", "\\\"")
        );
        
        okhttp3.RequestBody body = okhttp3.RequestBody.create(
            json,
            okhttp3.MediaType.parse("application/json")
        );
        
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url(loadBalancerUrl + "/api/scale/notify")
                .post(body)
                .header("Content-Type", "application/json")
                .build();
        
        try (okhttp3.Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                // Don't throw - container notification is best-effort
                System.err.println("Container notification failed: " + response.code() + " " + response.message());
            }
        }
    }
    
    /**
     * Notify that a task has completed.
     * Sends notification to load balancer which forwards to host-manager via MQTT.
     * Host-manager tracks active jobs and stops containers when queue is empty.
     * 
     * @param taskType Type of task (upload/download)
     * @param fileId File ID
     * @param success Whether the task completed successfully
     */
    public void notifyTaskCompleted(String taskType, String fileId, boolean success) {
        try {
            String json = String.format(
                "{\"taskType\":\"%s\",\"fileId\":\"%s\",\"success\":%b}",
                taskType, fileId, success
            );
            
            okhttp3.RequestBody body = okhttp3.RequestBody.create(
                json,
                okhttp3.MediaType.parse("application/json")
            );
            
            okhttp3.Request request = new okhttp3.Request.Builder()
                    .url(loadBalancerUrl + "/api/task/completed")
                    .post(body)
                    .header("Content-Type", "application/json")
                    .build();
            
            try (okhttp3.Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    System.err.println("Task completion notification failed: " + response.code() + " " + response.message());
                }
            }
        } catch (Exception e) {
            // Don't throw - task completion notification is best-effort
            System.err.println("Failed to notify task completion: " + e.getMessage());
        }
    }
    
    /**
     * Check if load balancer is healthy.
     * 
     * @return true if healthy
     */
    public boolean checkLoadBalancerHealth() {
        try {
            okhttp3.Request request = new okhttp3.Request.Builder()
                    .url(loadBalancerUrl + "/health")
                    .get()
                    .build();
            
            try (okhttp3.Response response = httpClient.newCall(request).execute()) {
                return response.isSuccessful();
            }
        } catch (IOException e) {
            return false;
        }
    }
    
    /**
     * Fetch file metadata list from server for a user.
     * 
     * @param userId User ID
     * @return List of FileMetadata objects
     * @throws IOException If fetch fails
     */
    @SuppressWarnings("unchecked")
    public java.util.List<FileMetadata> fetchFiles(Long userId) throws IOException {
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url(aggregatorUrl + "/api/files/" + userId)
                .get()
                .build();
        
        // Use shorter timeout for sync operations (5 seconds)
        OkHttpClient syncClient = httpClient.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build();
        
        try (okhttp3.Response response = syncClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Failed to fetch files: " + response.code() + " " + response.message());
            }
            
            String json = response.body() != null ? response.body().string() : "[]";
            java.util.List<Map<String, Object>> fileList = objectMapper.readValue(json, 
                objectMapper.getTypeFactory().constructCollectionType(java.util.List.class, Map.class));
            
            java.util.List<FileMetadata> files = new java.util.ArrayList<>();
            for (Map<String, Object> fileMap : fileList) {
                FileMetadata metadata = new FileMetadata();
                metadata.setFileId((String) fileMap.get("fileId"));
                metadata.setFilename((String) fileMap.get("filename"));
                metadata.setOwnerId(((Number) fileMap.get("ownerId")).longValue());
                metadata.setSize(((Number) fileMap.get("size")).longValue());
                metadata.setChunkCount(((Number) fileMap.get("chunkCount")).intValue());
                metadata.setChecksum(((Number) fileMap.get("checksum")).longValue());
                metadata.setUploadedAt(((Number) fileMap.get("uploadedAt")).longValue());
                metadata.setModifiedAt(((Number) fileMap.get("modifiedAt")).longValue());
                metadata.setMimeType((String) fileMap.get("mimeType"));
                
                // Set chunk IDs
                if (fileMap.get("chunkIds") instanceof java.util.List) {
                    java.util.List<String> chunkIds = (java.util.List<String>) fileMap.get("chunkIds");
                    metadata.setChunkIds(chunkIds);
                }
                
                files.add(metadata);
            }
            return files;
        }
    }
    
    /**
     * Wait for processing containers to be ready.
     * Calls load balancer endpoint that blocks until containers are healthy.
     * NO HARD-CODED DELAYS - event-driven waiting!
     * 
     * @param operationType Type of operation (upload/download)
     * @throws IOException If waiting fails or timeout occurs
     */
    public void waitForContainersReady(String operationType) throws IOException {
        System.out.println("Waiting for processing containers to be ready...");
        
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url(loadBalancerUrl + "/api/containers/wait-ready?operation=" + operationType)
                .get()
                .build();
        
        // Use longer timeout for this blocking call (15 seconds)
        OkHttpClient longTimeoutClient = httpClient.newBuilder()
                .readTimeout(15, TimeUnit.SECONDS)
                .build();
        
        try (okhttp3.Response response = longTimeoutClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                String body = response.body() != null ? response.body().string() : "";
                throw new IOException("Containers not ready: " + response.code() + " - " + body);
            }
            
            String body = response.body() != null ? response.body().string() : "";
            System.out.println("Containers are ready: " + body);
        } catch (java.net.SocketTimeoutException e) {
            throw new IOException("Timeout waiting for containers to start. Please try again.", e);
        }
    }
}