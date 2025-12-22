/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.loadbalancer.strategy;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shortest Job Next (SJN) load balancing strategy.
 * Routes requests to the server with the least pending work.
 */
public class SJNStrategy implements LoadBalancingStrategy {
    
    // Track pending job sizes per server
    private final Map<String, Long> pendingWork = new ConcurrentHashMap<>();
    
    @Override
    public String selectServer(List<String> servers) {
        if (servers == null || servers.isEmpty()) {
            throw new IllegalStateException("No servers available");
        }
        
        // Find server with minimum pending work
        String selectedServer = servers.get(0);
        long minPendingWork = getPendingWork(selectedServer);
        
        for (String server : servers) {
            long pending = getPendingWork(server);
            if (pending < minPendingWork) {
                minPendingWork = pending;
                selectedServer = server;
            }
        }
        
        return selectedServer;
    }
    
    /**
     * Get pending work for a server.
     */
    private long getPendingWork(String server) {
        return pendingWork.getOrDefault(server, 0L);
    }
    
    /**
     * Add pending work to a server (called when request is routed).
     * 
     * @param server Server endpoint
     * @param workSize Estimated work size (e.g., request size in bytes)
     */
    public void addPendingWork(String server, long workSize) {
        pendingWork.merge(server, workSize, Long::sum);
    }
    
    /**
     * Remove pending work from a server (called when request completes).
     * 
     * @param server Server endpoint
     * @param workSize Work size that was completed
     */
    public void removePendingWork(String server, long workSize) {
        pendingWork.computeIfPresent(server, (k, v) -> Math.max(0, v - workSize));
    }
    
    /**
     * Get pending work for all servers.
     */
    public Map<String, Long> getAllPendingWork() {
        return new ConcurrentHashMap<>(pendingWork);
    }
}