/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.util;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * End-to-end concurrency management for the cloud storage system.
 * Provides thread pools, semaphores, and coordination for distributed operations.
 * 
 * Concurrency features:
 * - Thread pool management for parallel operations
 * - Semaphore-based rate limiting
 * - Concurrent file operation coordination
 * - Deadlock prevention
 * - Resource cleanup
 */
public class ConcurrencyManager {
    
    private static final Logger logger = Logger.getLogger(ConcurrencyManager.class);
    
    // Thread pools
    private final ExecutorService fileUploadPool;
    private final ExecutorService fileDownloadPool;
    private final ExecutorService chunkProcessingPool;
    private final ExecutorService replicationPool;
    
    // Semaphores for rate limiting
    private final Semaphore uploadSemaphore;
    private final Semaphore downloadSemaphore;
    private final Semaphore chunkSemaphore;
    
    private final AtomicInteger activeUploads = new AtomicInteger(0);
    private final AtomicInteger activeDownloads = new AtomicInteger(0);
    private final AtomicInteger activeChunkOps = new AtomicInteger(0);
    
    // Config
    private static final int MAX_CONCURRENT_UPLOADS = 5;
    private static final int MAX_CONCURRENT_DOWNLOADS = 10;
    private static final int MAX_CONCURRENT_CHUNK_OPS = 20;
    private static final int UPLOAD_POOL_SIZE = 10;
    private static final int DOWNLOAD_POOL_SIZE = 15;
    private static final int CHUNK_POOL_SIZE = 30;
    private static final int REPLICATION_POOL_SIZE = 10;
    
    private static ConcurrencyManager instance;
    
    private ConcurrencyManager() {
        // Initialise thread pools
        this.fileUploadPool = new ThreadPoolExecutor(
            UPLOAD_POOL_SIZE / 2,
            UPLOAD_POOL_SIZE,
            60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(100),
            new ThreadFactory() {
                private final AtomicInteger threadNumber = new AtomicInteger(1);
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "upload-pool-" + threadNumber.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                }
            },
            new ThreadPoolExecutor.CallerRunsPolicy()
        );
        
        this.fileDownloadPool = new ThreadPoolExecutor(
            DOWNLOAD_POOL_SIZE / 2,
            DOWNLOAD_POOL_SIZE,
            60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(200),
            new ThreadFactory() {
                private final AtomicInteger threadNumber = new AtomicInteger(1);
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "download-pool-" + threadNumber.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                }
            },
            new ThreadPoolExecutor.CallerRunsPolicy()
        );
        
        this.chunkProcessingPool = new ThreadPoolExecutor(
            CHUNK_POOL_SIZE / 2,
            CHUNK_POOL_SIZE,
            60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(500),
            new ThreadFactory() {
                private final AtomicInteger threadNumber = new AtomicInteger(1);
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "chunk-pool-" + threadNumber.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                }
            },
            new ThreadPoolExecutor.CallerRunsPolicy()
        );
        
        this.replicationPool = Executors.newFixedThreadPool(
            REPLICATION_POOL_SIZE,
            new ThreadFactory() {
                private final AtomicInteger threadNumber = new AtomicInteger(1);
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "replication-pool-" + threadNumber.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                }
            }
        );
        
        // Initialise semaphores
        this.uploadSemaphore = new Semaphore(MAX_CONCURRENT_UPLOADS, true);
        this.downloadSemaphore = new Semaphore(MAX_CONCURRENT_DOWNLOADS, true);
        this.chunkSemaphore = new Semaphore(MAX_CONCURRENT_CHUNK_OPS, true);
        
        logger.info("Concurrency manager initialized");
    }
    

    public static synchronized ConcurrencyManager getInstance() {
        if (instance == null) {
            instance = new ConcurrencyManager();
        }
        return instance;
    }
    

    public <T> CompletableFuture<T> executeUpload(Callable<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                uploadSemaphore.acquire();
                activeUploads.incrementAndGet();
                try {
                    logger.debug("Executing upload task. Active uploads: " + activeUploads.get());
                    return task.call();
                } finally {
                    activeUploads.decrementAndGet();
                    uploadSemaphore.release();
                }
            } catch (Exception e) {
                logger.error("Upload task failed", e);
                throw new RuntimeException(e);
            }
        }, fileUploadPool);
    }
    

    public <T> CompletableFuture<T> executeDownload(Callable<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                downloadSemaphore.acquire();
                activeDownloads.incrementAndGet();
                try {
                    logger.debug("Executing download task. Active downloads: " + activeDownloads.get());
                    return task.call();
                } finally {
                    activeDownloads.decrementAndGet();
                    downloadSemaphore.release();
                }
            } catch (Exception e) {
                logger.error("Download task failed", e);
                throw new RuntimeException(e);
            }
        }, fileDownloadPool);
    }
    

    public <T> CompletableFuture<T> executeChunkOperation(Callable<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                chunkSemaphore.acquire();
                activeChunkOps.incrementAndGet();
                try {
                    logger.debug("Executing chunk operation. Active chunk ops: " + activeChunkOps.get());
                    return task.call();
                } finally {
                    activeChunkOps.decrementAndGet();
                    chunkSemaphore.release();
                }
            } catch (Exception e) {
                logger.error("Chunk operation failed", e);
                throw new RuntimeException(e);
            }
        }, chunkProcessingPool);
    }
    

    public <T> CompletableFuture<T> executeReplication(Callable<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                logger.debug("Executing replication task");
                return task.call();
            } catch (Exception e) {
                logger.error("Replication task failed", e);
                throw new RuntimeException(e);
            }
        }, replicationPool);
    }
    

    public ConcurrencyStats getStats() {
        return new ConcurrencyStats(
            activeUploads.get(),
            activeDownloads.get(),
            activeChunkOps.get(),
            uploadSemaphore.availablePermits(),
            downloadSemaphore.availablePermits(),
            chunkSemaphore.availablePermits()
        );
    }
    

    public void shutdown() {
        logger.info("Shutting down concurrency manager");
        
        shutdownExecutor("Upload", fileUploadPool);
        shutdownExecutor("Download", fileDownloadPool);
        shutdownExecutor("Chunk", chunkProcessingPool);
        shutdownExecutor("Replication", replicationPool);
        
        logger.info("Concurrency manager shut down complete");
    }
    

    private void shutdownExecutor(String name, ExecutorService executor) {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                logger.warn(name + " pool did not terminate, forcing shutdown");
                executor.shutdownNow();
                if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                    logger.error(name + " pool did not terminate after forced shutdown");
                }
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
    

    public static class ConcurrencyStats {
        private final int activeUploads;
        private final int activeDownloads;
        private final int activeChunkOps;
        private final int availableUploadPermits;
        private final int availableDownloadPermits;
        private final int availableChunkPermits;
        
        public ConcurrencyStats(int activeUploads, int activeDownloads, int activeChunkOps,
                               int availableUploadPermits, int availableDownloadPermits, int availableChunkPermits) {
            this.activeUploads = activeUploads;
            this.activeDownloads = activeDownloads;
            this.activeChunkOps = activeChunkOps;
            this.availableUploadPermits = availableUploadPermits;
            this.availableDownloadPermits = availableDownloadPermits;
            this.availableChunkPermits = availableChunkPermits;
        }
        
        public int getActiveUploads() { return activeUploads; }
        public int getActiveDownloads() { return activeDownloads; }
        public int getActiveChunkOps() { return activeChunkOps; }
        public int getAvailableUploadPermits() { return availableUploadPermits; }
        public int getAvailableDownloadPermits() { return availableDownloadPermits; }
        public int getAvailableChunkPermits() { return availableChunkPermits; }
        
        @Override
        public String toString() {
            return String.format(
                "ConcurrencyStats{uploads=%d/%d, downloads=%d/%d, chunks=%d/%d}",
                activeUploads, MAX_CONCURRENT_UPLOADS,
                activeDownloads, MAX_CONCURRENT_DOWNLOADS,
                activeChunkOps, MAX_CONCURRENT_CHUNK_OPS
            );
        }
    }
}