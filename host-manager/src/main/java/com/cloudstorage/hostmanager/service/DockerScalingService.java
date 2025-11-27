package com.cloudstorage.hostmanager.service;

/**
 * Service interface for Docker container scaling operations.
 * 
 * Future enhancements:
 * - Container health checks
 * - Resource monitoring
 * - Scaling policy configuration
 * - Advanced container lifecycle management
 */
public interface DockerScalingService {
    
    /**
     * Scale up file-server containers.
     * 
     * @param count Number of containers to add
     * @return true if scaling was successful
     */
    boolean scaleUp(int count);
    
    /**
     * Scale down file-server containers.
     * 
     * @param count Number of containers to remove
     * @return true if scaling was successful
     */
    boolean scaleDown(int count);
    
    // Note: getCurrentContainerCount() is implemented in DockerScalingServiceImpl
    // 
    // Future enhancements:
    // - ContainerHealth getContainerHealth(String containerId)
    // - void restartContainer(String containerId)
    // - ResourceUsage getResourceUsage()
}
