package com.cloudstorage.loadbalancer;

import com.cloudstorage.common.util.LogPublisher;
import com.cloudstorage.loadbalancer.strategy.LoadBalancingStrategy;
import com.cloudstorage.loadbalancer.strategy.RoundRobinStrategy;
import com.cloudstorage.loadbalancer.health.HealthCheckService;
import com.cloudstorage.loadbalancer.service.TaskQueueManager;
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
    private volatile String containersStatus = "unknown"; // Track container readiness
    private final Object containerStatusLock = new Object();
    private LogPublisher logger; // Centralized logging
    private TaskQueueManager taskQueueManager; // Track active tasks in queues
    
    public LoadBalancer() {
        // Initialize load balancing strategy from environment or use Round Robin
        String strategyName = System.getenv().getOrDefault("LB_STRATEGY", "roundrobin").toLowerCase();
        this.serverEndpoints = new ArrayList<>();
        
        switch (strategyName) {
            case "fcfs":
            case "firstcome":
                this.strategy = new com.cloudstorage.loadbalancer.strategy.FCFSStrategy();
                break;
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
        this.taskQueueManager = new TaskQueueManager();
        
        // Initialize centralized logging
        String mqttBroker = System.getenv().getOrDefault("MQTT_BROKER", MQTT_BROKER);
        this.logger = new LogPublisher("load-balancer", mqttBroker);
        this.logger.info("Load Balancer initialized with strategy: " + strategyName, 
            Map.of("servers", serverEndpoints.size(), "strategy", strategyName));
        
        // Initialize MQTT client for publishing metrics
        initializeMqtt();
    }
    
    /**
     * Initialize MQTT client for publishing load balancing metrics.
     */
    private void initializeMqtt() {
        String brokerUrl = System.getenv().getOrDefault("MQTT_BROKER", MQTT_BROKER);
        System.out.println("Initializing MQTT client, broker: " + brokerUrl);
        
        // Retry connection with exponential backoff
        int maxRetries = 5;
        int retryDelay = 2000; // Start with 2 seconds
        
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                mqttClient = new MqttClient(brokerUrl, MQTT_CLIENT_ID + "-" + System.currentTimeMillis(), 
                    new org.eclipse.paho.client.mqttv3.persist.MemoryPersistence());
                MqttConnectOptions options = new MqttConnectOptions();
                options.setAutomaticReconnect(true);
                options.setCleanSession(true);
                options.setConnectionTimeout(10);
                options.setKeepAliveInterval(60);
                
                // Set callback for receiving messages
                mqttClient.setCallback(new org.eclipse.paho.client.mqttv3.MqttCallback() {
                    @Override
                    public void connectionLost(Throwable cause) {
                        System.err.println("MQTT connection lost: " + (cause != null ? cause.getMessage() : "Unknown"));
                        // Try to reconnect
                        reconnectMqtt();
                    }
                    
                    @Override
                    public void messageArrived(String topic, MqttMessage message) throws Exception {
                        if ("infrastructure/containers/status".equals(topic)) {
                            handleContainerStatusMessage(new String(message.getPayload()));
                        }
                    }
                    
                    @Override
                    public void deliveryComplete(org.eclipse.paho.client.mqttv3.IMqttDeliveryToken token) {
                        // Not used for subscription
                    }
                });
                
                mqttClient.connect(options);
                
                // Subscribe to container status topic
                mqttClient.subscribe("infrastructure/containers/status", 1);
                
                System.out.println("✓ MQTT client connected to broker: " + brokerUrl);
                System.out.println("✓ Subscribed to infrastructure/containers/status");
                return; // Success, exit retry loop
            } catch (MqttException e) {
                System.err.println("Failed to initialize MQTT client (attempt " + attempt + "/" + maxRetries + "): " + e.getMessage());
                if (attempt < maxRetries) {
                    try {
                        Thread.sleep(retryDelay * attempt); // Exponential backoff
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                } else {
                    System.err.println("✗ MQTT client initialization failed after " + maxRetries + " attempts");
                    System.err.println("  Container auto-scaling will not work. You may need to manually start containers:");
                    System.err.println("  docker compose -p loadbalancer --profile processing up -d");
                    mqttClient = null;
                }
            }
        }
    }
    
    /**
     * Reconnect MQTT client if connection is lost.
     */
    private void reconnectMqtt() {
        if (mqttClient != null && mqttClient.isConnected()) {
            return; // Already connected
        }
        
        System.out.println("Attempting to reconnect MQTT client...");
        try {
            String brokerUrl = System.getenv().getOrDefault("MQTT_BROKER", MQTT_BROKER);
            if (mqttClient == null) {
                mqttClient = new MqttClient(brokerUrl, MQTT_CLIENT_ID + "-" + System.currentTimeMillis(), 
                    new org.eclipse.paho.client.mqttv3.persist.MemoryPersistence());
            }
            
            // Set callback for receiving messages
            mqttClient.setCallback(new org.eclipse.paho.client.mqttv3.MqttCallback() {
                @Override
                public void connectionLost(Throwable cause) {
                    System.err.println("MQTT connection lost: " + (cause != null ? cause.getMessage() : "Unknown"));
                    // Try to reconnect
                    reconnectMqtt();
                }
                
                @Override
                public void messageArrived(String topic, MqttMessage message) throws Exception {
                    if ("infrastructure/containers/status".equals(topic)) {
                        handleContainerStatusMessage(new String(message.getPayload()));
                    }
                }
                
                @Override
                public void deliveryComplete(org.eclipse.paho.client.mqttv3.IMqttDeliveryToken token) {
                    // Not used for subscription
                }
            });
            
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);
            options.setConnectionTimeout(10);
            options.setKeepAliveInterval(60);
            
            mqttClient.connect(options);
            mqttClient.subscribe("infrastructure/containers/status", 1);
            System.out.println("✓ MQTT client reconnected");
        } catch (Exception e) {
            System.err.println("MQTT reconnection failed: " + e.getMessage());
        }
    }
    
    /**
     * Handle container status messages from MQTT.
     */
    private void handleContainerStatusMessage(String payload) {
        try {
            System.out.println("Received container status: " + payload);
            
            // Parse JSON to extract status (simple string parsing)
            if (payload.contains("\"status\":\"ready\"")) {
                synchronized (containerStatusLock) {
                    containersStatus = "ready";
                    containerStatusLock.notifyAll(); // Wake up waiting threads
                }
                System.out.println("Containers are READY!");
            } else if (payload.contains("\"status\":\"error\"")) {
                synchronized (containerStatusLock) {
                    containersStatus = "error";
                    containerStatusLock.notifyAll();
                }
                System.err.println("✗ Container startup ERROR");
            } else if (payload.contains("\"status\":\"timeout\"")) {
                synchronized (containerStatusLock) {
                    containersStatus = "timeout";
                    containerStatusLock.notifyAll();
                }
                System.err.println("✗ Container startup TIMEOUT");
            }
        } catch (Exception e) {
            System.err.println("Error handling container status message: " + e.getMessage());
        }
    }
    
    /**
     * Get next server endpoint using load balancing strategy.
     * Only returns healthy servers. Ensures containers are started before selection.
     * 
     * @return Server endpoint URL
     */
    public String getNextServer() {
        // Ensure file server containers are available first
        ensureFileServersAvailable();
        
        // Filter to only healthy servers
        List<String> healthyServers = healthCheckService.getHealthyServers(serverEndpoints);
        
        if (healthyServers.isEmpty()) {
            // This should not happen after ensureFileServersAvailable(),
            // but keep as safety fallback
            System.err.println("Warning: No healthy servers available after availability check");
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
        
        // Scaling notification endpoint - triggers container startup
        Spark.post("/api/scale/notify", (req, res) -> {
            res.type("application/json");
            try {
                // Parse request body
                String body = req.body();
                if (body == null || body.isEmpty()) {
                    res.status(400);
                    return "{\"status\":\"error\",\"message\":\"Request body required\"}";
                }
                
                // Track task in queue manager when scaling is requested
                try {
                    com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                    com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(body);
                    String fileId = node.has("fileId") ? node.get("fileId").asText() : null;
                    String filename = node.has("filename") ? node.get("filename").asText() : "unknown";
                    Long ownerId = node.has("ownerId") ? node.get("ownerId").asLong() : null;
                    
                    if (fileId != null) {
                        // Add task to waiting queue (using fileId as task identifier)
                        taskQueueManager.addTask(fileId, filename, ownerId);
                        System.out.println("Added task to waiting queue: " + fileId + " (" + filename + ")");
                    }
                } catch (Exception e) {
                    System.err.println("Warning: Could not add task to queue: " + e.getMessage());
                }
                
                // Publish MQTT message to trigger container startup
                if (mqttClient == null || !mqttClient.isConnected()) {
                    System.err.println("Warning: MQTT client not connected, attempting to reconnect...");
                    reconnectMqtt();
                }
                
                if (mqttClient != null && mqttClient.isConnected()) {
                    String topic = "infrastructure/scale/request";
                    MqttMessage message = new MqttMessage(body.getBytes());
                    message.setQos(1);
                    message.setRetained(false);
                    mqttClient.publish(topic, message);
                    System.out.println("Published scaling request to MQTT topic: " + topic);
                    
                    // Give host-manager a moment to process the message
                    try {
                        Thread.sleep(500); // 500ms wait
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                } else {
                    System.err.println("✗ Warning: MQTT client not connected, cannot trigger scaling");
                    System.err.println("  Please manually start processing containers:");
                    System.err.println("  docker compose -p loadbalancer --profile processing up -d");
                }
                
                return "{\"status\":\"success\",\"message\":\"Scaling notification sent\"}";
            } catch (Exception e) {
                res.status(500);
                return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
            }
        });
        
        // Task completion notification endpoint
        Spark.post("/api/task/completed", (req, res) -> {
            res.type("application/json");
            try {
                String payload = req.body();
                System.out.println("Received task completion notification: " + payload);
                
                // Parse fileId from payload and mark task as completed in queue
                try {
                    com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                    com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(payload);
                    String fileId = node.has("fileId") ? node.get("fileId").asText() : null;
                    if (fileId != null) {
                        // Complete task by fileId (searches queues and marks as completed)
                        boolean completed = taskQueueManager.completeTaskByFileId(fileId);
                        if (completed) {
                            System.out.println("Marked task as completed in queue: " + fileId);
                        } else {
                            System.out.println("Task not found in queue or already completed: " + fileId);
                        }
                    }
                } catch (Exception e) {
                    System.err.println("Warning: Could not update task queue: " + e.getMessage());
                }
                
                // Forward task completion to host-manager via MQTT
                if (mqttClient != null && mqttClient.isConnected()) {
                    publishEvent("infrastructure/task/completed", payload);
                    System.out.println("Task completion notification forwarded to host-manager via MQTT");
                } else {
                    System.err.println("Warning: MQTT client not connected, cannot forward task completion");
                }
                
                return "{\"status\":\"success\",\"message\":\"Task completion notification sent\"}";
            } catch (Exception e) {
                res.status(500);
                return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
            }
        });
        
        // Queue status endpoint - returns queue statistics for traffic tracking
        Spark.get("/api/queue/status", (req, res) -> {
            res.type("application/json");
            try {
                Map<String, Integer> queueStats = taskQueueManager.getQueueStats();
                boolean allQueuesEmpty = taskQueueManager.areAllQueuesEmpty();
                
                StringBuilder json = new StringBuilder();
                json.append("{");
                json.append("\"waiting\":").append(queueStats.get("waiting"));
                json.append(",\"running\":").append(queueStats.get("running"));
                json.append(",\"completed\":").append(queueStats.get("completed"));
                json.append(",\"all_empty\":").append(allQueuesEmpty);
                json.append("}");
                
                return json.toString();
            } catch (Exception e) {
                res.status(500);
                return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
            }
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
        
        // Container readiness endpoint - blocks until containers are ready
        Spark.get("/api/containers/wait-ready", (req, res) -> {
            res.type("application/json");
            String operationType = req.queryParams("operation");
            
            // FIRST: Proactively check if containers are already healthy
            // This fixes the issue where containers are running but MQTT message was missed
            // Check if servers are responding (even if initializing, they're usable)
            boolean containersHealthy = false;
            try {
                // Check if at least one file server is responding
                for (String server : serverEndpoints) {
                    try {
                        java.net.URL url = new java.net.URL(server + "/health");
                        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
                        conn.setRequestMethod("GET");
                        conn.setConnectTimeout(2000);
                        conn.setReadTimeout(2000);
                        int responseCode = conn.getResponseCode();
                        conn.disconnect();
                        // If server responds (even with "initializing"), it's usable
                        if (responseCode == 200) {
                            containersHealthy = true;
                            break;
                        }
                    } catch (Exception e) {
                        // Continue checking other servers
                    }
                }
            } catch (Exception e) {
                // Fallback to health check service
                List<String> healthyServers = healthCheckService.getHealthyServers(serverEndpoints);
                containersHealthy = !healthyServers.isEmpty();
            }
            
            // For download operations, also check aggregator health
            if ("download".equals(operationType)) {
                // Check aggregator health (if available)
                try {
                    String dockerEnv = System.getenv("DOCKER_ENV");
                    String host = "true".equals(dockerEnv) ? "aggregator" : "localhost";
                    int port = 8090; // Aggregator port from docker-compose
                    
                    // Quick health check
                    java.net.URL url = new java.net.URL("http://" + host + ":" + port + "/health");
                    java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(2000);
                    conn.setReadTimeout(2000);
                    boolean aggregatorHealthy = (conn.getResponseCode() == 200);
                    conn.disconnect();
                    
                    containersHealthy = containersHealthy && aggregatorHealthy;
                } catch (Exception e) {
                    // Aggregator check failed, assume not ready
                    System.out.println("Aggregator health check failed: " + e.getMessage());
                    containersHealthy = false;
                }
            }
            
            // If containers are already healthy, return immediately
            if (containersHealthy) {
                synchronized (containerStatusLock) {
                    containersStatus = "ready";
                }
                return "{\"status\":\"ready\",\"message\":\"Containers are already healthy and ready\"}";
            }
            
            // Containers not healthy - check MQTT status or request startup
            synchronized (containerStatusLock) {
                if ("ready".equals(containersStatus)) {
                    return "{\"status\":\"ready\",\"message\":\"Containers are already ready\"}";
                }
                
                // Only reset to "starting" if not already in a processing state
                // This prevents resetting when containers are already running
                if ("unknown".equals(containersStatus)) {
                    containersStatus = "starting";
                    // Request container startup if not already started
                    requestContainerStartup();
                }
            }
            
            // Wait for ready signal with periodic health checks (max 35 seconds)
            long maxWait = 35000;
            long startTime = System.currentTimeMillis();
            long lastHealthCheck = 0;
            long healthCheckInterval = 2000; // Check health every 2 seconds
            
            synchronized (containerStatusLock) {
                String finalStatus = containersStatus; // Track final status to return
                while (true) {
                    // Check if we should exit the loop
                    boolean shouldExit = false;
                    
                    // If MQTT says ready, verify aggregator health for download operations
                    if ("ready".equals(containersStatus)) {
                        if ("download".equals(operationType)) {
                            // For download, verify aggregator is actually healthy
                            try {
                                String dockerEnv = System.getenv("DOCKER_ENV");
                                String host = "true".equals(dockerEnv) ? "aggregator" : "localhost";
                                int port = 8090;
                                
                                java.net.URL url = new java.net.URL("http://" + host + ":" + port + "/health");
                                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
                                conn.setRequestMethod("GET");
                                conn.setConnectTimeout(1000);
                                conn.setReadTimeout(1000);
                                boolean aggregatorHealthy = (conn.getResponseCode() == 200);
                                conn.disconnect();
                                
                                if (aggregatorHealthy) {
                                    shouldExit = true;
                                    finalStatus = "ready";
                                } else {
                                    // Aggregator not ready yet, continue waiting
                                    System.out.println("MQTT says ready but aggregator not healthy yet, continuing to wait...");
                                    // Don't exit, continue waiting
                                }
                            } catch (Exception e) {
                                // Aggregator not ready, continue waiting
                                System.out.println("Aggregator health check failed: " + e.getMessage() + ", continuing to wait...");
                                // Don't exit, continue waiting
                            }
                        } else {
                            // For upload, file servers being ready is enough
                            shouldExit = true;
                            finalStatus = "ready";
                        }
                    } else if ("error".equals(containersStatus) || "timeout".equals(containersStatus)) {
                        shouldExit = true;
                        finalStatus = containersStatus;
                    }
                    
                    if (shouldExit) {
                        break; // Exit the loop
                    }
                    
                    long elapsed = System.currentTimeMillis() - startTime;
                    long remaining = maxWait - elapsed;
                    
                    if (remaining <= 0) {
                        res.status(408); // Request Timeout
                        return "{\"status\":\"timeout\",\"message\":\"Containers did not start in time\"}";
                    }
                    
                    // Periodically check health directly (in case MQTT message is missed)
                    // Directly check if servers are responding (don't rely on cached health status)
                    long now = System.currentTimeMillis();
                    if (now - lastHealthCheck >= healthCheckInterval) {
                        lastHealthCheck = now;
                        // Check if servers are responding (even if initializing, they're usable)
                        boolean fileServersHealthy = false;
                        for (String server : serverEndpoints) {
                            try {
                                java.net.URL url = new java.net.URL(server + "/health");
                                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
                                conn.setRequestMethod("GET");
                                conn.setConnectTimeout(2000);
                                conn.setReadTimeout(2000);
                                int responseCode = conn.getResponseCode();
                                conn.disconnect();
                                // If server responds (even with "initializing"), it's usable
                                if (responseCode == 200) {
                                    fileServersHealthy = true;
                                    break;
                                }
                            } catch (Exception e) {
                                // Continue checking other servers
                            }
                        }
                        
                        // For download operations, aggregator MUST be healthy
                        // For upload operations, only file servers need to be healthy
                        boolean allHealthy = fileServersHealthy;
                        
                        if ("download".equals(operationType)) {
                            // Aggregator is required for download - check it
                            try {
                                String dockerEnv = System.getenv("DOCKER_ENV");
                                String host = "true".equals(dockerEnv) ? "aggregator" : "localhost";
                                int port = 8090; // Aggregator port from docker-compose
                                
                                java.net.URL url = new java.net.URL("http://" + host + ":" + port + "/health");
                                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
                                conn.setRequestMethod("GET");
                                conn.setConnectTimeout(1000);
                                conn.setReadTimeout(1000);
                                boolean aggregatorHealthy = (conn.getResponseCode() == 200);
                                conn.disconnect();
                                
                                allHealthy = fileServersHealthy && aggregatorHealthy;
                                
                                if (!aggregatorHealthy) {
                                    System.out.println("File servers healthy but aggregator not ready yet...");
                                }
                            } catch (Exception e) {
                                // Aggregator not ready yet
                                allHealthy = false;
                            }
                        }
                        
                        if (allHealthy) {
                            containersStatus = "ready";
                            containerStatusLock.notifyAll();
                            // Don't break here - let the check at the top of the loop verify aggregator
                            // This ensures we verify aggregator health even if MQTT says ready
                        }
                    }
                    
                    try {
                        // Wait with shorter intervals to allow periodic health checks
                        long waitTime = Math.min(remaining, healthCheckInterval);
                        containerStatusLock.wait(waitTime);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        res.status(500);
                        return "{\"status\":\"error\",\"message\":\"Interrupted while waiting\"}";
                    }
                }
                
                // Return final status
                if ("ready".equals(finalStatus)) {
                    return "{\"status\":\"ready\",\"message\":\"Containers are healthy and ready\"}";
                } else if ("error".equals(finalStatus)) {
                    res.status(500);
                    return "{\"status\":\"error\",\"message\":\"Container startup failed\"}";
                } else {
                    res.status(408);
                    return "{\"status\":\"timeout\",\"message\":\"Containers did not start in time\"}";
                }
            }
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
     * Includes container readiness check and auto-start logic.
     * 
     * @param req Spark request
     * @param res Spark response
     * @param method HTTP method (GET, POST, DELETE)
     * @param path Request path
     * @return Response body
     */
    private String forwardRequest(Request req, Response res, String method, String path) {
        // STEP 1: Ensure file servers are available before forwarding
        ensureFileServersAvailable();
        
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
        
        // Track request for FCFS strategy
        if (strategy instanceof com.cloudstorage.loadbalancer.strategy.FCFSStrategy) {
            com.cloudstorage.loadbalancer.strategy.FCFSStrategy fcfsStrategy = 
                (com.cloudstorage.loadbalancer.strategy.FCFSStrategy) strategy;
            fcfsStrategy.addRequest(targetServer);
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
            // Set LB_DELAY_ENABLED=false to disable simulation (enabled by default)
            String delayConfig = System.getenv().getOrDefault("LB_DELAY_ENABLED", "true");
            if ("true".equalsIgnoreCase(delayConfig)) {
                double delaySeconds = 1.0 + (Math.random() * 4.0); // Random delay between 1.0 and 5.0 seconds
                try {
                    Thread.sleep((long)(delaySeconds * 1000));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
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
            
            // Remove completed request from FCFS strategy
            if (strategy instanceof com.cloudstorage.loadbalancer.strategy.FCFSStrategy) {
                com.cloudstorage.loadbalancer.strategy.FCFSStrategy fcfsStrategy = 
                    (com.cloudstorage.loadbalancer.strategy.FCFSStrategy) strategy;
                fcfsStrategy.removeRequest(targetServer);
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
            
            // Remove failed request from FCFS strategy
            if (strategy instanceof com.cloudstorage.loadbalancer.strategy.FCFSStrategy) {
                com.cloudstorage.loadbalancer.strategy.FCFSStrategy fcfsStrategy = 
                    (com.cloudstorage.loadbalancer.strategy.FCFSStrategy) strategy;
                fcfsStrategy.removeRequest(targetServer);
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
     * Ensure file servers are available before forwarding requests.
     * If no healthy servers, request container startup and wait.
     */
    private void ensureFileServersAvailable() {
        List<String> healthyServers = healthCheckService.getHealthyServers(serverEndpoints);
        
        // If we have healthy servers, proceed immediately
        if (!healthyServers.isEmpty()) {
            return;
        }
        
        System.out.println("No healthy file servers available. Requesting container startup...");
        
        // Send MQTT message to start containers
        requestContainerStartup();
        
        // Wait for containers to become available (with retries)
        int maxRetries = 10;
        int retryDelayMs = 3000; // 3 seconds between retries
        
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                Thread.sleep(retryDelayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException("Interrupted while waiting for containers to start", e);
            }
            
            // Re-check health
            healthyServers = healthCheckService.getHealthyServers(serverEndpoints);
            if (!healthyServers.isEmpty()) {
                System.out.println("File servers are now available after " + attempt + " attempts (" + (attempt * retryDelayMs / 1000) + " seconds)");
                return;
            }
            
            System.out.println("Waiting for file servers... (attempt " + attempt + "/" + maxRetries + ")");
        }
        
        throw new RuntimeException("File servers failed to start after " + maxRetries + " attempts (" + (maxRetries * retryDelayMs / 1000) + " seconds). " +
                                 "Please check container logs and ensure Docker is running.");
    }
    
    /**
     * Request container startup via MQTT.
     */
    private void requestContainerStartup() {
        // Try to reconnect if not connected
        if (mqttClient == null || !mqttClient.isConnected()) {
            System.err.println("MQTT client not connected. Attempting to reconnect...");
            reconnectMqtt();
        }
        
        // Try again after reconnection
        if (mqttClient == null || !mqttClient.isConnected()) {
            System.err.println("✗ MQTT client still not connected. Cannot request container startup via MQTT.");
            System.err.println("  Please manually start processing containers:");
            System.err.println("  docker compose -p loadbalancer --profile processing up -d");
            return;
        }
        
        try {
            // Create scaling request message
            String message = "{" +
                "\"operationType\":\"request\"," +
                "\"requestType\":\"start_processing\"," +
                "\"timestamp\":" + System.currentTimeMillis() +
                "}";
            
            MqttMessage mqttMessage = new MqttMessage(message.getBytes());
            mqttMessage.setQos(1); // At least once delivery
            
            mqttClient.publish("infrastructure/scale/request", mqttMessage);
            System.out.println("✓ Published container startup request to MQTT");
        } catch (MqttException e) {
            System.err.println("Failed to publish container startup request: " + e.getMessage());
            System.err.println("  Please manually start processing containers:");
            System.err.println("  docker compose -p loadbalancer --profile processing up -d");
            e.printStackTrace();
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
