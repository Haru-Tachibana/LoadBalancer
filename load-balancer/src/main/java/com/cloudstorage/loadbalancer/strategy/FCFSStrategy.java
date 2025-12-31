package com.cloudstorage.loadbalancer.strategy;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * First-Come First-Served (FCFS) load balancing strategy.
 * Processes requests in the exact order they arrive.
 * 
 * Implementation:
 * - Thread-safe queues for each server
 * - Strict FIFO ordering
 * - Fair scheduling - no request starvation
 * 
 * Use case:
 * - When fairness is critical
 * - When all requests have equal priority
 * - For predictable request handling order
 */
public class FCFSStrategy implements LoadBalancingStrategy {
    
    // Track pending requests per server using FIFO queues
    private final Map<String, Queue<Long>> serverQueues = new ConcurrentHashMap<>();
    private final Map<String, Long> requestCounter = new ConcurrentHashMap<>();
    
    @Override
    public String selectServer(List<String> servers) {
        if (servers == null || servers.isEmpty()) {
            throw new IllegalStateException("No servers available");
        }
        
        // Select server with the fewest pending requests
        // If tied, select server with oldest request
        String selectedServer = servers.get(0);
        int minQueueSize = getQueueSize(selectedServer);
        long oldestTimestamp = getOldestTimestamp(selectedServer);
        
        for (String server : servers) {
            int queueSize = getQueueSize(server);
            long timestamp = getOldestTimestamp(server);
            
            // Prefer server with fewer pending requests
            if (queueSize < minQueueSize) {
                minQueueSize = queueSize;
                oldestTimestamp = timestamp;
                selectedServer = server;
            } 
            // If same queue size, prefer server with oldest waiting request
            else if (queueSize == minQueueSize && timestamp < oldestTimestamp) {
                oldestTimestamp = timestamp;
                selectedServer = server;
            }
        }
        
        return selectedServer;
    }
    
    /**
     * Get queue size for a server.
     */
    private int getQueueSize(String server) {
        Queue<Long> queue = serverQueues.get(server);
        return queue != null ? queue.size() : 0;
    }
    
    /**
     * Get timestamp of oldest request in server's queue.
     */
    private long getOldestTimestamp(String server) {
        Queue<Long> queue = serverQueues.get(server);
        if (queue == null || queue.isEmpty()) {
            return Long.MAX_VALUE; // No requests - treat as newest
        }
        Long timestamp = queue.peek();
        return timestamp != null ? timestamp : Long.MAX_VALUE;
    }
    
    /**
     * Add a request to server's FIFO queue.
     * Called when a request is routed to a server.
     * 
     * @param server Server endpoint
     * @return Request ID (for tracking)
     */
    public long addRequest(String server) {
        long requestId = requestCounter.merge(server, 0L, (old, val) -> old + 1);
        long timestamp = System.currentTimeMillis();
        
        serverQueues.computeIfAbsent(server, k -> new ConcurrentLinkedQueue<>())
            .offer(timestamp);
        
        return requestId;
    }
    
    /**
     * Remove a request from server's queue when completed.
     * Maintains FIFO order - always removes the oldest request.
     * 
     * @param server Server endpoint
     */
    public void removeRequest(String server) {
        Queue<Long> queue = serverQueues.get(server);
        if (queue != null && !queue.isEmpty()) {
            queue.poll(); // Remove oldest (first) request
        }
    }
    
    /**
     * Get number of pending requests for a server.
     */
    public int getPendingRequests(String server) {
        return getQueueSize(server);
    }
    
    /**
     * Get all server queue sizes for monitoring.
     */
    public Map<String, Integer> getAllQueueSizes() {
        Map<String, Integer> sizes = new HashMap<>();
        for (Map.Entry<String, Queue<Long>> entry : serverQueues.entrySet()) {
            sizes.put(entry.getKey(), entry.getValue().size());
        }
        return sizes;
    }
    
    /**
     * Clear all queues (for testing or reset).
     */
    public void reset() {
        serverQueues.clear();
        requestCounter.clear();
    }
}