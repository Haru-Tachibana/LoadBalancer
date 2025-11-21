/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.loadbalancer.strategy;

import java.util.List;

/**
 * Interface for load balancing strategies.
 * 
 * Future enhancements:
 * - Server health reporting
 * - Load metrics collection
 * - Strategy-specific configuration
 * - Server weight management
 */
public interface LoadBalancingStrategy {
    
    String selectServer(List<String> servers);
    
    // Note: Server health and metrics are managed by LoadBalancer and HealthCheckService
    // 
    // Future enhancements:
    // - void updateServerHealth(String server, boolean healthy)
    // - void updateServerMetrics(String server, ServerMetrics metrics)
    // - ServerMetrics getServerMetrics(String server)
}
