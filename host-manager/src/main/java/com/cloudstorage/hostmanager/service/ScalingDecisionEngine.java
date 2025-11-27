package com.cloudstorage.hostmanager.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Engine for making scaling decisions based on load metrics.
 */
public class ScalingDecisionEngine {
    
    // Scaling thresholds
    private static final double HIGH_LOAD_THRESHOLD = 80.0; // 80% CPU or memory
    private static final double LOW_LOAD_THRESHOLD = 20.0; // 20% CPU or memory
    private static final long HIGH_LATENCY_THRESHOLD = 1000; // 1 second
    private static final double HIGH_REQUEST_RATE_THRESHOLD = 100.0; // requests per second
    
    // Track metrics per server
    private final Map<String, LoadMetricsParser.LoadMetrics> serverMetrics = new ConcurrentHashMap<>();
    
    /**
     * Update metrics for a server and determine if scaling is needed.
     * 
     * @param metrics Load metrics
     * @return ScalingDecision
     */
    public ScalingDecision evaluateScaling(LoadMetricsParser.LoadMetrics metrics) {
        if (metrics == null || metrics.getServer() == null) {
            return new ScalingDecision(ScalingAction.NONE, 0, "Invalid metrics");
        }
        
        String server = metrics.getServer();
        serverMetrics.put(server, metrics);
        
        // Check if we need to scale up
        if (shouldScaleUp(metrics)) {
            return new ScalingDecision(ScalingAction.SCALE_UP, 1, 
                "High load detected: CPU=" + metrics.getCpu() + 
                "%, Memory=" + metrics.getMemory() + "%");
        }
        
        // Check if we need to scale down
        if (shouldScaleDown(metrics)) {
            return new ScalingDecision(ScalingAction.SCALE_DOWN, 1,
                "Low load detected: CPU=" + metrics.getCpu() + 
                "%, Memory=" + metrics.getMemory() + "%");
        }
        
        return new ScalingDecision(ScalingAction.NONE, 0, "Load is within normal range");
    }
    
    /**
     * Check if we should scale up.
     */
    private boolean shouldScaleUp(LoadMetricsParser.LoadMetrics metrics) {
        // Scale up if CPU or memory is high
        if (metrics.getCpu() != null && metrics.getCpu() > HIGH_LOAD_THRESHOLD) {
            return true;
        }
        if (metrics.getMemory() != null && metrics.getMemory() > HIGH_LOAD_THRESHOLD) {
            return true;
        }
        
        // Scale up if latency is high
        if (metrics.getLatency() != null && metrics.getLatency() > HIGH_LATENCY_THRESHOLD) {
            return true;
        }
        
        // Scale up if request rate is very high
        if (metrics.getRequestRate() != null && metrics.getRequestRate() > HIGH_REQUEST_RATE_THRESHOLD) {
            return true;
        }
        
        return false;
    }
    
    /**
     * Check if we should scale down.
     */
    private boolean shouldScaleDown(LoadMetricsParser.LoadMetrics metrics) {
        // Only scale down if both CPU and memory are low
        if (metrics.getCpu() != null && metrics.getMemory() != null) {
            return metrics.getCpu() < LOW_LOAD_THRESHOLD && 
                   metrics.getMemory() < LOW_LOAD_THRESHOLD;
        }
        return false;
    }
    
    /**
     * Get average load across all servers.
     */
    public double getAverageLoad() {
        if (serverMetrics.isEmpty()) {
            return 0.0;
        }
        
        double totalLoad = 0.0;
        int count = 0;
        
        for (LoadMetricsParser.LoadMetrics metrics : serverMetrics.values()) {
            if (metrics.getCpu() != null) {
                totalLoad += metrics.getCpu();
                count++;
            }
        }
        
        return count > 0 ? totalLoad / count : 0.0;
    }
    
    /**
     * Scaling decision result.
     */
    public static class ScalingDecision {
        private final ScalingAction action;
        private final int count;
        private final String reason;
        
        public ScalingDecision(ScalingAction action, int count, String reason) {
            this.action = action;
            this.count = count;
            this.reason = reason;
        }
        
        public ScalingAction getAction() { return action; }
        public int getCount() { return count; }
        public String getReason() { return reason; }
    }
    
    /**
     * Scaling action enum.
     */
    public enum ScalingAction {
        SCALE_UP,
        SCALE_DOWN,
        NONE
    }
}