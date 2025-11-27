package com.cloudstorage.logaggregator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.paho.client.mqttv3.*;
import spark.Spark;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.*;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Centralized Log Aggregator Service
 * 
 * Architecture:
 * - MQTT Subscriber: Receives logs from all containers via topic "logs/#"
 * - SQLite Database: Stores all logs persistently
 * - File System: Organizes logs by container in containerName/logs/
 * - HTTP API: Allows multiple terminals/clients to query and stream logs
 * - WebSocket: Real-time log streaming to connected clients
 * 
 * Benefits:
 * 1. Single source of truth for all logs
 * 2. Historical analysis and debugging
 * 3. Cross-service correlation
 * 4. Multiple simultaneous viewers
 * 5. Persistent audit trail
 * 6. Performance metrics and alerting
 */
public class LogAggregatorService {
    
    private static final String MQTT_BROKER = System.getenv().getOrDefault("MQTT_BROKER", "tcp://mqtt-broker:1883");
    private static final String LOGS_BASE_DIR = System.getenv().getOrDefault("LOGS_DIR", "/var/logs/cloud-storage");
    private static final String DB_PATH = LOGS_BASE_DIR + "/logs.db";
    private static final int HTTP_PORT = 9090;
    
    private MqttClient mqttClient;
    private Connection dbConnection;
    private ObjectMapper objectMapper;
    private Queue<LogEntry> recentLogs; // For WebSocket streaming
    
    public static void main(String[] args) {
        LogAggregatorService service = new LogAggregatorService();
        service.start();
    }
    
    public void start() {
        System.out.println("Starting Log Aggregator Service...");
        objectMapper = new ObjectMapper();
        recentLogs = new ConcurrentLinkedQueue<>();
        
        try {
            initializeStorage();
            connectMQTT();
            startHTTPServer();
            
            System.out.println("Log Aggregator Service started successfully");
            System.out.println("HTTP API: http://localhost:" + HTTP_PORT);
            System.out.println("MQTT Topic: logs/#");
            System.out.println("Database: " + DB_PATH);
            System.out.println("Logs Directory: " + LOGS_BASE_DIR);
            
        } catch (Exception e) {
            System.err.println("Failed to start Log Aggregator Service: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
    
    /**
     * Initialize SQLite database and file system structure
     */
    private void initializeStorage() throws SQLException, IOException {
        // Create logs directory
        Files.createDirectories(Paths.get(LOGS_BASE_DIR));
        
        // Initialize SQLite database
        dbConnection = DriverManager.getConnection("jdbc:sqlite:" + DB_PATH);
        
        // Create logs table
        String createTableSQL = """
            CREATE TABLE IF NOT EXISTS logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                container_name TEXT NOT NULL,
                log_level TEXT NOT NULL,
                message TEXT NOT NULL,
                thread TEXT,
                class_name TEXT,
                method_name TEXT,
                metadata TEXT
            )
            """;
        
        // Create indexes separately (SQLite syntax)
        String[] createIndexSQL = {
            "CREATE INDEX IF NOT EXISTS idx_timestamp ON logs (timestamp)",
            "CREATE INDEX IF NOT EXISTS idx_container ON logs (container_name)",
            "CREATE INDEX IF NOT EXISTS idx_level ON logs (log_level)"
        };
        
        try (Statement stmt = dbConnection.createStatement()) {
            stmt.execute(createTableSQL);
            for (String indexSQL : createIndexSQL) {
                stmt.execute(indexSQL);
            }
        }
        
        System.out.println("Storage initialized: " + DB_PATH);
    }
    
    /**
     * Connect to MQTT broker and subscribe to all log topics
     */
    private void connectMQTT() throws MqttException {
        String clientId = "log-aggregator-" + System.currentTimeMillis();
        mqttClient = new MqttClient(MQTT_BROKER, clientId);
        
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setAutomaticReconnect(true);
        options.setConnectionTimeout(10);
        
        mqttClient.setCallback(new MqttCallback() {
            @Override
            public void connectionLost(Throwable cause) {
                System.err.println("MQTT connection lost: " + cause.getMessage());
            }
            
            @Override
            public void messageArrived(String topic, MqttMessage message) {
                try {
                    handleLogMessage(topic, new String(message.getPayload()));
                } catch (Exception e) {
                    System.err.println("Error processing log message: " + e.getMessage());
                }
            }
            
            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {
                // Not used for subscriber
            }
        });
        
        mqttClient.connect(options);
        
        // Subscribe to all log topics: logs/container-name
        mqttClient.subscribe("logs/#", 1);
        
        System.out.println("Connected to MQTT broker: " + MQTT_BROKER);
    }
    
    /**
     * Handle incoming log message from MQTT
     */
    private void handleLogMessage(String topic, String payload) {
        try {
            // Extract container name from topic: logs/container-name
            String containerName = topic.substring("logs/".length());
            
            // Parse log entry
            Map<String, Object> logData = objectMapper.readValue(payload, Map.class);
            
            LogEntry entry = new LogEntry(
                System.currentTimeMillis(),
                containerName,
                (String) logData.getOrDefault("level", "INFO"),
                (String) logData.get("message"),
                (String) logData.get("thread"),
                (String) logData.get("class"),
                (String) logData.get("method"),
                objectMapper.writeValueAsString(logData.getOrDefault("metadata", Map.of()))
            );
            
            // Store in database
            storeLogEntry(entry);
            
            // Write to container-specific log file
            writeToLogFile(entry);
            
            // Add to recent logs for streaming
            recentLogs.offer(entry);
            if (recentLogs.size() > 1000) {
                recentLogs.poll(); // Keep only last 1000 logs in memory
            }
            
        } catch (Exception e) {
            System.err.println("Error handling log message: " + e.getMessage());
        }
    }
    
    /**
     * Store log entry in SQLite database
     */
    private void storeLogEntry(LogEntry entry) throws SQLException {
        String sql = """
            INSERT INTO logs (timestamp, container_name, log_level, message, thread, class_name, method_name, metadata)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;
        
        try (PreparedStatement pstmt = dbConnection.prepareStatement(sql)) {
            pstmt.setLong(1, entry.timestamp);
            pstmt.setString(2, entry.containerName);
            pstmt.setString(3, entry.logLevel);
            pstmt.setString(4, entry.message);
            pstmt.setString(5, entry.thread);
            pstmt.setString(6, entry.className);
            pstmt.setString(7, entry.methodName);
            pstmt.setString(8, entry.metadata);
            pstmt.executeUpdate();
        }
    }
    
    /**
     * Write log entry to container-specific log file
     */
    private void writeToLogFile(LogEntry entry) throws IOException {
        Path containerLogDir = Paths.get(LOGS_BASE_DIR, entry.containerName, "logs");
        Files.createDirectories(containerLogDir);
        
        // Daily log files: YYYY-MM-DD.log
        LocalDateTime dateTime = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(entry.timestamp),
            ZoneId.systemDefault()
        );
        String dateStr = dateTime.format(DateTimeFormatter.ISO_LOCAL_DATE);
        Path logFile = containerLogDir.resolve(dateStr + ".log");
        
        // Format log entry
        String logLine = String.format("[%s] [%s] [%s] %s%n",
            dateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
            entry.logLevel,
            entry.thread != null ? entry.thread : "main",
            entry.message
        );
        
        // Append to log file
        try (FileWriter writer = new FileWriter(logFile.toFile(), true)) {
            writer.write(logLine);
        }
    }
    
    /**
     * Start HTTP API for log querying and streaming
     */
    private void startHTTPServer() {
        Spark.port(HTTP_PORT);
        
        // Health check
        Spark.get("/health", (req, res) -> {
            res.type("application/json");
            return "{\"status\":\"healthy\",\"service\":\"log-aggregator\"}";
        });
        
        // Query logs by container
        Spark.get("/logs/:container", (req, res) -> {
            String container = req.params("container");
            int limit = Integer.parseInt(req.queryParamOrDefault("limit", "100"));
            long since = Long.parseLong(req.queryParamOrDefault("since", "0"));
            
            List<LogEntry> logs = queryLogs(container, since, limit);
            
            res.type("application/json");
            return objectMapper.writeValueAsString(logs);
        });
        
        // Query all logs
        Spark.get("/logs", (req, res) -> {
            int limit = Integer.parseInt(req.queryParamOrDefault("limit", "100"));
            long since = Long.parseLong(req.queryParamOrDefault("since", "0"));
            String level = req.queryParams("level");
            
            List<LogEntry> logs = queryAllLogs(since, level, limit);
            
            res.type("application/json");
            return objectMapper.writeValueAsString(logs);
        });
        
        // Get recent logs (for streaming)
        Spark.get("/logs/recent", (req, res) -> {
            res.type("application/json");
            return objectMapper.writeValueAsString(new ArrayList<>(recentLogs));
        });
        
        // List all containers
        Spark.get("/containers", (req, res) -> {
            List<String> containers = listContainers();
            res.type("application/json");
            return objectMapper.writeValueAsString(containers);
        });
        
        System.out.println("HTTP API started on port " + HTTP_PORT);
    }
    
    /**
     * Query logs for a specific container
     */
    private List<LogEntry> queryLogs(String container, long since, int limit) throws SQLException {
        String sql = """
            SELECT * FROM logs
            WHERE container_name = ? AND timestamp > ?
            ORDER BY timestamp DESC
            LIMIT ?
            """;
        
        List<LogEntry> logs = new ArrayList<>();
        try (PreparedStatement pstmt = dbConnection.prepareStatement(sql)) {
            pstmt.setString(1, container);
            pstmt.setLong(2, since);
            pstmt.setInt(3, limit);
            
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    logs.add(new LogEntry(
                        rs.getLong("timestamp"),
                        rs.getString("container_name"),
                        rs.getString("log_level"),
                        rs.getString("message"),
                        rs.getString("thread"),
                        rs.getString("class_name"),
                        rs.getString("method_name"),
                        rs.getString("metadata")
                    ));
                }
            }
        }
        
        Collections.reverse(logs); // Return chronological order
        return logs;
    }
    
    /**
     * Query all logs with optional filtering
     */
    private List<LogEntry> queryAllLogs(long since, String level, int limit) throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT * FROM logs WHERE timestamp > ?");
        
        if (level != null && !level.isEmpty()) {
            sql.append(" AND log_level = ?");
        }
        
        sql.append(" ORDER BY timestamp DESC LIMIT ?");
        
        List<LogEntry> logs = new ArrayList<>();
        try (PreparedStatement pstmt = dbConnection.prepareStatement(sql.toString())) {
            int paramIndex = 1;
            pstmt.setLong(paramIndex++, since);
            
            if (level != null && !level.isEmpty()) {
                pstmt.setString(paramIndex++, level);
            }
            
            pstmt.setInt(paramIndex, limit);
            
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    logs.add(new LogEntry(
                        rs.getLong("timestamp"),
                        rs.getString("container_name"),
                        rs.getString("log_level"),
                        rs.getString("message"),
                        rs.getString("thread"),
                        rs.getString("class_name"),
                        rs.getString("method_name"),
                        rs.getString("metadata")
                    ));
                }
            }
        }
        
        Collections.reverse(logs);
        return logs;
    }
    
    /**
     * List all containers that have logs
     */
    private List<String> listContainers() throws SQLException {
        String sql = "SELECT DISTINCT container_name FROM logs ORDER BY container_name";
        List<String> containers = new ArrayList<>();
        
        try (Statement stmt = dbConnection.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                containers.add(rs.getString("container_name"));
            }
        }
        
        return containers;
    }
    
    /**
     * Log Entry data structure
     */
    static class LogEntry {
        public long timestamp;
        public String containerName;
        public String logLevel;
        public String message;
        public String thread;
        public String className;
        public String methodName;
        public String metadata;
        
        public LogEntry(long timestamp, String containerName, String logLevel, String message,
                       String thread, String className, String methodName, String metadata) {
            this.timestamp = timestamp;
            this.containerName = containerName;
            this.logLevel = logLevel;
            this.message = message;
            this.thread = thread;
            this.className = className;
            this.methodName = methodName;
            this.metadata = metadata;
        }
    }
}
