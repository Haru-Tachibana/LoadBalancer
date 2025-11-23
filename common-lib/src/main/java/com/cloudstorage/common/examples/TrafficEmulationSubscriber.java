/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.examples;

import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

/**
 * Traffic Emulation Subscriber - Exercise 11
 * 
 * This class subscribes to MQTT topic traffic/progress and receives
 * task progress updates from TrafficEmulationPublisher.
 * 
 * Based on Lab 5 Exercise 11 specifications:
 * - Subscribes to topic: traffic/progress
 * - Broker: tcp://mqtt-broker:1883 or tcp://ntu-vm-soft40051:1883
 * - Client ID: TrafficEmulatorSubscriber
 */
public class TrafficEmulationSubscriber implements MqttCallback {
    
    private static final String MQTT_BROKER = "tcp://mqtt-broker:1883";
    private static final String MQTT_CLIENT_ID = "TrafficEmulatorSubscriber";
    private static final String MQTT_TOPIC = "traffic/progress";
    
    private MqttClient mqttClient;
    
    /**
     * Constructor - initializes and connects to MQTT broker
     */
    public TrafficEmulationSubscriber() {
        try {
            String broker = System.getenv().getOrDefault("MQTT_BROKER", MQTT_BROKER);
            mqttClient = new MqttClient(broker, MQTT_CLIENT_ID, new MemoryPersistence());
            
            MqttConnectOptions options = new MqttConnectOptions();
            options.setCleanSession(true); // Get fresh messages, no retained messages
            options.setAutomaticReconnect(true);
            
            // Set callback to handle incoming messages
            mqttClient.setCallback(this);
            
            // Connect to the broker
            mqttClient.connect(options);
            System.out.println("TrafficEmulationSubscriber connected to broker: " + broker);
            
            // Subscribe to the topic
            mqttClient.subscribe(MQTT_TOPIC);
            System.out.println("Subscribed to topic: " + MQTT_TOPIC);
            System.out.println("Waiting for messages...");
            
        } catch (MqttException e) {
            System.err.println("Failed to connect to MQTT broker: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Called when connection to MQTT broker is lost
     */
    @Override
    public void connectionLost(Throwable cause) {
        System.out.println("Connection lost: " + cause.getMessage());
        System.out.println("Attempting to reconnect...");
        
        // Reconnection is handled by MqttConnectOptions.setAutomaticReconnect(true)
        // But we can also manually attempt reconnection
        try {
            if (mqttClient != null && !mqttClient.isConnected()) {
                mqttClient.reconnect();
                mqttClient.subscribe(MQTT_TOPIC);
                System.out.println("Reconnected and resubscribed to topic: " + MQTT_TOPIC);
            }
        } catch (MqttException e) {
            System.err.println("Reconnection failed: " + e.getMessage());
        }
    }
    
    /**
     * Called when a message arrives from the subscribed topic
     */
    @Override
    public void messageArrived(String topic, MqttMessage message) throws Exception {
        String payload = new String(message.getPayload());
        System.out.println("Message received on topic '" + topic + "': " + payload);
    }
    
    /**
     * Called when message delivery is complete (used by publisher, not subscriber)
     */
    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
        // Not used in subscriber, but required by MqttCallback interface
    }
    
    /**
     * Disconnect from MQTT broker
     */
    public void disconnect() {
        if (mqttClient != null && mqttClient.isConnected()) {
            try {
                mqttClient.disconnect();
                System.out.println("TrafficEmulationSubscriber disconnected from MQTT broker");
            } catch (MqttException e) {
                System.err.println("Failed to disconnect: " + e.getMessage());
            }
        }
    }
    
    /**
     * Main method for testing
     */
    public static void main(String[] args) {
        TrafficEmulationSubscriber subscriber = new TrafficEmulationSubscriber();
        
        // Keep the subscriber running to continuously listen for messages
        System.out.println("Subscriber is running. Press Ctrl+C to stop.");
        
        // Add shutdown hook to gracefully disconnect
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("\nShutting down subscriber...");
            subscriber.disconnect();
        }));
        
        // Keep main thread alive
        try {
            Thread.sleep(Long.MAX_VALUE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.out.println("Subscriber interrupted");
            subscriber.disconnect();
        }
    }
}
