/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Professional logging framework for the cloud storage system.
 * Provides structured logging with levels, context, and thread safety.
 * 
 * Log levels:
 * - TRACE: Detailed diagnostic information
 * - DEBUG: Diagnostic information for debugging
 * - INFO: General informational messages
 * - WARN: Warning messages for potential issues
 * - ERROR: Error messages for failures
 * - FATAL: Critical errors that may cause system shutdown
 */
public class Logger {
    
    public enum Level {
        TRACE(0),
        DEBUG(1),
        INFO(2),
        WARN(3),
        ERROR(4),
        FATAL(5);
        
        private final int value;
        
        Level(int value) {
            this.value = value;
        }
        
        public int getValue() {
            return value;
        }
    }
    
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final ConcurrentMap<String, Logger> loggers = new ConcurrentHashMap<>();
    private static Level globalLevel = Level.INFO;
    private static LoggingService loggingService;
    private static boolean mysqlLoggingEnabled = false;
    
    private final String name;
    private Level level;
    
    public static void enableMySQLLogging() {
        mysqlLoggingEnabled = true;
        if (loggingService == null) {
            loggingService = LoggingService.getInstance();
        }
    }
    

    public static void disableMySQLLogging() {
        mysqlLoggingEnabled = false;
    }
    
    private Logger(String name) {
        this.name = name;
        this.level = globalLevel;
    }
    
    public static Logger getLogger(Class<?> clazz) {
        return getLogger(clazz.getName());
    }
    
    public static Logger getLogger(String name) {
        return loggers.computeIfAbsent(name, Logger::new);
    }
    
    public static void setGlobalLevel(Level level) {
        globalLevel = level;
        loggers.values().forEach(logger -> logger.setLevel(level));
    }
    
    public void setLevel(Level level) {
        this.level = level;
    }
    
    public boolean isEnabled(Level level) {
        return level.getValue() >= this.level.getValue();
    }
   
    public void trace(String message) {
        log(Level.TRACE, message, null);
    }
    
    public void trace(String message, Throwable throwable) {
        log(Level.TRACE, message, throwable);
    }
    
    public void debug(String message) {
        log(Level.DEBUG, message, null);
    }
    
    public void debug(String message, Throwable throwable) {
        log(Level.DEBUG, message, throwable);
    }
    
    public void info(String message) {
        log(Level.INFO, message, null);
    }
    
    public void info(String message, Throwable throwable) {
        log(Level.INFO, message, throwable);
    }
    
    public void warn(String message) {
        log(Level.WARN, message, null);
    }
    
    public void warn(String message, Throwable throwable) {
        log(Level.WARN, message, throwable);
    }
    
    public void error(String message) {
        log(Level.ERROR, message, null);
    }
    
    public void error(String message, Throwable throwable) {
        log(Level.ERROR, message, throwable);
    }
    
    public void fatal(String message) {
        log(Level.FATAL, message, null);
    }
    
    public void fatal(String message, Throwable throwable) {
        log(Level.FATAL, message, throwable);
    }
    
    private void log(Level level, String message, Throwable throwable) {
        if (!isEnabled(level)) {
            return;
        }
        
        String timestamp = LocalDateTime.now().format(DATE_FORMATTER);
        String threadName = Thread.currentThread().getName();
        String levelName = level.name();
        
        //[TIMESTAMP] [LEVEL] [THREAD] [LOGGER] - MESSAGE
        String logMessage = String.format("[%s] [%s] [%s] [%s] - %s",
            timestamp, levelName, threadName, name, message);

        if (level.getValue() >= Level.ERROR.getValue()) {
            System.err.println(logMessage);
            if (throwable != null) {
                throwable.printStackTrace(System.err);
            }
        } else {
            System.out.println(logMessage);
            if (throwable != null) {
                throwable.printStackTrace(System.out);
            }
        }
        
        if (mysqlLoggingEnabled && loggingService != null) {
           
            Long userId = extractUserId(message);
            String actionType = extractActionType(message, name);
            String resourceId = extractResourceId(message);
            
            loggingService.logToDatabase(level, name, message, threadName, 
                                        userId, actionType, resourceId, throwable);
        }
    }
    
    private Long extractUserId(String message) {
       
        try {
            java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("(?:user[_-]?id|userId)\\s*[=:]\\s*(\\d+)", 
                java.util.regex.Pattern.CASE_INSENSITIVE);
            java.util.regex.Matcher matcher = pattern.matcher(message);
            if (matcher.find()) {
                return Long.parseLong(matcher.group(1));
            }
        } catch (Exception e) {
            // Ignore
        }
        return null;
    }
    
    private String extractActionType(String message, String loggerName) {
        String lowerMessage = message.toLowerCase();
        String lowerLogger = loggerName.toLowerCase();
        
        if (lowerMessage.contains("upload") || lowerLogger.contains("upload")) {
            return "UPLOAD";
        } else if (lowerMessage.contains("download") || lowerLogger.contains("download")) {
            return "DOWNLOAD";
        } else if (lowerMessage.contains("delete") || lowerLogger.contains("delete")) {
            return "DELETE";
        } else if (lowerMessage.contains("login") || lowerLogger.contains("login")) {
            return "LOGIN";
        } else if (lowerMessage.contains("logout") || lowerLogger.contains("logout")) {
            return "LOGOUT";
        } else if (lowerMessage.contains("register") || lowerLogger.contains("register")) {
            return "REGISTER";
        } else if (lowerMessage.contains("share") || lowerLogger.contains("share")) {
            return "SHARE";
        } else if (lowerMessage.contains("sync") || lowerLogger.contains("sync")) {
            return "SYNC";
        }
        return null;
    }
    
    private String extractResourceId(String message) {
       
        try {
            java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("(?:file[_-]?id|chunk[_-]?id|resource[_-]?id)\\s*[=:]\\s*([\\w-]+)", 
                java.util.regex.Pattern.CASE_INSENSITIVE);
            java.util.regex.Matcher matcher = pattern.matcher(message);
            if (matcher.find()) {
                return matcher.group(1);
            }
        } catch (Exception e) {
            // Ignore
        }
        return null;
    }
}