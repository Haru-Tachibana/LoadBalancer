package com.cloudstorage.logaggregator;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for LogAggregatorService.LogEntry class.
 */
public class LogAggregatorServiceLogEntryTest {
    
    @Test
    public void testLogEntryCreation() {
        long timestamp = System.currentTimeMillis();
        LogAggregatorService.LogEntry entry = new LogAggregatorService.LogEntry(
            timestamp,
            "file-server-1",
            "INFO",
            "Test message",
            "main",
            "TestClass",
            "testMethod",
            "{\"key\":\"value\"}"
        );
        
        assertEquals(timestamp, entry.timestamp, "Timestamp should match");
        assertEquals("file-server-1", entry.containerName, "Container name should match");
        assertEquals("INFO", entry.logLevel, "Log level should match");
        assertEquals("Test message", entry.message, "Message should match");
        assertEquals("main", entry.thread, "Thread should match");
        assertEquals("TestClass", entry.className, "Class name should match");
        assertEquals("testMethod", entry.methodName, "Method name should match");
        assertEquals("{\"key\":\"value\"}", entry.metadata, "Metadata should match");
    }
    
    @Test
    public void testLogEntryWithNullFields() {
        long timestamp = System.currentTimeMillis();
        LogAggregatorService.LogEntry entry = new LogAggregatorService.LogEntry(
            timestamp,
            "file-server-2",
            "ERROR",
            "Error message",
            null,
            null,
            null,
            null
        );
        
        assertEquals(timestamp, entry.timestamp, "Timestamp should match");
        assertEquals("file-server-2", entry.containerName, "Container name should match");
        assertEquals("ERROR", entry.logLevel, "Log level should match");
        assertEquals("Error message", entry.message, "Message should match");
        assertNull(entry.thread, "Thread should be null");
        assertNull(entry.className, "Class name should be null");
        assertNull(entry.methodName, "Method name should be null");
        assertNull(entry.metadata, "Metadata should be null");
    }
    
    @Test
    public void testLogEntryDifferentLogLevels() {
        String[] levels = {"DEBUG", "INFO", "WARN", "ERROR", "FATAL"};
        
        for (String level : levels) {
            LogAggregatorService.LogEntry entry = new LogAggregatorService.LogEntry(
                System.currentTimeMillis(),
                "container",
                level,
                "Test",
                null,
                null,
                null,
                null
            );
            
            assertEquals(level, entry.logLevel, "Log level should be " + level);
        }
    }
    
    @Test
    public void testLogEntryWithEmptyStrings() {
        LogAggregatorService.LogEntry entry = new LogAggregatorService.LogEntry(
            System.currentTimeMillis(),
            "",
            "",
            "",
            "",
            "",
            "",
            ""
        );
        
        assertEquals("", entry.containerName, "Container name should be empty string");
        assertEquals("", entry.logLevel, "Log level should be empty string");
        assertEquals("", entry.message, "Message should be empty string");
    }
    
    @Test
    public void testLogEntryWithLongMetadata() {
        String longMetadata = "{\"key1\":\"value1\",\"key2\":\"value2\",\"key3\":\"value3\"}";
        LogAggregatorService.LogEntry entry = new LogAggregatorService.LogEntry(
            System.currentTimeMillis(),
            "container",
            "INFO",
            "Test",
            null,
            null,
            null,
            longMetadata
        );
        
        assertEquals(longMetadata, entry.metadata, "Long metadata should be preserved");
    }
    
    @Test
    public void testLogEntryTimestamp() {
        long before = System.currentTimeMillis();
        LogAggregatorService.LogEntry entry = new LogAggregatorService.LogEntry(
            before,
            "container",
            "INFO",
            "Test",
            null,
            null,
            null,
            null
        );
        long after = System.currentTimeMillis();
        
        assertTrue(entry.timestamp >= before && entry.timestamp <= after, 
            "Timestamp should be within expected range");
    }
}

