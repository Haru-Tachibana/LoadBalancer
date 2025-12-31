/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.loadbalancer.strategy;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Round Robin load balancing strategy.
 * 
 * Current implementation: Thread-safe atomic counter
 * 
 * Future enhancements:
 * - LongAdder for higher throughput
 * - Server weight support (weighted round robin)
 * - Server capacity tracking
 * - Performance metrics collection
 */
public class RoundRobinStrategy implements LoadBalancingStrategy {
    
    private final AtomicInteger counter = new AtomicInteger(0);
    
    @Override
    public String selectServer(List<String> servers) {
        if (servers == null || servers.isEmpty()) {
            throw new IllegalStateException("No servers available");
        }

        int index = counter.getAndIncrement() % servers.size();
        String selectedServer = servers.get(index);
        
        return selectedServer;
    }
    
    // Note: Server health tracking is handled by HealthCheckService in LoadBalancer
    // Server metrics collection is handled via MQTT in LoadBalancer
    // 
    // Future enhancements:
    // - Additional methods from LoadBalancingStrategy interface
    // - Strategy-specific server metrics
}

