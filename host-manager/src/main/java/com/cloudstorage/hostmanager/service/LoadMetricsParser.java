package com.cloudstorage.hostmanager.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Parser for load metrics from MQTT messages.
 */
public class LoadMetricsParser {
    
    private final ObjectMapper objectMapper;
    
    public LoadMetricsParser() {
        this.objectMapper = new ObjectMapper();
    }
    
    /**
     * Parse load metrics from JSON string.
     * 
     * @param json JSON string
     * @return LoadMetrics object
     */
    public LoadMetrics parse(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            LoadMetrics metrics = new LoadMetrics();
            
            if (node.has("server")) {
                metrics.setServer(node.get("server").asText());
            }
            if (node.has("latency")) {
                metrics.setLatency(node.get("latency").asLong());
            }
            if (node.has("method")) {
                metrics.setMethod(node.get("method").asText());
            }
            if (node.has("cpu")) {
                metrics.setCpu(node.get("cpu").asDouble());
            }
            if (node.has("memory")) {
                metrics.setMemory(node.get("memory").asDouble());
            }
            if (node.has("requestRate")) {
                metrics.setRequestRate(node.get("requestRate").asDouble());
            }
            
            return metrics;
        } catch (Exception e) {
            System.err.println("Failed to parse load metrics: " + e.getMessage());
            return null;
        }
    }
    
    /**
     * Load metrics data class.
     */
    public static class LoadMetrics {
        private String server;
        private Long latency;
        private String method;
        private Double cpu;
        private Double memory;
        private Double requestRate;
        
        public String getServer() { return server; }
        public void setServer(String server) { this.server = server; }
        
        public Long getLatency() { return latency; }
        public void setLatency(Long latency) { this.latency = latency; }
        
        public String getMethod() { return method; }
        public void setMethod(String method) { this.method = method; }
        
        public Double getCpu() { return cpu; }
        public void setCpu(Double cpu) { this.cpu = cpu; }
        
        public Double getMemory() { return memory; }
        public void setMemory(Double memory) { this.memory = memory; }
        
        public Double getRequestRate() { return requestRate; }
        public void setRequestRate(Double requestRate) { this.requestRate = requestRate; }
    }
}