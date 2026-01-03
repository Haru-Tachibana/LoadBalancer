package com.cloudstorage.loadbalancer.strategy;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;

/**
 * Unit tests for RoundRobinStrategy load balancing.
 */
public class RoundRobinStrategyTest {
    
    @Test
    public void testSelectServerRotatesThroughServers() {
        RoundRobinStrategy strategy = new RoundRobinStrategy();
        List<String> servers = Arrays.asList("server1", "server2", "server3");
        
        String server1 = strategy.selectServer(servers);
        String server2 = strategy.selectServer(servers);
        String server3 = strategy.selectServer(servers);
        String server4 = strategy.selectServer(servers);
        
        assertEquals("server1", server1, "First selection should be first server");
        assertEquals("server2", server2, "Second selection should be second server");
        assertEquals("server3", server3, "Third selection should be third server");
        assertEquals("server1", server4, "Fourth selection should wrap around to first server");
    }
    
    @Test
    public void testSelectServerWithSingleServer() {
        RoundRobinStrategy strategy = new RoundRobinStrategy();
        List<String> servers = Arrays.asList("server1");
        
        String server1 = strategy.selectServer(servers);
        String server2 = strategy.selectServer(servers);
        
        assertEquals("server1", server1, "Should always select the single server");
        assertEquals("server1", server2, "Should always select the single server");
    }
    
    @Test
    public void testSelectServerThrowsExceptionForEmptyList() {
        RoundRobinStrategy strategy = new RoundRobinStrategy();
        List<String> emptyList = Arrays.asList();
        
        assertThrows(IllegalStateException.class, () -> {
            strategy.selectServer(emptyList);
        }, "Should throw exception for empty server list");
    }
    
    @Test
    public void testSelectServerThrowsExceptionForNullList() {
        RoundRobinStrategy strategy = new RoundRobinStrategy();
        
        assertThrows(IllegalStateException.class, () -> {
            strategy.selectServer(null);
        }, "Should throw exception for null server list");
    }
    
    @Test
    public void testSelectServerWrapsAroundCorrectly() {
        RoundRobinStrategy strategy = new RoundRobinStrategy();
        List<String> servers = Arrays.asList("server1", "server2");
        
        // Select 5 times to test wrap-around
        String[] selected = new String[5];
        for (int i = 0; i < 5; i++) {
            selected[i] = strategy.selectServer(servers);
        }
        
        assertEquals("server1", selected[0], "First should be server1");
        assertEquals("server2", selected[1], "Second should be server2");
        assertEquals("server1", selected[2], "Third should wrap to server1");
        assertEquals("server2", selected[3], "Fourth should wrap to server2");
        assertEquals("server1", selected[4], "Fifth should wrap to server1");
    }
    
    @Test
    public void testSelectServerIsThreadSafe() throws InterruptedException {
        RoundRobinStrategy strategy = new RoundRobinStrategy();
        List<String> servers = Arrays.asList("server1", "server2", "server3");
        java.util.concurrent.ConcurrentLinkedQueue<String> selected = new java.util.concurrent.ConcurrentLinkedQueue<>();
        
        int threads = 10;
        int selectionsPerThread = 10;
        Thread[] threadArray = new Thread[threads];
        
        for (int i = 0; i < threads; i++) {
            threadArray[i] = new Thread(() -> {
                for (int j = 0; j < selectionsPerThread; j++) {
                    selected.offer(strategy.selectServer(servers));
                }
            });
            threadArray[i].start();
        }
        
        for (Thread t : threadArray) {
            t.join();
        }
        
        assertEquals(threads * selectionsPerThread, selected.size(), 
            "All threads should have completed selections");
        
        // Verify all selections are valid servers
        for (String server : selected) {
            assertTrue(servers.contains(server), 
                "Selected server should be in the server list: " + server);
        }
    }
}

