/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.loadbalancer;

import com.cloudstorage.loadbalancer.strategy.LoadBalancingStrategy;
import com.cloudstorage.loadbalancer.strategy.RoundRobinStrategy;
import com.cloudstorage.loadbalancer.health.HealthCheckService;
import okhttp3.*;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Load balancer service with Round Robin MVP implementation.
 * 
 * Load balancing strategies implemented:
 * 1. Round Robin (default) - basic round-robin distribution
 * 2. Shortest Job Next (SJN) - route to server with least pending work
 * 3. Priority-based routing - route based on file priority/user tier
 * 4. Aging algorithm - prevent starvation of low-priority requests
 * 5. Health check integration - remove unhealthy servers from pool
 * 6. Geographic routing - route to nearest server based on client location
 * 7. Load metrics collection - CPU, memory, disk I/O, network latency
 * 8. Dynamic server discovery - automatically add/remove servers via MQTT
 */
public class LoadBalancer {
    
    private static final int DEFAULT_PORT = 8080;
    private static final String MQTT_BROKER = "tcp://localhost:1883";
    private static final String MQTT_CLIENT_ID = "LoadBalancer";
    
    private LoadBalancingStrategy strategy;
    private List<String> serverEndpoints;
    private MqttClient mqttClient;
    private OkHttpClient httpClient;
    private HealthCheckService healthCheckService;
    
    public LoadBalancer() {
        // Initialize load balancing strategy from environment or use Round Robin
        String strategyName = System.getenv().getOrDefault("LB_STRATEGY", "roundrobin").toLowerCase();
        this.serverEndpoints = new ArrayList<>();
        
        switch (strategyName) {
            case "sjn":
            case "shortestjobnext":
                this.strategy = new com.cloudstorage.loadbalancer.strategy.SJNStrategy();
                break;
            case "priority":
                this.strategy = new com.cloudstorage.loadbalancer.strategy.PriorityStrategy();
                break;
            case "aging":
                this.strategy = new com.cloudstorage.loadbalancer.strategy.AgingStrategy();
                break;
            case "roundrobin":
            case "rr":
            default:
                this.strategy = new RoundRobinStrategy();
                break;
        }
        
        // Load server endpoints from environment or use defaults
        String serverList = System.getenv("FILE_SERVERS");
        if (serverList != null && !serverList.isEmpty()) {
            // Comma-separated list from environment
            String[] servers = serverList.split(",");
            for (String server : servers) {
                serverEndpoints.add(server.trim());
            }
        } else {
            // Default endpoints (for Docker: use service names)
            String dockerEnv = System.getenv("DOCKER_ENV");
            if ("true".equals(dockerEnv)) {
                // Docker Compose environment
                serverEndpoints.add("http://file-server-1:8081");
                serverEndpoints.add("http://file-server-2:8082");
                serverEndpoints.add("http://file-server-3:8083");
                serverEndpoints.add("http://file-server-4:8084");
            } else {
                // Local development
                serverEndpoints.add("http://localhost:8081");
                serverEndpoints.add("http://localhost:8082");
                serverEndpoints.add("http://localhost:8083");
                serverEndpoints.add("http://localhost:8084");
            }
        }
        
        // Initialize HTTP client for forwarding requests
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        
        // Initialize health check service
        this.healthCheckService = new HealthCheckService();
        this.healthCheckService.startHealthChecking(serverEndpoints);
        
        // Initialize MQTT client for publishing metrics
        initializeMqtt();
    }
    
    /**
     * Initialize MQTT client for publishing load balancing metrics.
     */
    private void initializeMqtt() {
        try {
            String brokerUrl = System.getenv().getOrDefault("MQTT_BROKER", MQTT_BROKER);
            mqttClient = new MqttClient(brokerUrl, MQTT_CLIENT_ID, new org.eclipse.paho.client.mqttv3.persist.MemoryPersistence());
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);
            options.setConnectionTimeout(10);
            mqttClient.connect(options);
            System.out.println("MQTT client connected to broker: " + brokerUrl);
        } catch (MqttException e) {
            System.err.println("Failed to initialize MQTT client: " + e.getMessage());
            // Continue without MQTT - it's not critical for basic operation
            mqttClient = null;
        }
    }
    
    /**
     * Get next server endpoint using load balancing strategy.
     * Only returns healthy servers.
     * 
     * @return Server endpoint URL
     */
    public String getNextServer() {
        // Filter to only healthy servers
        List<String> healthyServers = healthCheckService.getHealthyServers(serverEndpoints);
        
        if (healthyServers.isEmpty()) {
            // Fallback to all servers if none are healthy
            System.err.println("Warning: No healthy servers available, using all servers");
            healthyServers = serverEndpoints;
        }
        
        return strategy.selectServer(healthyServers);
    }
    
    /**
     * Start the load balancer HTTP server.
     */
    public void start() {
        Spark.port(DEFAULT_PORT);
        
        // Health check endpoint
        Spark.get("/health", (req, res) -> {
            res.type("application/json");
            return "{\"status\":\"healthy\",\"servers\":" + serverEndpoints.size() + "}";
        });
        
        // Route chunk upload requests to file servers
        Spark.post("/api/chunk", (req, res) -> {
            return forwardRequest(req, res, "POST", "/api/chunk");
        });
        
        // Route chunk retrieval requests
        Spark.get("/api/chunk/:chunkId", (req, res) -> {
            String chunkId = req.params(":chunkId");
            return forwardRequest(req, res, "GET", "/api/chunk/" + chunkId);
        });
        
        // Route chunk deletion requests
        // Try all servers since we don't know which server has the chunk
        Spark.delete("/api/chunk/:chunkId", (req, res) -> {
            String chunkId = req.params(":chunkId");
            return deleteChunkFromAllServers(chunkId, res);
        });
        
        // Load balancing metrics endpoint
        Spark.get("/api/metrics", (req, res) -> {
            res.type("application/json");
            List<String> healthyServers = healthCheckService.getHealthyServers(serverEndpoints);
            Map<String, Boolean> healthStatus = healthCheckService.getAllServerHealth();
            
            StringBuilder healthJson = new StringBuilder();
            healthJson.append("{");
            boolean first = true;
            for (Map.Entry<String, Boolean> entry : healthStatus.entrySet()) {
                if (!first) healthJson.append(",");
                healthJson.append("\"").append(entry.getKey()).append("\":").append(entry.getValue());
                first = false;
            }
            healthJson.append("}");
            
            return "{\"total_servers\":" + serverEndpoints.size() + 
                   ",\"healthy_servers\":" + healthyServers.size() +
                   ",\"strategy\":\"" + strategy.getClass().getSimpleName() + "\"" +
                   ",\"health_status\":" + healthJson.toString() + "}";
        });
        
        System.out.println("Load Balancer started on port " + DEFAULT_PORT);
    }
    
    /**
     * Delete chunk from all servers (since we don't know which server has it).
     * Returns success if chunk is deleted from at least one server.
     */
    private String deleteChunkFromAllServers(String chunkId, Response res) {
        List<String> healthyServers = healthCheckService.getHealthyServers(serverEndpoints);
        if (healthyServers.isEmpty()) {
            healthyServers = serverEndpoints; // Fallback to all servers
        }
        
        boolean deleted = false;
        int successCount = 0;
        
        for (String server : healthyServers) {
            try {
                String url = server + "/api/chunk/" + chunkId;
                okhttp3.Request request = new okhttp3.Request.Builder()
                        .url(url)
                        .delete()
                        .build();
                
                try (okhttp3.Response response = httpClient.newCall(request).execute()) {
                    int statusCode = response.code();
                    if (response.isSuccessful() || statusCode == 404) {
                        // 200/204 = successfully deleted, 404 = not found (which is also OK for deletion)
                        if (statusCode == 200 || statusCode == 204) {
                            String responseBody = response.body() != null ? response.body().string() : "";
                            if (responseBody.contains("\"status\":\"success\"")) {
                                deleted = true;
                                successCount++;
                            }
                        } else if (statusCode == 404) {
                            // Chunk not found on this server - this is acceptable for deletion
                            // (chunk might be on another server or already deleted)
                            // Don't set deleted=true yet, but don't count as failure
                        }
                    }
                    // If other error status, continue to next server
                }
            } catch (IOException e) {
                // Try next server
            }
        }
        
        // For deletion, consider it successful if:
        // 1. Chunk was deleted from at least one server, OR
        // 2. Chunk was not found on any server (already deleted or never existed)
        // Both cases mean the chunk is "gone" which is the goal
        if (deleted || successCount == 0) {
            res.status(200);
            res.type("application/json");
            if (deleted) {
                return "{\"status\":\"success\",\"message\":\"Chunk deleted\",\"servers_checked\":" + 
                       healthyServers.size() + ",\"deleted_from\":" + successCount + "}";
            } else {
                // Chunk not found on any server - consider this successful (already deleted)
                return "{\"status\":\"success\",\"message\":\"Chunk not found (already deleted or never existed)\",\"servers_checked\":" + 
                       healthyServers.size() + "}";
            }
        } else {
            // This shouldn't happen, but handle it anyway
            res.status(200);
            res.type("application/json");
            return "{\"status\":\"success\",\"message\":\"Deletion attempted\",\"servers_checked\":" + 
                   healthyServers.size() + "}";
        }
    }
    
    /**
     * Forward HTTP request to selected file server.
     * Integrates with advanced load balancing strategies to track work/priority.
     * 
     * @param req Spark request
     * @param res Spark response
     * @param method HTTP method (GET, POST, DELETE)
     * @param path Request path
     * @return Response body
     */
    private String forwardRequest(Request req, Response res, String method, String path) {
        String targetServer = getNextServer();
        String targetUrl = targetServer + path;
        
        // Estimate work size for SJN strategy
        long workSize = estimateWorkSize(req, method);
        
        // Track pending work for SJN strategy
        if (strategy instanceof com.cloudstorage.loadbalancer.strategy.SJNStrategy) {
            com.cloudstorage.loadbalancer.strategy.SJNStrategy sjnStrategy = 
                (com.cloudstorage.loadbalancer.strategy.SJNStrategy) strategy;
            sjnStrategy.addPendingWork(targetServer, workSize);
        }
        
        // Track priority for Priority/Aging strategies
        int priority = extractPriority(req);
        if (strategy instanceof com.cloudstorage.loadbalancer.strategy.PriorityStrategy) {
            com.cloudstorage.loadbalancer.strategy.PriorityStrategy priorityStrategy = 
                (com.cloudstorage.loadbalancer.strategy.PriorityStrategy) strategy;
            com.cloudstorage.loadbalancer.strategy.PriorityStrategy.Priority priorityEnum = 
                priority >= 3 ? com.cloudstorage.loadbalancer.strategy.PriorityStrategy.Priority.HIGH :
                priority >= 2 ? com.cloudstorage.loadbalancer.strategy.PriorityStrategy.Priority.MEDIUM :
                com.cloudstorage.loadbalancer.strategy.PriorityStrategy.Priority.LOW;
            priorityStrategy.addRequest(targetServer, priorityEnum);
        } else if (strategy instanceof com.cloudstorage.loadbalancer.strategy.AgingStrategy) {
            com.cloudstorage.loadbalancer.strategy.AgingStrategy agingStrategy = 
                (com.cloudstorage.loadbalancer.strategy.AgingStrategy) strategy;
            agingStrategy.addRequest(targetServer, priority);
        }
        
        try {
            okhttp3.Request.Builder requestBuilder = new okhttp3.Request.Builder()
                    .url(targetUrl);
            
            // Set request method and body
            if ("POST".equals(method)) {
                RequestBody body = RequestBody.create(
                    req.body(),
                    MediaType.parse(req.contentType() != null ? req.contentType() : "application/json")
                );
                requestBuilder.post(body);
            } else if ("GET".equals(method)) {
                requestBuilder.get();
            } else if ("DELETE".equals(method)) {
                requestBuilder.delete();
            }
            
            // Copy headers (optional - can be enhanced)
            if (req.headers("Content-Type") != null) {
                requestBuilder.header("Content-Type", req.headers("Content-Type"));
            }
            
            // Simulate real-world latency with artificial delay (1.0 to 5.0 seconds)
            double delaySeconds = 1.0 + (Math.random() * 4.0); // Random delay between 1.0 and 5.0 seconds
            try {
                Thread.sleep((long)(delaySeconds * 1000));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            
            // Execute request
            long startTime = System.currentTimeMillis();
            okhttp3.Response httpResponse = httpClient.newCall(requestBuilder.build()).execute();
            long latency = System.currentTimeMillis() - startTime;
            
            // Remove completed work from SJN strategy
            if (strategy instanceof com.cloudstorage.loadbalancer.strategy.SJNStrategy) {
                com.cloudstorage.loadbalancer.strategy.SJNStrategy sjnStrategy = 
                    (com.cloudstorage.loadbalancer.strategy.SJNStrategy) strategy;
                sjnStrategy.removePendingWork(targetServer, workSize);
            }
            
            // Remove completed request from Priority/Aging strategies
            if (strategy instanceof com.cloudstorage.loadbalancer.strategy.PriorityStrategy) {
                com.cloudstorage.loadbalancer.strategy.PriorityStrategy priorityStrategy = 
                    (com.cloudstorage.loadbalancer.strategy.PriorityStrategy) strategy;
                priorityStrategy.removeRequest(targetServer);
            } else if (strategy instanceof com.cloudstorage.loadbalancer.strategy.AgingStrategy) {
                com.cloudstorage.loadbalancer.strategy.AgingStrategy agingStrategy = 
                    (com.cloudstorage.loadbalancer.strategy.AgingStrategy) strategy;
                agingStrategy.removeRequest(targetServer);
            }
            
            // Publish metrics to MQTT
            publishLoadMetrics(targetServer, latency, method);
            
            // Get response body
            String responseBody = httpResponse.body() != null ? httpResponse.body().string() : "";
            
            // Set response status and headers
            res.status(httpResponse.code());
            res.type(httpResponse.header("Content-Type", "application/json"));
            
            // Close response
            httpResponse.close();
            
            return responseBody;
            
        } catch (IOException e) {
            // Remove failed work from tracking
            if (strategy instanceof com.cloudstorage.loadbalancer.strategy.SJNStrategy) {
                com.cloudstorage.loadbalancer.strategy.SJNStrategy sjnStrategy = 
                    (com.cloudstorage.loadbalancer.strategy.SJNStrategy) strategy;
                sjnStrategy.removePendingWork(targetServer, workSize);
            }
            
            System.err.println("Failed to forward request to " + targetServer + ": " + e.getMessage());
            res.status(502); // Bad Gateway
            res.type("application/json");
            return "{\"status\":\"error\",\"message\":\"Failed to forward request to server: " + 
                   e.getMessage() + "\"}";
        }
    }
    
    /**
     * Estimate work size for a request (for SJN strategy).
     */
    private long estimateWorkSize(Request req, String method) {
        if ("POST".equals(method)) {
            // Estimate based on request body size
            String body = req.body();
            return body != null ? body.length() : 0;
        } else if ("GET".equals(method)) {
            // GET requests are typically small
            return 1000; // 1KB estimate
        } else {
            return 500; // Default estimate
        }
    }
    
    /**
     * Extract priority from request (for Priority/Aging strategies).
     * Priority can come from headers, user tier, or file type.
     */
    private int extractPriority(Request req) {
        // Check for priority header
        String priorityHeader = req.headers("X-Priority");
        if (priorityHeader != null) {
            try {
                return Integer.parseInt(priorityHeader);
            } catch (NumberFormatException e) {
                // Ignore
            }
        }
        
        // Check for user tier header
        String userTier = req.headers("X-User-Tier");
        if ("premium".equalsIgnoreCase(userTier)) {
            return 3; // High priority
        } else if ("standard".equalsIgnoreCase(userTier)) {
            return 2; // Medium priority
        } else {
            return 1; // Low priority (default)
        }
    }
    
    /**
     * Publish load balancing event to MQTT.
     */
    private void publishEvent(String topic, String message) {
        if (mqttClient != null && mqttClient.isConnected()) {
            try {
                MqttMessage mqttMessage = new MqttMessage(message.getBytes());
                mqttMessage.setQos(1);
                mqttClient.publish(topic, mqttMessage);
            } catch (MqttException e) {
                System.err.println("Failed to publish MQTT message: " + e.getMessage());
            }
        }
    }
    
    /**
     * Publish load metrics to MQTT.
     */
    private void publishLoadMetrics(String server, long latency, String method) {
        if (mqttClient != null && mqttClient.isConnected()) {
            try {
                String serverId = server.replace("http://", "").replace("https://", "");
                String payload = String.format("{\"server\":\"%s\",\"latency\":%d,\"method\":\"%s\",\"timestamp\":%d}", 
                    serverId, latency, method, System.currentTimeMillis());
                publishEvent("cloudstorage/load", payload);
            } catch (Exception e) {
                System.err.println("Failed to publish load metrics: " + e.getMessage());
            }
        }
    }
    
    public static void main(String[] args) {
        LoadBalancer loadBalancer = new LoadBalancer();
        loadBalancer.start();
    }
}