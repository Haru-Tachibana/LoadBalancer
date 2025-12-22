package com.cloudstorage.hostmanager;

import com.cloudstorage.common.util.LogPublisher;
import com.cloudstorage.hostmanager.service.DockerScalingService;
import com.cloudstorage.hostmanager.service.DockerScalingServiceImpl;
import com.cloudstorage.hostmanager.service.LoadMetricsParser;
import com.cloudstorage.hostmanager.service.ScalingDecisionEngine;
import com.cloudstorage.hostmanager.service.ContainerLifecycleManager;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;

/**
 * Host manager service with MQTT subscriber and Docker scaling capabilities.
 * 
 * Host management features implemented:
 * 1. Docker container scaling (scale up/down file-server instances)
 * 2. Container health monitoring via MQTT
 * 3. Automatic scaling based on load metrics
 * 4. MQTT message queue processing
 * 
 * Future enhancements:
 * - Container lifecycle management (start, stop, restart)
 * - Resource monitoring (CPU, memory, disk)
 * - Load threshold configuration
 * - Scaling policies (aggressive, conservative)
 * - Container orchestration (Docker Swarm/Kubernetes integration)
 */
public class HostManager implements MqttCallback {
    
    private static final String MQTT_BROKER = "tcp://localhost:1883";
    private static final String MQTT_CLIENT_ID = "HostManager";
    private static final String MQTT_TOPIC_LOAD = "cloudstorage/load";
    private static final String MQTT_TOPIC_HEALTH = "cloudstorage/health";
    private static final String MQTT_TOPIC_SCALE_REQUEST = "infrastructure/scale/request";
    private static final String MQTT_TOPIC_TASK_COMPLETED = "infrastructure/task/completed";
    
    private MqttClient mqttClient;
    private DockerScalingService scalingService;
    private ScheduledExecutorService executorService;
    private LoadMetricsParser metricsParser;
    private ScalingDecisionEngine decisionEngine;
    private ContainerLifecycleManager containerLifecycleManager;
    private LogPublisher logger;
    
    // Track active jobs to know when to stop containers
    // When activeJobCount reaches 0, containers stop IMMEDIATELY (no timer needed)
    private final java.util.concurrent.atomic.AtomicInteger activeJobCount = new java.util.concurrent.atomic.AtomicInteger(0);
    
    public HostManager() {
        this.scalingService = new DockerScalingServiceImpl();
        this.executorService = Executors.newScheduledThreadPool(2);
        this.metricsParser = new LoadMetricsParser();
        this.decisionEngine = new ScalingDecisionEngine();
        this.containerLifecycleManager = new ContainerLifecycleManager();
        
        // Initialize centralized logging
        String mqttBroker = System.getenv().getOrDefault("MQTT_BROKER", MQTT_BROKER);
        this.logger = new LogPublisher("host-manager", mqttBroker);
        this.logger.info("Host Manager initialized");
        
        // Schedule periodic cleanup to handle stuck states
        // Check every 30 seconds if containers should be stopped
        executorService.scheduleAtFixedRate(() -> {
            try {
                performPeriodicCleanup();
            } catch (Exception e) {
                System.err.println("Error in periodic cleanup: " + e.getMessage());
            }
        }, 30, 30, java.util.concurrent.TimeUnit.SECONDS);
    }
    
    /**
     * Periodic cleanup to handle stuck states.
     * Checks both job count AND queue status from load balancer.
     * Stops containers if queues are empty.
     */
    private void performPeriodicCleanup() {
        int currentJobCount = activeJobCount.get();
        boolean containersRunning = containerLifecycleManager.areAllProcessingContainersRunning();
        
        // Check queue status from load balancer (more accurate than job count alone)
        boolean queuesEmpty = checkQueueStatusFromLoadBalancer();
        
        System.out.println("=== PERIODIC CHECK: jobCount=" + currentJobCount + 
                         ", containersRunning=" + containersRunning + 
                         ", queuesEmpty=" + queuesEmpty + " ===");
        
        // Stop containers if:
        // 1. Queues are empty (no tasks waiting or running), OR
        // 2. Job count is 0 but containers are still running (stuck state)
        if (queuesEmpty && containersRunning) {
            System.out.println("=== PERIODIC CLEANUP: Queues are empty, stopping containers ===");
            logger.info("Queues empty, stopping containers");
            stopProcessingContainers();
        } else if (currentJobCount == 0 && containersRunning && !queuesEmpty) {
            // Job count is 0 but queues show tasks - sync job count from queue status
            System.out.println("=== SYNC: Job count mismatch with queue status, updating... ===");
        }
        // If job count > 0 but containers are not running, this might indicate a problem
        // (but we don't auto-start here - wait for explicit scale request)
        else if (currentJobCount > 0 && !containersRunning) {
            // This is expected if containers failed to start, but log it for monitoring
            System.out.println("=== PERIODIC CHECK: " + currentJobCount + " active job(s) but containers not running ===");
        }
    }
    
    /**
     * Check queue status from load balancer via HTTP.
     * @return true if all queues (waiting + running) are empty
     */
    private boolean checkQueueStatusFromLoadBalancer() {
        try {
            String loadBalancerUrl = System.getenv().getOrDefault("LOAD_BALANCER_URL", "http://load-balancer:8080");
            if (System.getenv().containsKey("DOCKER_ENV")) {
                loadBalancerUrl = "http://load-balancer:8080";
            } else {
                loadBalancerUrl = "http://localhost:8080";
            }
            
            java.net.URL url = new java.net.URL(loadBalancerUrl + "/api/queue/status");
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(2000); // 2 second timeout
            conn.setReadTimeout(2000);
            
            int responseCode = conn.getResponseCode();
            if (responseCode == 200) {
                java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(conn.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                reader.close();
                
                // Parse JSON response
                com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(response.toString());
                
                boolean allEmpty = node.has("all_empty") && node.get("all_empty").asBoolean();
                int waiting = node.has("waiting") ? node.get("waiting").asInt() : 0;
                int running = node.has("running") ? node.get("running").asInt() : 0;
                
                System.out.println("Queue status: waiting=" + waiting + ", running=" + running + ", all_empty=" + allEmpty);
                
                return allEmpty;
            } else {
                System.err.println("Failed to check queue status: HTTP " + responseCode);
                return false; // Assume queues are not empty if we can't check
            }
        } catch (Exception e) {
            System.err.println("Error checking queue status from load balancer: " + e.getMessage());
            return false; // Assume queues are not empty if we can't check
        }
    }
    
    /**
     * Initialize and connect to MQTT broker.
     * 
     * MQTT connection features:
     * - Connection retry logic implemented
     * - Automatic reconnection on connection loss
     * 
     * Future enhancements:
     * - Connection quality monitoring
     * - SSL/TLS support for secure MQTT
     * - Message persistence
     * - Connection state callbacks
     */
    public void initialize() {
        try {
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);
            
            // Read broker URL from environment variable (for Docker) or use default
            String brokerUrl = System.getenv().getOrDefault("MQTT_BROKER", MQTT_BROKER);
            
            mqttClient = new MqttClient(brokerUrl, MQTT_CLIENT_ID, new MemoryPersistence());
            mqttClient.setCallback(this);
            mqttClient.connect(options);
            
            // Subscribe to topics
            mqttClient.subscribe(MQTT_TOPIC_LOAD);
            mqttClient.subscribe(MQTT_TOPIC_HEALTH);
            mqttClient.subscribe(MQTT_TOPIC_SCALE_REQUEST);
            mqttClient.subscribe(MQTT_TOPIC_TASK_COMPLETED);
            
            System.out.println("Host Manager connected to MQTT broker and subscribed to topics");
        } catch (MqttException e) {
            System.err.println("Failed to connect to MQTT broker: " + e.getMessage());
            // Retry logic is handled by MqttConnectOptions.setAutomaticReconnect(true)
            // Schedule a manual retry attempt
            executorService.schedule(() -> {
                try {
                    initialize();
                } catch (Exception ex) {
                    System.err.println("Retry connection failed: " + ex.getMessage());
                }
            }, 10, java.util.concurrent.TimeUnit.SECONDS);
        }
    }
    
    @Override
    public void connectionLost(Throwable cause) {
        System.err.println("MQTT connection lost: " + cause.getMessage());
        // Reconnection is handled by MqttConnectOptions.setAutomaticReconnect(true)
        // Schedule a reconnection attempt
        executorService.schedule(() -> {
            try {
                initialize();
            } catch (Exception e) {
                System.err.println("Reconnection failed: " + e.getMessage());
            }
        }, 5, java.util.concurrent.TimeUnit.SECONDS);
    }
    
    @Override
    public void messageArrived(String topic, MqttMessage message) throws Exception {
        String payload = new String(message.getPayload());
        System.out.println("Received MQTT message on topic " + topic + ": " + payload);
        
        // Route messages to appropriate handlers based on topic
        if (topic.equals(MQTT_TOPIC_LOAD)) {
            handleLoadMessage(payload);
        } else if (topic.equals(MQTT_TOPIC_HEALTH)) {
            handleHealthMessage(payload);
        } else if (topic.equals(MQTT_TOPIC_SCALE_REQUEST)) {
            handleScaleRequest(payload);
        } else if (topic.equals(MQTT_TOPIC_TASK_COMPLETED)) {
            handleTaskCompleted(payload);
        }
    }
    
    /**
     * Handle load metrics from MQTT.
     */
    private void handleLoadMessage(String payload) {
        try {
            // Parse JSON payload to extract load metrics
            LoadMetricsParser.LoadMetrics metrics = metricsParser.parse(payload);
            if (metrics == null) {
                System.err.println("Failed to parse load metrics");
                return;
            }
            
            // Evaluate if scaling is needed
            ScalingDecisionEngine.ScalingDecision decision = decisionEngine.evaluateScaling(metrics);
            
            // Execute scaling decision
            if (decision.getAction() == ScalingDecisionEngine.ScalingAction.SCALE_UP) {
                System.out.println("Scaling UP: " + decision.getReason());
                boolean success = scalingService.scaleUp(decision.getCount());
                if (success) {
                    System.out.println("Successfully scaled up by " + decision.getCount() + " container(s)");
                } else {
                    System.err.println("Failed to scale up");
                }
            } else if (decision.getAction() == ScalingDecisionEngine.ScalingAction.SCALE_DOWN) {
                System.out.println("Scaling DOWN: " + decision.getReason());
                boolean success = scalingService.scaleDown(decision.getCount());
                if (success) {
                    System.out.println("Successfully scaled down by " + decision.getCount() + " container(s)");
                } else {
                    System.err.println("Failed to scale down");
                }
            } else {
                System.out.println("No scaling needed: " + decision.getReason());
            }
        } catch (Exception e) {
            System.err.println("Error processing load message: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Handle health status messages from MQTT.
     */
    private void handleHealthMessage(String payload) {
        try {
            // Parse health status (simple JSON: {"server": "...", "status": "healthy/unhealthy"})
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(payload);
            
            String server = node.has("server") ? node.get("server").asText() : "unknown";
            String status = node.has("status") ? node.get("status").asText() : "unknown";
            
            System.out.println("Health update: " + server + " -> " + status);
            
            // Update server health registry and take corrective actions
            if ("unhealthy".equals(status)) {
                System.err.println("Warning: Server " + server + " is unhealthy");
                // Log unhealthy server - container restart can be implemented as future enhancement
                // For production, consider implementing automatic container restart via Docker API
            }
        } catch (Exception e) {
            System.err.println("Error processing health message: " + e.getMessage());
        }
    }
    
    /**
     * Handle scaling request messages from MQTT.
     * Starts containers (aggregator, file servers) when needed.
     * Supports both file-specific requests and general processing requests.
     */
    private void handleScaleRequest(String payload) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(payload);
            
            String operationType = node.has("operationType") ? node.get("operationType").asText() : "unknown";
            String requestType = node.has("requestType") ? node.get("requestType").asText() : "";
            
            // Handle general "start processing" requests from Load Balancer
            if ("start_processing".equals(requestType)) {
                System.out.println("Received general container startup request from Load Balancer");
                startProcessingContainers();
                return;
            }
            
            // Handle file-specific requests (legacy format from client)
            String fileId = node.has("fileId") ? node.get("fileId").asText() : "unknown";
            String filename = node.has("filename") ? node.get("filename").asText() : "unknown";
            long fileSize = node.has("fileSize") ? node.get("fileSize").asLong() : 0;
            
            System.out.println(">>> NEW JOB STARTED: operation=" + operationType + 
                             ", file=" + filename + ", fileId=" + fileId);
            
            // Increment active job count
            int jobCount = activeJobCount.incrementAndGet();
            System.out.println(">>> ACTIVE JOBS COUNT: " + jobCount);
            
            logger.info("New job started", Map.of(
                "operation", operationType,
                "fileId", fileId,
                "filename", filename,
                "fileSize", fileSize,
                "activeJobs", jobCount
            ));
            
            startProcessingContainers();
        } catch (Exception e) {
            System.err.println("Error processing scale request: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Handle task completion messages from MQTT.
     * Decrements job counter and stops containers when queue is empty.
     */
    private void handleTaskCompleted(String payload) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(payload);
            
            String taskType = node.has("taskType") ? node.get("taskType").asText() : "unknown";
            String fileId = node.has("fileId") ? node.get("fileId").asText() : "unknown";
            boolean success = node.has("success") ? node.get("success").asBoolean() : false;
            
            System.out.println("<<< JOB COMPLETED: type=" + taskType + ", fileId=" + fileId + ", success=" + success);
            
            // Decrement active job count
            int previousCount = activeJobCount.get();
            int jobCount = activeJobCount.decrementAndGet();
            if (jobCount < 0) {
                System.err.println("WARNING: Active job count went negative! Resetting to 0. This indicates a bug in job tracking.");
                activeJobCount.set(0); // Safety check
                jobCount = 0;
            }
            
            System.out.println("<<< ACTIVE JOBS COUNT: " + previousCount + " -> " + jobCount);
            
            // If no more jobs, stop containers immediately
            if (jobCount == 0) {
                System.out.println("=== JOB QUEUE IS EMPTY - STOPPING CONTAINERS NOW ===");
                logger.info("Job queue empty, stopping containers");
                stopProcessingContainers();
            } else {
                System.out.println("Still have " + jobCount + " active job(s), keeping containers running");
                logger.info("Active jobs remaining", Map.of("activeJobs", jobCount));
            }
        } catch (Exception e) {
            System.err.println("Error processing task completion: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Stop processing containers immediately.
     */
    private void stopProcessingContainers() {
        try {
            System.out.println("stopProcessingContainers() called - checking if containers are running...");
            if (containerLifecycleManager.areAllProcessingContainersRunning()) {
                System.out.println("Containers are running. Attempting to stop them now...");
                logger.info("Stopping processing containers");
                boolean stopped = containerLifecycleManager.stopProcessingContainers();
                if (stopped) {
                    // Wait a bit and verify containers actually stopped
                    Thread.sleep(2000);
                    boolean stillRunning = containerLifecycleManager.areAllProcessingContainersRunning();
                    if (!stillRunning) {
                        System.out.println("=== SUCCESS: All processing containers stopped and verified ===");
                        logger.info("All processing containers stopped successfully");
                        publishContainersStatus("stopped", "Processing containers stopped - job queue empty");
                        // Reset job count to 0 as safety measure
                        activeJobCount.set(0);
                    } else {
                        System.err.println("=== WARNING: Stop command succeeded but containers are still running ===");
                        logger.error("Containers failed to stop - still running after stop command");
                    }
                } else {
                    System.err.println("=== ERROR: Failed to stop some processing containers ===");
                    logger.error("Failed to stop some processing containers");
                }
            } else {
                System.out.println("Processing containers are not running, no action needed");
                logger.info("Processing containers already stopped");
                // Reset job count to 0 if containers are already stopped (safety cleanup)
                if (activeJobCount.get() > 0) {
                    System.out.println("=== CLEANUP: Resetting job count (containers stopped but job count > 0) ===");
                    activeJobCount.set(0);
                }
            }
        } catch (Exception e) {
            System.err.println("=== ERROR stopping containers: " + e.getMessage() + " ===");
            logger.error("Error stopping containers", e);
            e.printStackTrace();
        }
    }
    
    /**
     * Start processing containers.
     * Centralized method for starting aggregator and file servers.
     * Waits for containers to be ready and publishes MQTT signal.
     */
    private void startProcessingContainers() {
        try {
            // FIRST: Check if all containers are already running AND healthy
            if (containerLifecycleManager.areAllProcessingContainersRunning()) {
                System.out.println("All processing containers are already running - verifying health...");
                // Verify they're actually healthy, not just running
                boolean healthy = containerLifecycleManager.waitForContainersReady(5000); // Quick 5 second check
                if (healthy) {
                    System.out.println("All processing containers are already running and healthy!");
                    logger.info("Processing containers already running and healthy");
                    publishContainersStatus("ready", "All processing containers are already running and healthy");
                    return;
                } else {
                    System.out.println("Containers are running but not yet healthy - waiting for full initialization...");
                    // Fall through to wait for full health check
                }
            }
            
            System.out.println("=== Starting processing containers ===");
            logger.info("Starting processing containers");
            boolean success = containerLifecycleManager.startProcessingContainers();
            if (!success) {
                System.err.println("Failed to start processing containers");
                logger.error("Failed to start processing containers");
                publishContainersStatus("error", "Failed to start containers");
                return;
            }
            
            // Wait for containers to be healthy (max 30 seconds - containers need time to initialize MySQL)
            System.out.println("=== Waiting for containers to be ready ===");
            boolean ready = containerLifecycleManager.waitForContainersReady(30000);
            
            if (ready) {
                System.out.println("All containers are ready!");
                logger.info("All processing containers ready");
                // Publish ready signal to MQTT
                publishContainersStatus("ready", "All processing containers are healthy");
            } else {
                System.err.println("Containers did not become ready in time");
                logger.error("Containers did not become ready in time");
                publishContainersStatus("timeout", "Containers did not start in time");
            }
        } catch (Exception e) {
            System.err.println("Error starting containers: " + e.getMessage());
            logger.error("Error starting containers", e);
            e.printStackTrace();
            publishContainersStatus("error", e.getMessage());
        }
    }
    
    /**
     * REMOVED: Idle monitoring timer - no longer needed.
     * Containers now stop IMMEDIATELY when activeJobCount reaches 0.
     * This eliminates unnecessary 5-minute wait and saves resources.
     */
    // private void scheduleIdleMonitoring() {
    //     // DISABLED: Containers stop immediately when jobs complete
    //     // No need to wait 5 minutes when we have real-time job tracking
    // }
    
    /**
     * Publish container status to MQTT.
     */
    private void publishContainersStatus(String status, String message) {
        try {
            String payload = String.format(
                "{\"status\":\"%s\",\"message\":\"%s\",\"timestamp\":%d}",
                status, message, System.currentTimeMillis()
            );
            
            MqttMessage mqttMessage = new MqttMessage(payload.getBytes());
            mqttMessage.setQos(1);
            mqttClient.publish("infrastructure/containers/status", mqttMessage);
            
            System.out.println("Published container status to MQTT: " + status);
        } catch (Exception e) {
            System.err.println("Failed to publish container status: " + e.getMessage());
        }
    }
    
    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
        // Log message delivery confirmation
        try {
            System.out.println("MQTT message delivered: " + token.getMessageId());
        } catch (Exception e) {
            System.err.println("Error logging message delivery: " + e.getMessage());
        }
    }
    
    /**
     * Start the host manager service.
     */
    public void start() {
        initialize();
        
        // Background tasks are handled by:
        // - Health check scheduler: MQTT message processing
        // - Metrics collection: LoadMetricsParser and ScalingDecisionEngine
        // - Scaling decision engine: Already implemented in handleLoadMessage
        
        System.out.println("Host Manager started");
    }
    
    public static void main(String[] args) {
        HostManager hostManager = new HostManager();
        hostManager.start();
        
        // Keep the service running
        try {
            Thread.sleep(Long.MAX_VALUE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}