package com.cloudstorage.hostmanager.service;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.httpclient5.ApacheDockerHttpClient;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.RestartPolicy;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Implementation of Docker scaling service using Docker Java Client.
 */
public class DockerScalingServiceImpl implements DockerScalingService {
    
    private DockerClient dockerClient;
    private static final String IMAGE_NAME = "file-server:latest";
    private static final String CONTAINER_NAME_PREFIX = "file-server-";
    private static final String NETWORK_NAME = "cloud-storage-monorepo_default";
    
    public DockerScalingServiceImpl() {
        // Initialize Docker client
        try {
            String dockerHost = System.getenv().getOrDefault("DOCKER_HOST", "unix:///var/run/docker.sock");
            DefaultDockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder()
                .withDockerHost(dockerHost)
                .build();
            ApacheDockerHttpClient httpClient = new ApacheDockerHttpClient.Builder()
                .dockerHost(java.net.URI.create(dockerHost))
                .build();
            this.dockerClient = DockerClientImpl.getInstance(config, httpClient);
        } catch (Exception e) {
            System.err.println("Failed to initialize Docker client: " + e.getMessage());
            // Fallback to ProcessBuilder if Docker client fails
        }
    }
    
    @Override
    public boolean scaleUp(int count) {
        if (count <= 0) {
            throw new IllegalArgumentException("Scale count must be positive");
        }
        
        if (dockerClient == null) {
            // Fallback to docker-compose command
            return scaleUpWithCompose(count);
        }
        
        try {
            // Get current container count
            int currentCount = getCurrentContainerCount();
            
            // Create and start new containers
            for (int i = 0; i < count; i++) {
                String containerName = CONTAINER_NAME_PREFIX + (currentCount + i + 1);
                
                CreateContainerResponse container = dockerClient.createContainerCmd(IMAGE_NAME)
                    .withName(containerName)
                    .withHostConfig(HostConfig.newHostConfig()
                        .withRestartPolicy(RestartPolicy.alwaysRestart())
                        .withNetworkMode(NETWORK_NAME))
                    .withEnv("SERVER_ID=" + (currentCount + i + 1))
                    .exec();
                
                dockerClient.startContainerCmd(container.getId()).exec();
                System.out.println("Created and started container: " + containerName);
            }
            
            return true;
        } catch (Exception e) {
            System.err.println("Failed to scale up containers: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }
    
    /**
     * Fallback method using docker-compose.
     */
    private boolean scaleUpWithCompose(int count) {
        try {
            ProcessBuilder processBuilder = new ProcessBuilder(
                "docker-compose", "up", "-d", "--scale", "file-server=+" + count
            );
            processBuilder.directory(new java.io.File("."));
            Process process = processBuilder.start();
            int exitCode = process.waitFor();
            return exitCode == 0;
        } catch (Exception e) {
            System.err.println("Failed to scale up with docker-compose: " + e.getMessage());
            return false;
        }
    }
    
    @Override
    public boolean scaleDown(int count) {
        if (count <= 0) {
            throw new IllegalArgumentException("Scale count must be positive");
        }
        
        if (dockerClient == null) {
            // Fallback to docker-compose command
            return scaleDownWithCompose(count);
        }
        
        try {
            // Get list of file-server containers
            List<Container> containers = dockerClient.listContainersCmd()
                .withNameFilter(java.util.Arrays.asList(CONTAINER_NAME_PREFIX + "*"))
                .withShowAll(true)
                .exec();
            
            // Sort by creation time (oldest first) and take the first 'count' containers
            List<Container> containersToRemove = containers.stream()
                .sorted((c1, c2) -> Long.compare(c1.getCreated(), c2.getCreated()))
                .limit(count)
                .collect(Collectors.toList());
            
            // Stop and remove containers
            for (Container container : containersToRemove) {
                String containerId = container.getId();
                String containerName = container.getNames()[0];
                
                // Stop container gracefully
                dockerClient.stopContainerCmd(containerId).exec();
                System.out.println("Stopped container: " + containerName);
                
                // Remove container
                dockerClient.removeContainerCmd(containerId).exec();
                System.out.println("Removed container: " + containerName);
            }
            
            return true;
        } catch (Exception e) {
            System.err.println("Failed to scale down containers: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }
    
    /**
     * Fallback method using docker-compose.
     */
    private boolean scaleDownWithCompose(int count) {
        try {
            ProcessBuilder processBuilder = new ProcessBuilder(
                "docker-compose", "up", "-d", "--scale", "file-server=-" + count
            );
            processBuilder.directory(new java.io.File("."));
            Process process = processBuilder.start();
            int exitCode = process.waitFor();
            return exitCode == 0;
        } catch (Exception e) {
            System.err.println("Failed to scale down with docker-compose: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Get current number of file-server containers.
     */
    private int getCurrentContainerCount() {
        try {
            if (dockerClient == null) {
                return 0;
            }
            
            List<Container> containers = dockerClient.listContainersCmd()
                .withNameFilter(java.util.Arrays.asList(CONTAINER_NAME_PREFIX + "*"))
                .withShowAll(true)
                .exec();
            
            return containers.size();
        } catch (Exception e) {
            System.err.println("Failed to get container count: " + e.getMessage());
            return 0;
        }
    }
    
    /**
     * Get Docker client instance.
     */
    public DockerClient getDockerClient() {
        return dockerClient;
    }
}
