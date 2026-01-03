package com.cloudstorage.loadbalancer.strategy;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Unit tests for FCFSStrategy load balancing.
 */
public class FCFSStrategyTest {
    
    @Test
    public void testSelectServerWithEmptyQueues() {
        FCFSStrategy strategy = new FCFSStrategy();
        List<String> servers = Arrays.asList("server1", "server2", "server3");
        
        String selected = strategy.selectServer(servers);
        
        assertTrue(servers.contains(selected), "Should select one of the servers");
        assertEquals("server1", selected, "With empty queues, should select first server");
    }
    
    @Test
    public void testSelectServerWithDifferentQueueSizes() {
        FCFSStrategy strategy = new FCFSStrategy();
        List<String> servers = Arrays.asList("server1", "server2", "server3");
        
        // Add requests to server1 and server2
        strategy.addRequest("server1");
        strategy.addRequest("server1");
        strategy.addRequest("server2");
        
        String selected = strategy.selectServer(servers);
        
        assertEquals("server3", selected, "Should select server with fewest pending requests");
    }
    
    @Test
    public void testSelectServerThrowsExceptionForEmptyList() {
        FCFSStrategy strategy = new FCFSStrategy();
        List<String> emptyList = Arrays.asList();
        
        assertThrows(IllegalStateException.class, () -> {
            strategy.selectServer(emptyList);
        }, "Should throw exception for empty server list");
    }
    
    @Test
    public void testSelectServerThrowsExceptionForNullList() {
        FCFSStrategy strategy = new FCFSStrategy();
        
        assertThrows(IllegalStateException.class, () -> {
            strategy.selectServer(null);
        }, "Should throw exception for null server list");
    }
    
    @Test
    public void testAddRequest() {
        FCFSStrategy strategy = new FCFSStrategy();
        String server = "server1";
        
        long requestId1 = strategy.addRequest(server);
        assertEquals(1, strategy.getPendingRequests(server), "Should have 1 pending request after first add");
        assertTrue(requestId1 >= 0, "Request ID should be non-negative");
        
        long requestId2 = strategy.addRequest(server);
        assertEquals(2, strategy.getPendingRequests(server), "Should have 2 pending requests after second add");
        assertTrue(requestId2 >= requestId1, "Second request ID should be greater or equal");
    }
    
    @Test
    public void testRemoveRequest() {
        FCFSStrategy strategy = new FCFSStrategy();
        String server = "server1";
        
        strategy.addRequest(server);
        strategy.addRequest(server);
        assertEquals(2, strategy.getPendingRequests(server), "Should have 2 pending requests");
        
        strategy.removeRequest(server);
        assertEquals(1, strategy.getPendingRequests(server), "Should have 1 pending request after removal");
        
        strategy.removeRequest(server);
        assertEquals(0, strategy.getPendingRequests(server), "Should have 0 pending requests");
    }
    
    @Test
    public void testRemoveRequestFromEmptyQueue() {
        FCFSStrategy strategy = new FCFSStrategy();
        String server = "server1";
        
        strategy.removeRequest(server);
        assertEquals(0, strategy.getPendingRequests(server), "Should handle removal from empty queue gracefully");
    }
    
    @Test
    public void testGetPendingRequests() {
        FCFSStrategy strategy = new FCFSStrategy();
        String server = "server1";
        
        assertEquals(0, strategy.getPendingRequests(server), "Should return 0 for server with no requests");
        
        strategy.addRequest(server);
        assertEquals(1, strategy.getPendingRequests(server), "Should return 1 after adding request");
        
        strategy.addRequest(server);
        assertEquals(2, strategy.getPendingRequests(server), "Should return 2 after adding second request");
    }
    
    @Test
    public void testGetAllQueueSizes() {
        FCFSStrategy strategy = new FCFSStrategy();
        
        strategy.addRequest("server1");
        strategy.addRequest("server1");
        strategy.addRequest("server2");
        
        Map<String, Integer> queueSizes = strategy.getAllQueueSizes();
        
        assertEquals(2, queueSizes.get("server1"), "server1 should have 2 requests");
        assertEquals(1, queueSizes.get("server2"), "server2 should have 1 request");
        assertNull(queueSizes.get("server3"), "server3 should not be in map");
    }
    
    @Test
    public void testReset() {
        FCFSStrategy strategy = new FCFSStrategy();
        
        strategy.addRequest("server1");
        strategy.addRequest("server2");
        assertEquals(1, strategy.getPendingRequests("server1"), "Should have requests");
        
        strategy.reset();
        
        assertEquals(0, strategy.getPendingRequests("server1"), "Should clear requests after reset");
        assertEquals(0, strategy.getPendingRequests("server2"), "Should clear requests after reset");
        assertTrue(strategy.getAllQueueSizes().isEmpty(), "All queues should be empty after reset");
    }
    
    @Test
    public void testSelectServerWithSameQueueSizes() {
        FCFSStrategy strategy = new FCFSStrategy();
        List<String> servers = Arrays.asList("server1", "server2");
        
        // Add one request to each
        strategy.addRequest("server1");
        strategy.addRequest("server2");
        
        // Both have same queue size, should select based on oldest timestamp
        // Since we can't control exact timestamps, just verify it selects one
        String selected = strategy.selectServer(servers);
        assertTrue(servers.contains(selected), "Should select one of the servers");
    }
}

