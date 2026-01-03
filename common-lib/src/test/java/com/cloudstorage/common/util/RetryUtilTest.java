package com.cloudstorage.common.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Unit tests for RetryUtil retry logic with exponential backoff.
 */
public class RetryUtilTest {
    
    @Test
    public void testRetryWithSuccessfulFirstAttempt() {
        AtomicInteger attempts = new AtomicInteger(0);
        String result = RetryUtil.retry(() -> {
            attempts.incrementAndGet();
            return "success";
        });
        
        assertEquals("success", result, "Should return result on first attempt");
        assertEquals(1, attempts.get(), "Should only attempt once");
    }
    
    @Test
    public void testRetryWithFailureThenSuccess() {
        AtomicInteger attempts = new AtomicInteger(0);
        String result = RetryUtil.retry(() -> {
            int attempt = attempts.incrementAndGet();
            if (attempt < 3) {
                throw new RuntimeException("Attempt " + attempt + " failed");
            }
            return "success";
        }, 5, 10, 100);
        
        assertEquals("success", result, "Should succeed after retries");
        assertEquals(3, attempts.get(), "Should retry until success");
    }
    
    @Test
    public void testRetryThrowsExceptionAfterMaxRetries() {
        assertThrows(RuntimeException.class, () -> {
            RetryUtil.retry(() -> {
                throw new RuntimeException("Always fails");
            }, 3, 10, 100);
        }, "Should throw exception after max retries");
    }
    
    @Test
    public void testRetryWithDefaultParameters() {
        AtomicInteger attempts = new AtomicInteger(0);
        String result = RetryUtil.retry(() -> {
            int attempt = attempts.incrementAndGet();
            if (attempt < 2) {
                throw new RuntimeException("Fail once");
            }
            return "success";
        });
        
        assertEquals("success", result, "Default retry should work");
        assertEquals(2, attempts.get(), "Should retry with default parameters");
    }
    
    @Test
    public void testRetryWithRunnable() {
        AtomicInteger counter = new AtomicInteger(0);
        
        RetryUtil.retry(() -> {
            int count = counter.incrementAndGet();
            if (count < 2) {
                throw new RuntimeException("Fail once");
            }
        });
        
        assertEquals(2, counter.get(), "Runnable should execute successfully after retry");
    }
    
    @Test
    public void testRetryWithRunnableThrowsException() {
        assertThrows(RuntimeException.class, () -> {
            RetryUtil.retry(() -> {
                throw new RuntimeException("Always fails");
            }, 2, 10, 100);
        }, "Runnable retry should throw exception after max retries");
    }
    
    @Test
    public void testRetryExponentialBackoff() {
        AtomicInteger attempts = new AtomicInteger(0);
        long startTime = System.currentTimeMillis();
        
        try {
            RetryUtil.retry(() -> {
                attempts.incrementAndGet();
                throw new RuntimeException("Always fails");
            }, 3, 50, 500);
            fail("Should have thrown exception");
        } catch (RuntimeException e) {
            long elapsed = System.currentTimeMillis() - startTime;
            // Should have delays: 50ms + 100ms = 150ms minimum (with some overhead)
            assertTrue(elapsed >= 140, "Should have exponential backoff delays");
            assertEquals(3, attempts.get(), "Should attempt 3 times");
        }
    }
    
    @Test
    public void testRetryRespectsMaxDelay() {
        AtomicInteger attempts = new AtomicInteger(0);
        long startTime = System.currentTimeMillis();
        long maxDelay = 100;
        
        try {
            RetryUtil.retry(() -> {
                attempts.incrementAndGet();
                throw new RuntimeException("Always fails");
            }, 5, 50, maxDelay);
            fail("Should have thrown exception");
        } catch (RuntimeException e) {
            long elapsed = System.currentTimeMillis() - startTime;
            // With maxDelay=100, delays should be: 50, 100, 100, 100 (capped at maxDelay)
            // Minimum: 50 + 100 + 100 + 100 = 350ms
            assertTrue(elapsed >= 340, "Should cap delays at maxDelay");
            assertEquals(5, attempts.get(), "Should attempt 5 times");
        }
    }
    
    @Test
    public void testRetryWithZeroMaxRetries() {
        assertThrows(RuntimeException.class, () -> {
            RetryUtil.retry(() -> {
                throw new RuntimeException("Fail");
            }, 0, 10, 100);
        }, "Should throw exception immediately with zero retries");
    }
    
    @Test
    public void testRetryInterruptedException() {
        Thread.currentThread().interrupt(); // Set interrupt flag
        
        assertThrows(RuntimeException.class, () -> {
            RetryUtil.retry(() -> {
                throw new RuntimeException("Fail");
            }, 3, 100, 500);
        }, "Should handle interrupt exception");
        
        // Clear interrupt flag for other tests
        Thread.interrupted();
    }
}

