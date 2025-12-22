/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.loadbalancer.health;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Service for monitoring server health.
 */
public class HealthCheckService {
    
    private final OkHttpClient httpClient;
    private final Map<String, ServerHealth> serverHealthMap;
    private final ScheduledExecutorService scheduler;
    private static final long HEALTH_CHECK_INTERVAL = 10; // seconds
    private static final int HEALTH_CHECK_TIMEOUT = 5; // seconds
    
    public HealthCheckService() {
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(HEALTH_CHECK_TIMEOUT, TimeUnit.SECONDS)
                .readTimeout(HEALTH_CHECK_TIMEOUT, TimeUnit.SECONDS)
                .build();
        this.serverHealthMap = new ConcurrentHashMap<>();
        this.scheduler = Executors.newScheduledThreadPool(2);
    }
    
    /**
     * Start health checking for a list of servers.
     */
    public void startHealthChecking(List<String> servers) {
        // Initialize health status for all servers
        for (String server : servers) {
            serverHealthMap.put(server, new ServerHealth(server, true, System.currentTimeMillis()));
        }
        
        // Schedule periodic health checks
        scheduler.scheduleAtFixedRate(() -> {
            checkAllServers(servers);
        }, 0, HEALTH_CHECK_INTERVAL, TimeUnit.SECONDS);
    }
    
    /**
     * Check health of all servers.
     */
    private void checkAllServers(List<String> servers) {
        for (String server : servers) {
            boolean healthy = checkServerHealth(server);
            ServerHealth health = serverHealthMap.get(server);
            if (health != null) {
                health.setHealthy(healthy);
                health.setLastChecked(System.currentTimeMillis());
            } else {
                serverHealthMap.put(server, new ServerHealth(server, healthy, System.currentTimeMillis()));
            }
        }
    }
    
    /**
     * Check health of a single server.
     */
    private boolean checkServerHealth(String serverUrl) {
        try {
            String healthUrl = serverUrl + "/health";
            Request request = new Request.Builder()
                    .url(healthUrl)
                    .get()
                    .build();
            
            try (Response response = httpClient.newCall(request).execute()) {
                return response.isSuccessful();
            }
        } catch (IOException e) {
            return false;
        }
    }
    
    /**
     * Get list of healthy servers.
     */
    public List<String> getHealthyServers(List<String> allServers) {
        List<String> healthyServers = new ArrayList<>();
        for (String server : allServers) {
            ServerHealth health = serverHealthMap.get(server);
            if (health != null && health.isHealthy()) {
                healthyServers.add(server);
            }
        }
        return healthyServers;
    }
    
    /**
     * Check if a server is healthy.
     */
    public boolean isHealthy(String server) {
        ServerHealth health = serverHealthMap.get(server);
        return health != null && health.isHealthy();
    }
    
    /**
     * Get health status of all servers.
     */
    public Map<String, Boolean> getAllServerHealth() {
        Map<String, Boolean> healthStatus = new HashMap<>();
        for (Map.Entry<String, ServerHealth> entry : serverHealthMap.entrySet()) {
            healthStatus.put(entry.getKey(), entry.getValue().isHealthy());
        }
        return healthStatus;
    }
    
    /**
     * Stop health checking.
     */
    public void stop() {
        scheduler.shutdown();
    }
    
    /**
     * Server health information.
     */
    private static class ServerHealth {
        private final String serverUrl;
        private boolean healthy;
        private long lastChecked;
        
        public ServerHealth(String serverUrl, boolean healthy, long lastChecked) {
            this.serverUrl = serverUrl;
            this.healthy = healthy;
            this.lastChecked = lastChecked;
        }
        
        @SuppressWarnings("unused")
        public String getServerUrl() { return serverUrl; }
        
        public boolean isHealthy() { return healthy; }
        public void setHealthy(boolean healthy) { this.healthy = healthy; }
        
        @SuppressWarnings("unused")
        public long getLastChecked() { return lastChecked; }
        
        public void setLastChecked(long lastChecked) { this.lastChecked = lastChecked; }
    }
}