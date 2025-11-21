/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.util;

import java.util.function.Supplier;

/**
 * Utility for retry logic with exponential backoff.
 * Implements error recovery and retry mechanisms for distributed operations.
 */
public class RetryUtil {
    
    public static <T> T retry(Supplier<T> supplier, int maxRetries, long initialDelayMs, long maxDelayMs) {
        int attempts = 0;
        long delay = initialDelayMs;
        
        while (attempts < maxRetries) {
            try {
                return supplier.get();
            } catch (Exception e) {
                attempts++;
                if (attempts >= maxRetries) {
                    throw new RuntimeException("Operation failed after " + maxRetries + " attempts", e);
                }
                
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("Retry interrupted", ie);
                }
                
                delay = Math.min(delay * 2, maxDelayMs);
            }
        }
        
        throw new RuntimeException("Operation failed after " + maxRetries + " attempts");
    }
    
    public static <T> T retry(Supplier<T> supplier) {
        return retry(supplier, 3, 100, 5000);
    }
    
    public static void retry(Runnable runnable, int maxRetries, long initialDelayMs, long maxDelayMs) {
        retry(() -> {
            runnable.run();
            return null;
        }, maxRetries, initialDelayMs, maxDelayMs);
    }
    
    public static void retry(Runnable runnable) {
        retry(runnable, 3, 100, 5000);
    }
}