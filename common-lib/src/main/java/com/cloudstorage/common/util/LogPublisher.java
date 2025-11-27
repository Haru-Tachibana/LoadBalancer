package com.cloudstorage.common.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.paho.client.mqttv3.*;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

public class LogPublisher {
    
    private final String containerName;
    private final String mqttBroker;
    private MqttClient mqttClient;
    private final ObjectMapper objectMapper;
    private final BlockingQueue<String> logQueue;
    private final Thread publisherThread;
    private volatile boolean running;
    
    public enum Level {
        DEBUG, INFO, WARN, ERROR, FATAL
    }
    
    public LogPublisher(String containerName, String mqttBroker) {
        this.containerName = containerName;
        this.mqttBroker = mqttBroker;
        this.objectMapper = new ObjectMapper();
        this.logQueue = new LinkedBlockingQueue<>(10000);
        this.running = true;
        
        this.publisherThread = new Thread(this::publishLoop, "LogPublisher-" + containerName);
        this.publisherThread.setDaemon(true);
        this.publisherThread.start();
        
        connectMQTT();
    }
    
    private void connectMQTT() {
        try {
            String clientId = "log-publisher-" + containerName + "-" + System.currentTimeMillis();
            mqttClient = new MqttClient(mqttBroker, clientId);
            
            MqttConnectOptions options = new MqttConnectOptions();
            options.setCleanSession(true);
            options.setAutomaticReconnect(true);
            options.setConnectionTimeout(10);
            
            mqttClient.connect(options);
            System.out.println("LogPublisher connected to MQTT: " + mqttBroker);
        } catch (MqttException e) {
            System.err.println("Failed to connect to MQTT broker: " + e.getMessage());
        }
    }
    
    private void publishLoop() {
        while (running) {
            try {
                String json = logQueue.take();
                if (mqttClient != null && mqttClient.isConnected()) {
                    String topic = "logs/" + containerName;
                    MqttMessage message = new MqttMessage(json.getBytes());
                    message.setQos(1);
                    mqttClient.publish(topic, message);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                System.err.println("Error publishing log: " + e.getMessage());
            }
        }
    }
    
    public void info(String msg) {
        log(Level.INFO, msg, null);
    }
    
    public void info(String msg, Map<String, Object> metadata) {
        log(Level.INFO, msg, metadata);
    }
    
    public void error(String msg) {
        log(Level.ERROR, msg, null);
    }
    
    public void error(String msg, Throwable t) {
        Map<String, Object> meta = new HashMap<>();
        meta.put("exception", t.getClass().getName());
        meta.put("message", t.getMessage());
        log(Level.ERROR, msg, meta);
    }
    
    private void log(Level level, String msg, Map<String, Object> metadata) {
        try {
            Map<String, Object> logEntry = new HashMap<>();
            logEntry.put("timestamp", System.currentTimeMillis());
            logEntry.put("level", level.name());
            logEntry.put("message", msg);
            logEntry.put("thread", Thread.currentThread().getName());
            if (metadata != null) {
                logEntry.put("metadata", metadata);
            }
            
            String json = objectMapper.writeValueAsString(logEntry);
            logQueue.offer(json);
        } catch (Exception e) {
            System.err.println("Error creating log entry: " + e.getMessage());
        }
    }
    
    public void shutdown() {
        running = false;
        publisherThread.interrupt();
        try {
            if (mqttClient != null && mqttClient.isConnected()) {
                mqttClient.disconnect();
                mqttClient.close();
            }
        } catch (Exception e) {
            System.err.println("Error during LogPublisher shutdown: " + e.getMessage());
        }
    }
}