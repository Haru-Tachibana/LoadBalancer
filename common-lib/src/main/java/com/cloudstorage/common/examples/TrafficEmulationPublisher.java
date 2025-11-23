/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.examples;

import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.util.*;
import java.util.concurrent.*;

/**
 * Traffic Emulation Publisher - Exercise 11
 * 
 * This class implements a task processing system where tasks are added to a queue,
 * processed using available resources, and their progress is published via MQTT.
 * 
 * Based on Lab 5 Exercise 11 specifications:
 * - Publishes to topic: traffic/progress
 * - Broker: tcp://mqtt-broker:1883 or tcp://ntu-vm-soft40051:1883
 * - Client ID: TrafficEmulatorPublisher
 */
public class TrafficEmulationPublisher {
    
    // Queues for task management
    private final Queue<Task> waitingQueue;
    private final Queue<Task> processingQueue;
    private final Queue<Task> readyQueue;
    
    // Resources that simulate available processing units
    private final List<Long> resources; // Time until resource becomes available
    
    // Random number generator for task delays
    private final Random random;
    
    // Completed tasks tracking
    private final List<TaskCompletion> completedTasks;
    
    // MQTT client for publishing progress
    private MqttClient mqttClient;
    
    // MQTT configuration
    private static final String MQTT_BROKER = "tcp://mqtt-broker:1883";
    private static final String MQTT_CLIENT_ID = "TrafficEmulatorPublisher";
    private static final String MQTT_TOPIC = "traffic/progress";
    
    /**
     * Task representation
     */
    public static class Task {
        private final String name;
        private final long delay; // Processing time in milliseconds
        private long startTime;
        private long endTime;
        
        public Task(String name, long delay) {
            this.name = name;
            this.delay = delay;
        }
        
        public String getName() { return name; }
        public long getDelay() { return delay; }
        public long getStartTime() { return startTime; }
        public void setStartTime(long startTime) { this.startTime = startTime; }
        public long getEndTime() { return endTime; }
        public void setEndTime(long endTime) { this.endTime = endTime; }
    }
    
    /**
     * Task completion record
     */
    public static class TaskCompletion {
        private final String taskName;
        private final long processingTime;
        
        public TaskCompletion(String taskName, long processingTime) {
            this.taskName = taskName;
            this.processingTime = processingTime;
        }
        
        public String getTaskName() { return taskName; }
        public long getProcessingTime() { return processingTime; }
    }
    
    /**
     * Constructor
     * 
     * @param resourceCount Number of available resources
     * @param broker MQTT broker URL
     * @param clientId MQTT client ID
     */
    public TrafficEmulationPublisher(int resourceCount, String broker, String clientId) {
        this.waitingQueue = new ConcurrentLinkedQueue<>();
        this.processingQueue = new ConcurrentLinkedQueue<>();
        this.readyQueue = new ConcurrentLinkedQueue<>();
        this.resources = new ArrayList<>(Collections.nCopies(resourceCount, 0L));
        this.random = new Random();
        this.completedTasks = new ArrayList<>();
        
        // Initialize MQTT client
        try {
            String brokerUrl = broker != null ? broker : MQTT_BROKER;
            mqttClient = new MqttClient(brokerUrl, clientId != null ? clientId : MQTT_CLIENT_ID, 
                    new MemoryPersistence());
            MqttConnectOptions options = new MqttConnectOptions();
            options.setCleanSession(true);
            options.setAutomaticReconnect(true);
            
            mqttClient.connect(options);
            System.out.println("TrafficEmulationPublisher connected to MQTT broker: " + brokerUrl);
        } catch (MqttException e) {
            System.err.println("Failed to connect to MQTT broker: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Add a task to the waiting queue
     * 
     * @param taskName Name of the task
     * @param delayStart Minimum delay in milliseconds
     * @param delayEnd Maximum delay range in milliseconds
     */
    public void addTask(String taskName, int delayStart, int delayEnd) {
        // Generate random delay: delayStart + random(0 to delayEnd)
        int delay = delayStart + random.nextInt(delayEnd);
        Task task = new Task(taskName, delay);
        waitingQueue.offer(task);
        publishProgress("Task added to waiting queue: " + taskName + " (delay: " + delay + "ms)");
    }
    
    /**
     * Process tasks - moves tasks from waiting to processing, then to ready
     */
    public void processTasks() {
        long currentTime = System.currentTimeMillis();
        
        // Check for free resources and assign tasks from waiting queue
        for (int i = 0; i < resources.size(); i++) {
            if (resources.get(i) <= currentTime && !waitingQueue.isEmpty()) {
                Task task = waitingQueue.poll();
                if (task != null) {
                    task.setStartTime(currentTime);
                    resources.set(i, currentTime + task.getDelay());
                    processingQueue.offer(task);
                    publishProgress("Processing task: " + task.getName());
                }
            }
        }
        
        // Check for completed tasks in processing queue
        Iterator<Task> iterator = processingQueue.iterator();
        while (iterator.hasNext()) {
            Task task = iterator.next();
            long taskEndTime = task.getStartTime() + task.getDelay();
            
            if (taskEndTime <= currentTime) {
                // Task is complete
                task.setEndTime(currentTime);
                iterator.remove();
                readyQueue.offer(task);
                
                // Record completion
                long processingTime = task.getEndTime() - task.getStartTime();
                completedTasks.add(new TaskCompletion(task.getName(), processingTime));
                
                publishProgress("Task moved to ready: " + task.getName() + " (processing time: " + processingTime + "ms)");
            }
        }
    }
    
    /**
     * Publish progress message to MQTT
     * 
     * @param message Progress message
     */
    private void publishProgress(String message) {
        if (mqttClient != null && mqttClient.isConnected()) {
            try {
                MqttMessage mqttMessage = new MqttMessage(message.getBytes());
                mqttMessage.setQos(1); // At least once delivery
                mqttClient.publish(MQTT_TOPIC, mqttMessage);
                System.out.println("Published: " + message);
            } catch (MqttException e) {
                System.err.println("Failed to publish MQTT message: " + e.getMessage());
            }
        }
    }
    
    /**
     * Check if all tasks are ready
     * 
     * @return true if all tasks are in ready queue
     */
    public boolean allTasksReady() {
        return waitingQueue.isEmpty() && processingQueue.isEmpty();
    }
    
    /**
     * Get number of tasks in ready queue
     */
    public int getReadyTaskCount() {
        return readyQueue.size();
    }
    
    /**
     * Disconnect from MQTT broker
     */
    public void disconnect() {
        if (mqttClient != null && mqttClient.isConnected()) {
            try {
                mqttClient.disconnect();
                System.out.println("TrafficEmulationPublisher disconnected from MQTT broker");
            } catch (MqttException e) {
                System.err.println("Failed to disconnect from MQTT broker: " + e.getMessage());
            }
        }
    }
    
    /**
     * Main method for testing
     */
    public static void main(String[] args) {
        // Create TrafficEmulator with 4 resources
        String broker = System.getenv().getOrDefault("MQTT_BROKER", "tcp://mqtt-broker:1883");
        TrafficEmulationPublisher emulator = new TrafficEmulationPublisher(4, broker, "TrafficEmulatorPublisher");
        
        // Add 40 tasks with random delays between 6 and 9 seconds (6000-9000ms)
        System.out.println("Adding 40 tasks...");
        for (int i = 1; i <= 40; i++) {
            emulator.addTask("Task " + i, 6000, 3000); // 6000 + random(0-3000) = 6000-9000ms
        }
        
        // Process tasks every 5 seconds
        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);
        scheduler.scheduleAtFixedRate(() -> {
            emulator.processTasks();
            
            if (emulator.allTasksReady()) {
                System.out.println("All tasks are ready! Total ready: " + emulator.getReadyTaskCount());
                scheduler.shutdown();
                emulator.disconnect();
                System.exit(0);
            }
        }, 0, 5, TimeUnit.SECONDS);
        
        // Keep main thread alive
        try {
            Thread.sleep(Long.MAX_VALUE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
