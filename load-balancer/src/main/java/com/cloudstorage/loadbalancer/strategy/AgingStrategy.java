/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.loadbalancer.strategy;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Aging algorithm load balancing strategy.
 * Increases priority of requests as they age to prevent starvation.
 */
public class AgingStrategy implements LoadBalancingStrategy {
    
    private static class AgedRequest {
        private final String server;
        private int priority;
        private int age;
        
        public AgedRequest(String server, int priority) {
            this.server = server;
            this.priority = priority;
            this.age = 0;
        }
        
        @SuppressWarnings("unused")
        public String getServer() { return server; }
        
        @SuppressWarnings("unused")
        public int getPriority() { return priority; }
        
        @SuppressWarnings("unused")
        public void setPriority(int priority) { this.priority = priority; }
        
        @SuppressWarnings("unused")
        public long getTimestamp() { return System.currentTimeMillis(); }
        
        @SuppressWarnings("unused")
        public int getAge() { return age; }
        
        public void incrementAge() { this.age++; }
        
        public int getEffectivePriority() {
            return priority + age;
        }
    }
    
    private final Map<String, Queue<AgedRequest>> serverQueues = new ConcurrentHashMap<>();
    private static final long AGING_INTERVAL_MS = 1000; // Age every second
    private long lastAgingTime = System.currentTimeMillis();
    
    @Override
    public String selectServer(List<String> servers) {
        if (servers == null || servers.isEmpty()) {
            throw new IllegalStateException("No servers available");
        }
        
        ageRequests();
        
        // Find server with highest effective priority request
        String selectedServer = servers.get(0);
        int maxEffectivePriority = Integer.MIN_VALUE;
        
        for (String server : servers) {
            Queue<AgedRequest> queue = serverQueues.get(server);
            if (queue != null && !queue.isEmpty()) {
                AgedRequest request = queue.peek();
                int effectivePriority = request.getEffectivePriority();
                if (effectivePriority > maxEffectivePriority) {
                    maxEffectivePriority = effectivePriority;
                    selectedServer = server;
                }
            }
        }
        
        return selectedServer;
    }
    
    /**
     * Age all pending requests.
     */
    private void ageRequests() {
        long now = System.currentTimeMillis();
        if (now - lastAgingTime < AGING_INTERVAL_MS) {
            return; 
        }
        lastAgingTime = now;
        
        for (Queue<AgedRequest> queue : serverQueues.values()) {
            for (AgedRequest request : queue) {
                request.incrementAge();
            }
        }
    }
    
    /**
     * Add a request with priority.
     * 
     * @param server Server endpoint
     * @param priority Initial priority (1-10)
     */
    public void addRequest(String server, int priority) {
        serverQueues.computeIfAbsent(server, k -> new LinkedList<>())
            .offer(new AgedRequest(server, priority));
    }
    
    public void removeRequest(String server) {
        Queue<AgedRequest> queue = serverQueues.get(server);
        if (queue != null && !queue.isEmpty()) {
            queue.poll();
        }
    }
}
