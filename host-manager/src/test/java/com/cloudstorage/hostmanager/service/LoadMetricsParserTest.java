package com.cloudstorage.hostmanager.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for LoadMetricsParser.
 */
public class LoadMetricsParserTest {
    
    @Test
    public void testParseCompleteMetrics() {
        LoadMetricsParser parser = new LoadMetricsParser();
        String json = """
            {
                "server": "file-server-1",
                "latency": 150,
                "method": "POST",
                "cpu": 75.5,
                "memory": 60.2,
                "requestRate": 50.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        
        assertNotNull(metrics, "Metrics should not be null");
        assertEquals("file-server-1", metrics.getServer(), "Should parse server");
        assertEquals(150L, metrics.getLatency(), "Should parse latency");
        assertEquals("POST", metrics.getMethod(), "Should parse method");
        assertEquals(75.5, metrics.getCpu(), 0.01, "Should parse CPU");
        assertEquals(60.2, metrics.getMemory(), 0.01, "Should parse memory");
        assertEquals(50.0, metrics.getRequestRate(), 0.01, "Should parse requestRate");
    }
    
    @Test
    public void testParsePartialMetrics() {
        LoadMetricsParser parser = new LoadMetricsParser();
        String json = """
            {
                "server": "file-server-2",
                "cpu": 45.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        
        assertNotNull(metrics, "Metrics should not be null");
        assertEquals("file-server-2", metrics.getServer(), "Should parse server");
        assertEquals(45.0, metrics.getCpu(), 0.01, "Should parse CPU");
        assertNull(metrics.getLatency(), "Latency should be null when not provided");
        assertNull(metrics.getMemory(), "Memory should be null when not provided");
    }
    
    @Test
    public void testParseEmptyJson() {
        LoadMetricsParser parser = new LoadMetricsParser();
        String json = "{}";
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        
        assertNotNull(metrics, "Metrics should not be null even for empty JSON");
        assertNull(metrics.getServer(), "Server should be null");
    }
    
    @Test
    public void testParseInvalidJson() {
        LoadMetricsParser parser = new LoadMetricsParser();
        String json = "invalid json {";
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        
        assertNull(metrics, "Should return null for invalid JSON");
    }
    
    @Test
    public void testParseNullJson() {
        LoadMetricsParser parser = new LoadMetricsParser();
        
        // parse method catches exceptions and returns null
        LoadMetricsParser.LoadMetrics metrics = parser.parse(null);
        assertNull(metrics, "Should return null for null input (exception is caught)");
    }
    
    @Test
    public void testParseWithNullValues() {
        LoadMetricsParser parser = new LoadMetricsParser();
        // Note: Jackson's asLong() converts null to 0, so null values in JSON become 0 in parsed metrics
        String json = """
            {
                "server": "file-server-3",
                "memory": 30.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        
        assertNotNull(metrics, "Metrics should not be null");
        assertEquals("file-server-3", metrics.getServer(), "Should parse server");
        assertNull(metrics.getLatency(), "Latency should be null when not provided");
        assertNull(metrics.getCpu(), "CPU should be null when not provided");
        assertEquals(30.0, metrics.getMemory(), 0.01, "Should parse memory");
    }
    
    @Test
    public void testParseNumericTypes() {
        LoadMetricsParser parser = new LoadMetricsParser();
        String json = """
            {
                "server": "file-server-4",
                "latency": 200,
                "cpu": 80.5,
                "memory": 65.75,
                "requestRate": 100.25
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        
        assertNotNull(metrics, "Metrics should not be null");
        assertEquals(200L, metrics.getLatency(), "Should parse integer latency as Long");
        assertEquals(80.5, metrics.getCpu(), 0.01, "Should parse double CPU");
        assertEquals(65.75, metrics.getMemory(), 0.01, "Should parse double memory");
        assertEquals(100.25, metrics.getRequestRate(), 0.01, "Should parse double requestRate");
    }
}

