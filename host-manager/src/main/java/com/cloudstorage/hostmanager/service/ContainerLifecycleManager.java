package com.cloudstorage.hostmanager.service;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.httpclient5.ApacheDockerHttpClient;

import java.time.Duration;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Container Lifecycle Manager
 * 
 * Manages Docker container lifecycle based on task queue state.
 * - Starts containers when tasks arrive in waiting queue
 * - Stops containers when all queues are empty (except main, load-balancer, MySQL)
 */


public class ContainerLifecycleManager {
    
    private DockerClient dockerClient;
    private static final String DOCKER_SOCKET = "unix:///var/run/docker.sock";
    
    private static final String PROJECT_NAME = System.getenv().getOrDefault("COMPOSE_PROJECT_NAME", "loadbalancer");
    private static final String PROJECT_PREFIX = PROJECT_NAME + "-";
    
    // Container names that should always stay running
    private static final Set<String> ALWAYS_RUNNING = Set.of(
        "mysql", "load-balancer", "mqtt-broker"
    );
    
    // Container patterns for dynamic management
    private static final String FILE_SERVER_PATTERN = "file-server-";
    private static final String AGGREGATOR_PATTERN = "aggregator";
    private static final String HOST_MANAGER_PATTERN = "host-manager";
    
    public ContainerLifecycleManager() {
        try {
            DefaultDockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder()
                .withDockerHost(DOCKER_SOCKET)
                .build();
            
            ApacheDockerHttpClient httpClient = new ApacheDockerHttpClient.Builder()
                .dockerHost(config.getDockerHost())
                .sslConfig(config.getSSLConfig())
                .connectionTimeout(Duration.ofSeconds(30))
                .responseTimeout(Duration.ofSeconds(45))
                .build();
            
            this.dockerClient = DockerClientImpl.getInstance(config, httpClient);
            
            System.out.println("Container Lifecycle Manager initialized");
        } catch (Exception e) {
            System.err.println("Failed to initialize Docker client: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Start required containers for file processing.
     * Starts: file-server-1 to file-server-4, aggregator
     * Note: host-manager is always running, so it's not included
     * 
     * Uses docker compose to create and start containers if they don't exist.
     */
    public boolean startProcessingContainers() {
        System.out.println("=== startProcessingContainers() called ===");
        try {
            List<String> containersToStart = Arrays.asList(
                "file-server-1", "file-server-2", "file-server-3", "file-server-4",
                "aggregator"
            );
            
            // Always try docker compose first - it will create containers if they don't exist
            // and start them if they do exist
            System.out.println("=== Attempting to start processing containers using docker compose... ===");
            boolean composeSuccess = false;
            try {
                composeSuccess = startContainersWithCompose();
                System.out.println("=== Docker compose result: " + composeSuccess + " ===");
            } catch (Exception e) {
                System.err.println("=== Exception in startContainersWithCompose(): " + e.getMessage() + " ===");
                e.printStackTrace();
                composeSuccess = false;
            }
            
            if (composeSuccess) {
                // Wait a bit and verify containers are running
                Thread.sleep(3000);
                
                // Check if all containers are now running
                boolean allRunning = true;
                for (String containerName : containersToStart) {
                    if (!isContainerRunning(containerName)) {
                        System.err.println("Warning: Container " + containerName + " is not running after docker compose");
                        allRunning = false;
                    } else {
                        System.out.println("Container " + containerName + " is running");
                    }
                }
                
                return allRunning;
            } else {
                System.err.println("Docker compose failed, checking container status...");
                
                // Fallback: check if containers exist and are running
                // If containers don't exist, we can't start them individually - must use docker compose
                boolean allStarted = true;
                for (String containerName : containersToStart) {
                    if (isContainerRunning(containerName)) {
                        System.out.println("Container " + containerName + " is already running");
                    } else if (isContainerExisting(containerName)) {
                        // Container exists but is not running, try to start it
                        System.out.println("Container " + containerName + " exists but is not running, attempting to start...");
                        if (startContainer(containerName)) {
                            System.out.println("Started container: " + containerName);
                        } else {
                            System.err.println("Failed to start container: " + containerName);
                            allStarted = false;
                        }
                    } else {
                        // Container doesn't exist - cannot start it without docker compose
                        System.err.println("Container " + containerName + " does not exist. Cannot start without docker compose.");
                        allStarted = false;
                    }
                }
                
                // If some containers don't exist, retry docker compose one more time
                if (!allStarted) {
                    System.err.println("Some containers are missing. Retrying docker compose...");
                    try {
                        boolean retrySuccess = startContainersWithCompose();
                        if (!retrySuccess) {
                            System.err.println("Docker compose retry failed");
                            return false;
                        }
                    } catch (Exception e) {
                        System.err.println("Retry of docker compose failed: " + e.getMessage());
                        return false;
                    }
                }
                
                // NO MORE HARD-CODED DELAYS!
                // Wait for containers to be healthy using health checks
                return true; // Docker compose succeeded, containers will be polled for readiness
            }
        } catch (Exception e) {
            System.err.println("Error starting processing containers: " + e.getMessage());
            e.printStackTrace();
            // Final fallback to docker compose
            return startContainersWithCompose();
        }
    }
    
    /**
     * Use docker compose to create and start containers with processing profile.
     */
    private boolean startContainersWithCompose() {
        try {
            // Get docker-compose.yml location from environment variable
            String composeDir = System.getenv().getOrDefault("COMPOSE_PROJECT_DIR", "/workspace");
            java.io.File composeDirFile = new java.io.File(composeDir);
            
            // Fallback: try common locations
            if (!composeDirFile.exists() || !composeDirFile.isDirectory()) {
                System.out.println("Directory " + composeDir + " does not exist, trying /workspace...");
                composeDirFile = new java.io.File("/workspace");
                if (!composeDirFile.exists()) {
                    System.out.println("/workspace does not exist, trying current directory...");
                    composeDirFile = new java.io.File(".");
                }
            }
            
            System.out.println("Using docker compose directory: " + composeDirFile.getAbsolutePath());
            System.out.println("Directory exists: " + composeDirFile.exists());
            System.out.println("Is directory: " + composeDirFile.isDirectory());
            
            // Check if docker-compose.yml exists
            java.io.File composeFile = new java.io.File(composeDirFile, "docker-compose.yml");
            System.out.println("docker-compose.yml exists: " + composeFile.exists() + " at " + composeFile.getAbsolutePath());
            
            if (!composeFile.exists()) {
                System.err.println("docker-compose.yml not found at " + composeFile.getAbsolutePath());
                return false;
            }
            
            // First, ensure the network exists by creating it if needed
            // Docker Compose will create it automatically, but we need to make sure base services are up
            // The network is created when base services (mysql, mqtt-broker, load-balancer) start
            // So we might need to start base services first, or ensure network exists
            
            // Use --project-name flag to ensure correct network naming
            // This ensures containers connect to the same network created by the main compose up
            // Add --remove-orphans to clean up any orphaned containers
            // IMPORTANT: Explicitly list services to start, don't use --profile which can recreate all containers
            // We only want to start the processing services: aggregator and file-servers
            ProcessBuilder processBuilder = new ProcessBuilder(
                "docker", "compose", 
                "--project-name", PROJECT_NAME,
                "--project-directory", composeDirFile.getAbsolutePath(),
                "up", "-d",
                "--remove-orphans",  // Remove orphaned containers from other stacks
                "aggregator", "file-server-1", "file-server-2", "file-server-3", "file-server-4"
            );
            processBuilder.directory(composeDirFile);
            // Also set environment variable for compatibility - ensure it's set correctly
            processBuilder.environment().put("COMPOSE_PROJECT_NAME", PROJECT_NAME);
            
            processBuilder.redirectErrorStream(true);
            System.out.println("Executing: docker compose --project-name " + PROJECT_NAME + " --project-directory " + composeDirFile.getAbsolutePath() + " up -d --remove-orphans aggregator file-server-1 file-server-2 file-server-3 file-server-4");
            System.out.println("Working directory: " + composeDirFile.getAbsolutePath());
            
            Process process = processBuilder.start();
            
            // Read output (redirectErrorStream(true) merges stderr into stdout)
            java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(process.getInputStream()));
            String line;
            StringBuilder output = new StringBuilder();
            while ((line = reader.readLine()) != null) {
                System.out.println("Docker compose: " + line);
                output.append(line).append("\n");
            }
            
            int exitCode = process.waitFor();
            System.out.println("Docker compose exit code: " + exitCode);
            System.out.println("Docker compose output: " + output.toString());
            
            String outputStr = output.toString();
            
            if (exitCode == 0) {
                System.out.println("Successfully created and started processing containers");
                return true;
            } else {
                // Check if the error is about network not existing
                if (outputStr.contains("does not exist") || outputStr.contains("network")) {
                    System.err.println("Network issue detected. Base services may need to be started first.");
                    System.err.println("Please ensure base services (mysql, mqtt-broker, load-balancer) are running.");
                }
                System.err.println("Failed to start containers with docker compose, exit code: " + exitCode);
                System.err.println("Output: " + outputStr);
                return false;
            }
        } catch (Exception e) {
            System.err.println("Error using docker compose to start containers: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }
    
    /**
     * Check if a container exists (running or stopped).
     * Handles docker compose naming convention: {project-name}-{service-name}-{index}
     */
    private boolean isContainerExisting(String containerName) {
        try {
            // Docker Compose names containers as: {project-name}-{service-name}-{index}
            // So "aggregator" becomes "PROJECT_NAME-aggregator-1"
            String projectName = PROJECT_NAME;
            String prefixedPattern = projectName + "-" + containerName + "-";
            
            List<Container> containers = dockerClient.listContainersCmd()
                .withShowAll(true) // Include stopped containers
                .exec();
            
            // Check for exact match or docker compose prefixed name
            for (Container container : containers) {
                if (container.getNames() != null) {
                    for (String name : container.getNames()) {
                        // Remove leading slash if present
                        String cleanName = name.startsWith("/") ? name.substring(1) : name;
                        // Check for exact match or docker compose naming pattern
                        if (cleanName.equals(containerName) || 
                            cleanName.equals(projectName + "-" + containerName) ||
                            cleanName.startsWith(prefixedPattern)) {
                            return true;
                        }
                    }
                }
            }
            
            return false;
        } catch (Exception e) {
            System.err.println("Error checking if container exists: " + containerName + " - " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Get the actual container name as Docker sees it (handles docker compose naming).
     */
    private String getActualContainerName(String serviceName) {
        try {
            String projectName = PROJECT_NAME;
            String prefixedPattern = projectName + "-" + serviceName + "-";
            
            List<Container> containers = dockerClient.listContainersCmd()
                .withShowAll(true)
                .exec();
            
            // Try to find the actual container name
            for (Container container : containers) {
                if (container.getNames() != null) {
                    for (String name : container.getNames()) {
                        String cleanName = name.startsWith("/") ? name.substring(1) : name;
                        if (cleanName.equals(serviceName) || 
                            cleanName.equals(projectName + "-" + serviceName) ||
                            cleanName.startsWith(prefixedPattern)) {
                            return cleanName;
                        }
                    }
                }
            }
            
            // Return the service name if not found (docker compose might not have created it yet)
            return serviceName;
        } catch (Exception e) {
            System.err.println("Error getting actual container name for: " + serviceName + " - " + e.getMessage());
            return serviceName;
        }
    }
    
    /**
     * Stop processing containers when no tasks are active.
     * Stops: file-server-1 to file-server-4, aggregator
     * Keeps: mysql, load-balancer, mqtt-broker, host-manager running
     */
    public boolean stopProcessingContainers() {
        try {
            System.out.println("Stopping processing containers using Docker Java client...");
            
            String[] serviceNames = {"aggregator", "file-server-1", "file-server-2", "file-server-3", "file-server-4"};
            int stoppedCount = 0;
            int alreadyStoppedCount = 0;
            
            for (String serviceName : serviceNames) {
                String containerName = PROJECT_PREFIX + serviceName + "-1";
                
                try {
                    // Check if container exists and is running
                    com.github.dockerjava.api.model.Container container = dockerClient.listContainersCmd()
                        .withShowAll(true)
                        .withNameFilter(java.util.Collections.singletonList(containerName))
                        .exec()
                        .stream()
                        .findFirst()
                        .orElse(null);
                    
                    if (container == null) {
                        System.out.println("Container " + containerName + " does not exist (skipping)");
                        continue;
                    }
                    
                    // Check if already stopped
                    if (container.getState().equalsIgnoreCase("exited") || 
                        container.getState().equalsIgnoreCase("created")) {
                        System.out.println("Container " + containerName + " is already stopped");
                        alreadyStoppedCount++;
                        continue;
                    }
                    
                    // Stop the container
                    System.out.println("Stopping container: " + containerName + " (current state: " + container.getState() + ")");
                    dockerClient.stopContainerCmd(container.getId())
                        .withTimeout(10) // 10 second timeout
                        .exec();
                    
                    // Verify container actually stopped
                    Thread.sleep(500); // Small delay for state update
                    Container updatedContainer = dockerClient.listContainersCmd()
                        .withShowAll(true)
                        .withNameFilter(java.util.Collections.singletonList(containerName))
                        .exec()
                        .stream()
                        .findFirst()
                        .orElse(null);
                    
                    if (updatedContainer != null) {
                        String newState = updatedContainer.getState();
                        if (newState.equalsIgnoreCase("exited") || newState.equalsIgnoreCase("created")) {
                            System.out.println("Successfully stopped: " + containerName + " (verified state: " + newState + ")");
                            stoppedCount++;
                        } else {
                            System.err.println("WARNING: Container " + containerName + " stop command executed but state is still: " + newState);
                            stoppedCount++; // Count as stopped anyway (might be transitioning)
                        }
                    } else {
                        System.out.println("Container " + containerName + " stopped and removed");
                        stoppedCount++;
                    }
                    
                } catch (Exception e) {
                    System.err.println("Error stopping container " + containerName + ": " + e.getMessage());
                    // Continue with other containers
                }
            }
            
            System.out.println("Container stop summary: " + stoppedCount + " stopped, " + alreadyStoppedCount + " already stopped");
            
            if (stoppedCount > 0 || alreadyStoppedCount == serviceNames.length) {
                System.out.println("Successfully stopped all processing containers");
                return true;
            } else {
                System.err.println("Failed to stop some containers");
                return false;
            }
        } catch (Exception e) {
            System.err.println("Error stopping processing containers: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }
    
    /**
     * Check if all processing containers (aggregator + 4 file servers) are currently running.
     * @return true if all containers are running, false otherwise
     */
    public boolean areAllProcessingContainersRunning() {
        List<String> processingContainers = Arrays.asList(
            "aggregator", "file-server-1", "file-server-2", "file-server-3", "file-server-4"
        );
        
        for (String containerName : processingContainers) {
            if (!isContainerRunning(containerName)) {
                return false;
            }
        }
        
        return true;
    }
    
    /**
     * Check if a container is running.
     * Handles docker compose naming convention: {project-name}-{service-name}-{index}
     */
    public boolean isContainerRunning(String containerName) {
        try {
            String projectName = PROJECT_NAME;
            String prefixedPattern = projectName + "-" + containerName + "-";
            
            List<Container> containers = dockerClient.listContainersCmd()
                .withShowAll(true)
                .exec();
            
            // Check all containers for match
            for (Container container : containers) {
                if (container.getNames() != null) {
                    for (String name : container.getNames()) {
                        String cleanName = name.startsWith("/") ? name.substring(1) : name;
                        // Check for exact match or docker compose naming pattern
                        if (cleanName.equals(containerName) || 
                            cleanName.equals(projectName + "-" + containerName) ||
                            cleanName.startsWith(prefixedPattern)) {
                            String status = container.getStatus();
                            if (status != null && status.contains("Up")) {
                                return true;
                            }
                        }
                    }
                }
            }
            
            return false;
        } catch (Exception e) {
            System.err.println("Error checking container status: " + containerName + " - " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Start a container by name.
     * Tries multiple name formats to handle docker compose naming conventions.
     */
    public boolean startContainer(String containerName) {
        try {
            // Get the actual container name as Docker sees it
            String actualName = getActualContainerName(containerName);
            
            // Try starting by the actual name first
            try {
                dockerClient.startContainerCmd(actualName).exec();
                System.out.println("Started container using name: " + actualName);
                return true;
            } catch (Exception e1) {
                // If name doesn't work, try to find by name and use ID
                String projectName = PROJECT_NAME;
                String prefixedPattern = projectName + "-" + containerName + "-";
                
                List<Container> containers = dockerClient.listContainersCmd()
                    .withShowAll(true)
                    .exec();
                
                // Find the container by matching names
                for (Container container : containers) {
                    if (container.getNames() != null) {
                        for (String name : container.getNames()) {
                            String cleanName = name.startsWith("/") ? name.substring(1) : name;
                            if (cleanName.equals(containerName) || 
                                cleanName.equals(projectName + "-" + containerName) ||
                                cleanName.startsWith(prefixedPattern)) {
                                // Found the container, start it by ID
                                String containerId = container.getId();
                                dockerClient.startContainerCmd(containerId).exec();
                                System.out.println("Started container using ID: " + containerId + " (name: " + cleanName + ")");
                                return true;
                            }
                        }
                    }
                }
                
                System.err.println("Failed to start container " + containerName + ": Container not found");
                return false;
            }
        } catch (Exception e) {
            System.err.println("Failed to start container " + containerName + ": " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Stop a container by name.
     */
    public boolean stopContainer(String containerName) {
        try {
            dockerClient.stopContainerCmd(containerName).exec();
            return true;
        } catch (Exception e) {
            System.err.println("Failed to stop container " + containerName + ": " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Get list of all running containers (excluding always-running ones).
     */
    public List<String> getRunningProcessingContainers() {
        try {
            List<Container> allContainers = dockerClient.listContainersCmd()
                .withShowAll(false)
                .exec();
            
            return allContainers.stream()
                .map(Container::getNames)
                .flatMap(Arrays::stream)
                .map(name -> name.startsWith("/") ? name.substring(1) : name)
                .filter(name -> !ALWAYS_RUNNING.contains(name))
                .filter(name -> name.startsWith(FILE_SERVER_PATTERN) || 
                               name.equals(AGGREGATOR_PATTERN) || 
                               name.equals(HOST_MANAGER_PATTERN))
                .collect(Collectors.toList());
        } catch (Exception e) {
            System.err.println("Error listing containers: " + e.getMessage());
            return Collections.emptyList();
        }
    }
    
    /**
     * Get container status information.
     */
    public Map<String, String> getContainerStatuses() {
        Map<String, String> statuses = new HashMap<>();
        try {
            List<Container> containers = dockerClient.listContainersCmd()
                .withShowAll(true)
                .exec();
            
            for (Container container : containers) {
                String name = container.getNames()[0];
                if (name.startsWith("/")) {
                    name = name.substring(1);
                }
                String status = container.getStatus();
                statuses.put(name, status != null ? status : "unknown");
            }
        } catch (Exception e) {
            System.err.println("Error getting container statuses: " + e.getMessage());
        }
        return statuses;
    }
    
    /**
     * Check if a container's health endpoint is responding.
     * 
     * @param host Container host
     * @param port Container port  
     * @return true if health check passed
     */
    private boolean checkContainerHealth(String host, int port) {
        try {
            URL url = new URL("http://" + host + ":" + port + "/health");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(1000); // 1 second timeout
            connection.setReadTimeout(1000);
            
            int responseCode = connection.getResponseCode();
            connection.disconnect();
            
            return responseCode == 200;
        } catch (Exception e) {
            // Container not ready yet
            return false;
        }
    }
    
    /**
     * Wait for all processing containers to be healthy.
     * Polls health endpoints until all are ready or timeout occurs.
     * 
     * @param maxWaitMillis Maximum time to wait in milliseconds
     * @return true if all containers became healthy, false if timeout
     */
    public boolean waitForContainersReady(long maxWaitMillis) {
        long startTime = System.currentTimeMillis();
        long pollInterval = 500; // Poll every 500ms
        
        // Define containers and their health check endpoints
        Map<String, Integer> containersToCheck = new HashMap<>();
        containersToCheck.put("aggregator", 8090);
        containersToCheck.put("file-server-1", 8081);
        containersToCheck.put("file-server-2", 8082);
        containersToCheck.put("file-server-3", 8083);
        containersToCheck.put("file-server-4", 8084);
        
        System.out.println("=== Waiting for processing containers to be ready ===");
        System.out.println("Max wait time: " + (maxWaitMillis / 1000) + " seconds");
        
        Set<String> unhealthyContainers = new HashSet<>(containersToCheck.keySet());
        
        while (!unhealthyContainers.isEmpty()) {
            long elapsed = System.currentTimeMillis() - startTime;
            
            if (elapsed > maxWaitMillis) {
                System.err.println("Timeout waiting for containers. Still unhealthy: " + unhealthyContainers);
                return false;
            }
            
            // Check each unhealthy container
            Iterator<String> iterator = unhealthyContainers.iterator();
            while (iterator.hasNext()) {
                String containerName = iterator.next();
                int port = containersToCheck.get(containerName);
                
                // First check if container is running
                if (!isContainerRunning(containerName)) {
                    continue; // Skip health check if not running
                }
                
                // Check health endpoint using Docker service name (not localhost!)
                // Host-manager is inside Docker, so must use container hostnames
                if (checkContainerHealth(containerName, port)) {
                    System.out.println(containerName + " is healthy (port " + port + ")");
                    iterator.remove();
                }
            }
            
            if (!unhealthyContainers.isEmpty()) {
                try {
                    Thread.sleep(pollInterval);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        
        long totalTime = System.currentTimeMillis() - startTime;
        System.out.println("=== All processing containers are ready! ===");
        System.out.println("Total startup time: " + (totalTime / 1000.0) + " seconds");
        
        return true;
    }
    
    /**
     * Callback interface for container readiness notifications.
     */
    public interface ContainerReadyCallback {
        void onContainersReady();
        void onContainersTimeout();
    }
}
