package com.cloudstorage.hostmanager.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for ScalingDecisionEngine.
 */
public class ScalingDecisionEngineTest {
    
    private ScalingDecisionEngine engine;
    private LoadMetricsParser parser;
    
    @BeforeEach
    public void setUp() {
        engine = new ScalingDecisionEngine();
        parser = new LoadMetricsParser();
    }
    
    @Test
    public void testScaleUpHighCpu() {
        String json = """
            {
                "server": "file-server-1",
                "cpu": 85.0,
                "memory": 50.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        ScalingDecisionEngine.ScalingDecision decision = engine.evaluateScaling(metrics);
        
        assertEquals(ScalingDecisionEngine.ScalingAction.SCALE_UP, decision.getAction(), 
            "Should scale up when CPU is high");
        assertEquals(1, decision.getCount(), "Should scale up by 1");
        assertTrue(decision.getReason().contains("High load"), "Reason should mention high load");
    }
    
    @Test
    public void testScaleUpHighMemory() {
        String json = """
            {
                "server": "file-server-2",
                "cpu": 50.0,
                "memory": 85.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        ScalingDecisionEngine.ScalingDecision decision = engine.evaluateScaling(metrics);
        
        assertEquals(ScalingDecisionEngine.ScalingAction.SCALE_UP, decision.getAction(), 
            "Should scale up when memory is high");
    }
    
    @Test
    public void testScaleUpHighLatency() {
        String json = """
            {
                "server": "file-server-3",
                "latency": 1500,
                "cpu": 50.0,
                "memory": 50.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        ScalingDecisionEngine.ScalingDecision decision = engine.evaluateScaling(metrics);
        
        assertEquals(ScalingDecisionEngine.ScalingAction.SCALE_UP, decision.getAction(), 
            "Should scale up when latency is high");
    }
    
    @Test
    public void testScaleUpHighRequestRate() {
        String json = """
            {
                "server": "file-server-4",
                "requestRate": 150.0,
                "cpu": 50.0,
                "memory": 50.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        ScalingDecisionEngine.ScalingDecision decision = engine.evaluateScaling(metrics);
        
        assertEquals(ScalingDecisionEngine.ScalingAction.SCALE_UP, decision.getAction(), 
            "Should scale up when request rate is high");
    }
    
    @Test
    public void testScaleDownLowLoad() {
        String json = """
            {
                "server": "file-server-5",
                "cpu": 15.0,
                "memory": 10.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        ScalingDecisionEngine.ScalingDecision decision = engine.evaluateScaling(metrics);
        
        assertEquals(ScalingDecisionEngine.ScalingAction.SCALE_DOWN, decision.getAction(), 
            "Should scale down when both CPU and memory are low");
        assertTrue(decision.getReason().contains("Low load"), "Reason should mention low load");
    }
    
    @Test
    public void testNoScalingNormalLoad() {
        String json = """
            {
                "server": "file-server-6",
                "cpu": 50.0,
                "memory": 50.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        ScalingDecisionEngine.ScalingDecision decision = engine.evaluateScaling(metrics);
        
        assertEquals(ScalingDecisionEngine.ScalingAction.NONE, decision.getAction(), 
            "Should not scale when load is normal");
        assertTrue(decision.getReason().contains("normal range"), "Reason should mention normal range");
    }
    
    @Test
    public void testNoScalingWhenOnlyCpuLow() {
        String json = """
            {
                "server": "file-server-7",
                "cpu": 10.0,
                "memory": 50.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        ScalingDecisionEngine.ScalingDecision decision = engine.evaluateScaling(metrics);
        
        assertEquals(ScalingDecisionEngine.ScalingAction.NONE, decision.getAction(), 
            "Should not scale down when only CPU is low");
    }
    
    @Test
    public void testNoScalingWhenOnlyMemoryLow() {
        String json = """
            {
                "server": "file-server-8",
                "cpu": 50.0,
                "memory": 10.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        ScalingDecisionEngine.ScalingDecision decision = engine.evaluateScaling(metrics);
        
        assertEquals(ScalingDecisionEngine.ScalingAction.NONE, decision.getAction(), 
            "Should not scale down when only memory is low");
    }
    
    @Test
    public void testEvaluateScalingWithNullMetrics() {
        ScalingDecisionEngine.ScalingDecision decision = engine.evaluateScaling(null);
        
        assertEquals(ScalingDecisionEngine.ScalingAction.NONE, decision.getAction(), 
            "Should return NONE for null metrics");
        assertEquals("Invalid metrics", decision.getReason(), "Reason should mention invalid metrics");
    }
    
    @Test
    public void testEvaluateScalingWithNullServer() {
        String json = """
            {
                "cpu": 50.0,
                "memory": 50.0
            }
            """;
        
        LoadMetricsParser.LoadMetrics metrics = parser.parse(json);
        ScalingDecisionEngine.ScalingDecision decision = engine.evaluateScaling(metrics);
        
        assertEquals(ScalingDecisionEngine.ScalingAction.NONE, decision.getAction(), 
            "Should return NONE when server is null");
    }
    
    @Test
    public void testGetAverageLoadWithNoMetrics() {
        double average = engine.getAverageLoad();
        
        assertEquals(0.0, average, 0.01, "Average load should be 0.0 when no metrics");
    }
    
    @Test
    public void testGetAverageLoad() {
        String json1 = """
            {
                "server": "file-server-1",
                "cpu": 50.0
            }
            """;
        String json2 = """
            {
                "server": "file-server-2",
                "cpu": 70.0
            }
            """;
        String json3 = """
            {
                "server": "file-server-3",
                "cpu": 30.0
            }
            """;
        
        engine.evaluateScaling(parser.parse(json1));
        engine.evaluateScaling(parser.parse(json2));
        engine.evaluateScaling(parser.parse(json3));
        
        double average = engine.getAverageLoad();
        assertEquals(50.0, average, 0.01, "Average load should be 50.0");
    }
    
    @Test
    public void testGetAverageLoadWithNullCpu() {
        String json1 = """
            {
                "server": "file-server-1",
                "cpu": 50.0
            }
            """;
        String json2 = """
            {
                "server": "file-server-2"
            }
            """;
        
        engine.evaluateScaling(parser.parse(json1));
        engine.evaluateScaling(parser.parse(json2));
        
        double average = engine.getAverageLoad();
        assertEquals(50.0, average, 0.01, "Average should only include metrics with CPU");
    }
}

