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
        
        // Log the URLs being used for debugging
        System.out.println("HttpClientService initialized:");
        System.out.println("  LOAD_BALANCER_URL: " + this.loadBalancerUrl);
        System.out.println("  AGGREGATOR_URL: " + this.aggregatorUrl);
        
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .connectionPool(new okhttp3.ConnectionPool(10, 5, TimeUnit.MINUTES)) // Reuse connections
                .retryOnConnectionFailure(true) // Retry on connection failures
                .protocols(java.util.Arrays.asList(okhttp3.Protocol.HTTP_1_1)) // Force HTTP/1.1 for VM compatibility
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
        String reassembleUrl = aggregatorUrl + "/api/reassemble";
        System.out.println("Requesting file reassembly from: " + reassembleUrl);
        System.out.println("File: " + metadata.getFilename() + " (" + metadata.getChunkCount() + " chunks)");
        
        // Test connectivity first with a shorter timeout
        if (!testAggregatorConnectivity()) {
            throw new IOException("Cannot connect to aggregator at " + aggregatorUrl + 
                ". Please verify:\n" +
                "1. Containers are running: docker compose -p loadbalancer ps\n" +
                "2. AGGREGATOR_URL is correct (currently: " + aggregatorUrl + ")\n" +
                "3. If running in VM, ensure host.docker.internal resolves to your Mac's IP\n" +
                "   Try: ping host.docker.internal or use your Mac's IP address instead");
        }
        
        String json = objectMapper.writeValueAsString(metadata);
        okhttp3.RequestBody body = okhttp3.RequestBody.create(
            json,
            okhttp3.MediaType.parse("application/json")
        );
        
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url(reassembleUrl)
                .post(body)
                .header("Content-Type", "application/json")
                .build();
        
        // Use reasonable timeouts for reassembly
        // Note: Large files may take time to download, so we use longer read timeout
        OkHttpClient reassemblyClient = httpClient.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)  // 2 minutes for large files
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        
        // Retry logic for connection issues (e.g., "new connection" errors)
        int maxRetries = 3;
        int retryDelay = 500; // 500ms between retries
        
        for (int attempt = 0; attempt < maxRetries; attempt++) {
            try {
                System.out.println("Reassembly attempt " + (attempt + 1) + "/" + maxRetries);
                try (okhttp3.Response response = reassemblyClient.newCall(request).execute()) {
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
                    
                    // Success! Read the reassembled file data
                    if (response.body() == null) {
                        System.out.println("Warning: Response body is null");
                        return new byte[0];
                    }
                    
                    // Get content length for progress tracking
                    long contentLength = response.body().contentLength();
                    System.out.println("Reading file data: " + contentLength + " bytes");
                    
                    // Read the file data (this may take time for large files)
                    byte[] fileData = response.body().bytes();
                    System.out.println("Successfully read " + fileData.length + " bytes from aggregator");
                    
                    return fileData;
                }
            } catch (java.net.ConnectException e) {
                // Connection refused - aggregator not reachable
                String errorMsg = "Cannot connect to aggregator at " + aggregatorUrl + 
                    "\nError: " + e.getMessage() +
                    "\n\nTroubleshooting:\n" +
                    "1. Verify containers are running: docker compose -p loadbalancer ps\n" +
                    "2. Check if aggregator is healthy: curl " + aggregatorUrl + "/health\n" +
                    "3. If running in VM, 'host.docker.internal' may not work. Try:\n" +
                    "   - Find your Mac's IP: ifconfig | grep 'inet ' (on Mac)\n" +
                    "   - Use that IP instead: AGGREGATOR_URL=http://<MAC_IP>:8090";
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
                    throw new IOException(errorMsg, e);
                }
            } catch (java.net.SocketTimeoutException e) {
                // Timeout - connection hangs
                String errorMsg = "Connection timeout to aggregator at " + aggregatorUrl + 
                    "\nThe connection is hanging, which suggests a network connectivity issue.\n" +
                    "\nTroubleshooting:\n" +
                    "1. Verify containers are running: docker compose -p loadbalancer ps\n" +
                    "2. Test connectivity from VM: curl -v --connect-timeout 5 " + aggregatorUrl + "/health\n" +
                    "3. If 'host.docker.internal' doesn't work from VM, use your Mac's IP address:\n" +
                    "   - Find Mac IP: ifconfig | grep 'inet ' (on Mac terminal)\n" +
                    "   - Set: export AGGREGATOR_URL=http://<MAC_IP>:8090\n" +
                    "   - Set: export LOAD_BALANCER_URL=http://<MAC_IP>:8080";
                if (attempt < maxRetries - 1) {
                    System.out.println("Timeout error: " + e.getMessage() + ", retrying... (attempt " + (attempt + 1) + "/" + maxRetries + ")");
                    try {
                        Thread.sleep(retryDelay * (attempt + 1)); // Exponential backoff
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted during retry", ie);
                    }
                    continue;
                } else {
                    throw new IOException(errorMsg, e);
                }
            } catch (IOException e) {
                // Re-throw IOExceptions on last attempt
                if (attempt == maxRetries - 1) {
                    // Enhance error message on final failure
                    String errorMsg = e.getMessage();
                    if (errorMsg != null && (errorMsg.contains("Connection") || errorMsg.contains("timeout"))) {
                        errorMsg += "\n\nNetwork connectivity issue detected. Please check:\n" +
                            "1. AGGREGATOR_URL=" + aggregatorUrl + " is correct\n" +
                            "2. Containers are running and healthy\n" +
                            "3. If using host.docker.internal from VM, it may not work - use Mac's IP instead";
                    }
                    throw new IOException(errorMsg, e);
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
     * Test connectivity to aggregator with a quick health check.
     * 
     * @return true if aggregator is reachable
     */
    private boolean testAggregatorConnectivity() {
        // Try multiple times with retry logic for VM network issues
        int maxAttempts = 3;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String healthUrl = aggregatorUrl + "/health";
                System.out.println("Testing connectivity to aggregator (attempt " + attempt + "/" + maxAttempts + "): " + healthUrl);
                
                // Validate URL format
                if (!healthUrl.startsWith("http://") && !healthUrl.startsWith("https://")) {
                    System.err.println("✗ Invalid URL format: " + healthUrl);
                    return false;
                }
                
                okhttp3.Request healthRequest = new okhttp3.Request.Builder()
                        .url(healthUrl)
                        .get()
                        .header("User-Agent", "CloudStorage-Client/1.0")
                        .build();
                
                // Use reasonable timeout for connectivity test (10 seconds for VM network latency)
                OkHttpClient testClient = httpClient.newBuilder()
                        .connectTimeout(10, TimeUnit.SECONDS)
                        .readTimeout(10, TimeUnit.SECONDS)
                        .protocols(java.util.Arrays.asList(okhttp3.Protocol.HTTP_1_1)) // Force HTTP/1.1
                        .build();
                
                try (okhttp3.Response response = testClient.newCall(healthRequest).execute()) {
                    boolean reachable = response.isSuccessful();
                    if (!reachable) {
                        System.err.println("Aggregator health check failed: " + response.code() + " " + response.message());
                        if (attempt < maxAttempts) {
                            System.out.println("Retrying...");
                            Thread.sleep(1000 * attempt); // Exponential backoff
                            continue;
                        }
                    } else {
                        System.out.println("✓ Aggregator connectivity test passed");
                        return true;
                    }
                }
            } catch (java.net.ConnectException e) {
                System.err.println("✗ Cannot connect to aggregator (attempt " + attempt + "/" + maxAttempts + "): " + e.getMessage());
                if (attempt < maxAttempts) {
                    System.out.println("  Retrying in " + attempt + " second(s)...");
                    try {
                        Thread.sleep(1000 * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                    continue;
                } else {
                    System.err.println("  This usually means:");
                    System.err.println("  1. Aggregator container is not running");
                    System.err.println("  2. Firewall is blocking port 8090");
                    System.err.println("  3. Network routing issue from VM to Mac");
                    System.err.println("  4. Java/OkHttp network stack issue in VM");
                    return false;
                }
            } catch (java.net.SocketTimeoutException e) {
                System.err.println("✗ Connection timeout to aggregator (attempt " + attempt + "/" + maxAttempts + "): " + e.getMessage());
                if (attempt < maxAttempts) {
                    System.out.println("  Retrying...");
                    try {
                        Thread.sleep(1000 * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                    continue;
                } else {
                    System.err.println("  The aggregator may be slow to respond or network latency is high");
                    return false;
                }
            } catch (Exception e) {
                System.err.println("✗ Aggregator connectivity test failed (attempt " + attempt + "/" + maxAttempts + "): " + e.getClass().getSimpleName() + " - " + e.getMessage());
                if (e.getCause() != null) {
                    System.err.println("  Cause: " + e.getCause().getMessage());
                }
                if (attempt < maxAttempts) {
                    System.out.println("  Retrying...");
                    try {
                        Thread.sleep(1000 * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                    continue;
                }
                return false;
            }
        }
        return false;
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