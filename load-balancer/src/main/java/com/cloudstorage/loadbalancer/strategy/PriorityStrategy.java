/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.loadbalancer.strategy;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.PriorityBlockingQueue;

/**
 * Priority-based load balancing strategy.
 * Routes high-priority requests first, with aging to prevent starvation.
 */
public class PriorityStrategy implements LoadBalancingStrategy {
    
    public enum Priority {
        HIGH(3),
        MEDIUM(2),
        LOW(1);
        
        private final int value;
        
        Priority(int value) {
            this.value = value;
        }
        
        public int getValue() {
            return value;
        }
    }
    
    private static class PrioritizedRequest {
        private final String server;
        private final Priority priority;
        private final long timestamp;
        private final int age;
        
        public PrioritizedRequest(String server, Priority priority, long timestamp, int age) {
            this.server = server;
            this.priority = priority;
            this.timestamp = timestamp;
            this.age = age;
        }
        
        public String getServer() { return server; }
        public Priority getPriority() { return priority; }
        public long getTimestamp() { return timestamp; }
        public int getAge() { return age; }
        
        // Calculate effective priority (priority + age)
        public int getEffectivePriority() {
            return priority.getValue() + age;
        }
    }
    
    private final Map<String, Queue<PrioritizedRequest>> serverQueues = new ConcurrentHashMap<>();
    
    @Override
    public String selectServer(List<String> servers) {
        if (servers == null || servers.isEmpty()) {
            throw new IllegalStateException("No servers available");
        }
        
        ageRequests();
        
        String selectedServer = servers.get(0);
        int maxPriority = Integer.MIN_VALUE;
        
        for (String server : servers) {
            Queue<PrioritizedRequest> queue = serverQueues.get(server);
            if (queue != null && !queue.isEmpty()) {
                PrioritizedRequest request = queue.peek();
                int effectivePriority = request.getEffectivePriority();
                if (effectivePriority > maxPriority) {
                    maxPriority = effectivePriority;
                    selectedServer = server;
                }
            }
        }
        
        return selectedServer;
    }
    

    // Age all pending requests to prevent starvation.
    private void ageRequests() {
        for (Map.Entry<String, Queue<PrioritizedRequest>> entry : serverQueues.entrySet()) {
            Queue<PrioritizedRequest> queue = entry.getValue();
            
            List<PrioritizedRequest> agedRequests = new ArrayList<>();
            while (!queue.isEmpty()) {
                PrioritizedRequest req = queue.poll();
                int newAge = req.getAge() + 1;
                agedRequests.add(new PrioritizedRequest(
                    req.getServer(),
                    req.getPriority(),
                    req.getTimestamp(),
                    newAge
                ));
            }
            
            for (PrioritizedRequest req : agedRequests) {
                queue.offer(req);
            }
        }
    }

    public void addRequest(String server, Priority priority) {
        serverQueues.computeIfAbsent(server, k -> new PriorityBlockingQueue<>())
            .offer(new PrioritizedRequest(server, priority, System.currentTimeMillis(), 0));
    }
    

    public void removeRequest(String server) {
        Queue<PrioritizedRequest> queue = serverQueues.get(server);
        if (queue != null && !queue.isEmpty()) {
            queue.poll();
        }
    }
}
