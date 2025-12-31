package com.cloudstorage.loadbalancer.service;

import com.cloudstorage.common.dto.TaskQueueItem;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Task Queue Manager with three stages: WAITING, RUNNING, COMPLETED
 * 
 * Manages file upload tasks and triggers container lifecycle based on queue state.
 */
public class TaskQueueManager {
    
    private final Queue<TaskQueueItem> waitingQueue;
    private final Queue<TaskQueueItem> runningQueue;
    private final Queue<TaskQueueItem> completedQueue;
    
    private final ReentrantLock lock;
    private final Map<String, TaskQueueItem> taskMap; // For quick lookup by taskId
    
    public TaskQueueManager() {
        this.waitingQueue = new ConcurrentLinkedQueue<>();
        this.runningQueue = new ConcurrentLinkedQueue<>();
        this.completedQueue = new ConcurrentLinkedQueue<>();
        this.lock = new ReentrantLock();
        this.taskMap = new HashMap<>();
    }
    
    /**
     * Add a new task to the waiting queue.
     * This triggers container startup if containers are not running.
     * If a task with the same fileId already exists in WAITING or RUNNING state, returns existing task instead of creating duplicate.
     */
    public TaskQueueItem addTask(String fileId, String filename, Long ownerId) {
        lock.lock();
        try {
            // Check if task with same fileId already exists in waiting or running queue
            TaskQueueItem existingTask = getTaskByFileId(fileId);
            if (existingTask != null && 
                (existingTask.getStatus() == TaskQueueItem.TaskStatus.WAITING || 
                 existingTask.getStatus() == TaskQueueItem.TaskStatus.RUNNING)) {
                System.out.println("Task already exists for fileId: " + fileId + " (status: " + existingTask.getStatus() + "), reusing existing task");
                return existingTask;
            }
            
            // Create new task only if no active task exists
            TaskQueueItem task = new TaskQueueItem(fileId, filename, ownerId);
            waitingQueue.offer(task);
            taskMap.put(task.getTaskId(), task);
            
            System.out.println("Task added to waiting queue: " + task.getTaskId() + " (file: " + filename + ")");
            return task;
        } finally {
            lock.unlock();
        }
    }
    
    /**
     * Move a task from waiting to running queue.
     */
    public boolean startTask(String taskId) {
        lock.lock();
        try {
            TaskQueueItem task = taskMap.get(taskId);
            if (task != null && task.getStatus() == TaskQueueItem.TaskStatus.WAITING) {
                if (waitingQueue.remove(task)) {
                    task.setStatus(TaskQueueItem.TaskStatus.RUNNING);
                    runningQueue.offer(task);
                    System.out.println("Task moved to running: " + taskId);
                    return true;
                }
            }
            return false;
        } finally {
            lock.unlock();
        }
    }
    
    /**
     * Move a task from running to completed queue.
     */
    public boolean completeTask(String taskId) {
        lock.lock();
        try {
            TaskQueueItem task = taskMap.get(taskId);
            if (task != null && task.getStatus() == TaskQueueItem.TaskStatus.RUNNING) {
                if (runningQueue.remove(task)) {
                    task.setStatus(TaskQueueItem.TaskStatus.COMPLETED);
                    completedQueue.offer(task);
                    System.out.println("Task completed: " + taskId);
                    return true;
                }
            }
            return false;
        } finally {
            lock.unlock();
        }
    }
    
    /**
     * Mark a task as failed.
     */
    public boolean failTask(String taskId, String errorMessage) {
        lock.lock();
        try {
            TaskQueueItem task = taskMap.get(taskId);
            if (task != null) {
                task.setErrorMessage(errorMessage);
                if (task.getStatus() == TaskQueueItem.TaskStatus.RUNNING) {
                    runningQueue.remove(task);
                } else if (task.getStatus() == TaskQueueItem.TaskStatus.WAITING) {
                    waitingQueue.remove(task);
                }
                task.setStatus(TaskQueueItem.TaskStatus.COMPLETED);
                completedQueue.offer(task);
                System.out.println("Task failed: " + taskId + " - " + errorMessage);
                return true;
            }
            return false;
        } finally {
            lock.unlock();
        }
    }
    
    /**
     * Get next task from waiting queue.
     */
    public TaskQueueItem getNextWaitingTask() {
        return waitingQueue.peek();
    }
    
    /**
     * Check if waiting queue is empty.
     */
    public boolean isWaitingQueueEmpty() {
        return waitingQueue.isEmpty();
    }
    
    /**
     * Check if running queue is empty.
     */
    public boolean isRunningQueueEmpty() {
        return runningQueue.isEmpty();
    }
    
    /**
     * Check if all queues are empty (no active tasks).
     */
    public boolean areAllQueuesEmpty() {
        return waitingQueue.isEmpty() && runningQueue.isEmpty();
    }
    
    /**
     * Get task by ID.
     */
    public TaskQueueItem getTask(String taskId) {
        return taskMap.get(taskId);
    }
    
    /**
     * Get task by fileId (searches all queues).
     */
    public TaskQueueItem getTaskByFileId(String fileId) {
        lock.lock();
        try {
            // Search in all queues for matching fileId
            for (TaskQueueItem task : waitingQueue) {
                if (fileId.equals(task.getFileId())) {
                    return task;
                }
            }
            for (TaskQueueItem task : runningQueue) {
                if (fileId.equals(task.getFileId())) {
                    return task;
                }
            }
            for (TaskQueueItem task : completedQueue) {
                if (fileId.equals(task.getFileId())) {
                    return task;
                }
            }
            return null;
        } finally {
            lock.unlock();
        }
    }
    
    /**
     * Complete task by fileId (moves from running to completed).
     * Completes ALL tasks with the same fileId to handle duplicates.
     */
    public boolean completeTaskByFileId(String fileId) {
        lock.lock();
        try {
            boolean completed = false;
            
            // Find and complete ALL tasks with this fileId (handle duplicates)
            List<TaskQueueItem> tasksToComplete = new ArrayList<>();
            
            // Check waiting queue
            for (TaskQueueItem task : waitingQueue) {
                if (fileId.equals(task.getFileId())) {
                    tasksToComplete.add(task);
                }
            }
            
            // Check running queue
            for (TaskQueueItem task : runningQueue) {
                if (fileId.equals(task.getFileId())) {
                    tasksToComplete.add(task);
                }
            }
            
            // Complete all found tasks
            for (TaskQueueItem task : tasksToComplete) {
                if (task.getStatus() == TaskQueueItem.TaskStatus.RUNNING) {
                    if (runningQueue.remove(task)) {
                        task.setStatus(TaskQueueItem.TaskStatus.COMPLETED);
                        completedQueue.offer(task);
                        System.out.println("Task completed (was running): " + fileId + " (taskId: " + task.getTaskId() + ")");
                        completed = true;
                    }
                } else if (task.getStatus() == TaskQueueItem.TaskStatus.WAITING) {
                    if (waitingQueue.remove(task)) {
                        task.setStatus(TaskQueueItem.TaskStatus.COMPLETED);
                        completedQueue.offer(task);
                        System.out.println("Task completed (was waiting): " + fileId + " (taskId: " + task.getTaskId() + ")");
                        completed = true;
                    }
                }
            }
            
            if (tasksToComplete.isEmpty()) {
                System.out.println("No active task found for fileId: " + fileId + " (may already be completed)");
            }
            
            return completed;
        } finally {
            lock.unlock();
        }
    }
    
    /**
     * Get all tasks in waiting queue.
     */
    public List<TaskQueueItem> getWaitingTasks() {
        return new ArrayList<>(waitingQueue);
    }
    
    /**
     * Get all tasks in running queue.
     */
    public List<TaskQueueItem> getRunningTasks() {
        return new ArrayList<>(runningQueue);
    }
    
    /**
     * Get all completed tasks (recent, limited to last 100).
     */
    public List<TaskQueueItem> getCompletedTasks() {
        List<TaskQueueItem> result = new ArrayList<>(completedQueue);
        // Keep only last 100 completed tasks to prevent memory growth
        if (result.size() > 100) {
            result = result.subList(result.size() - 100, result.size());
        }
        return result;
    }
    
    /**
     * Get queue statistics.
     */
    public Map<String, Integer> getQueueStats() {
        Map<String, Integer> stats = new HashMap<>();
        stats.put("waiting", waitingQueue.size());
        stats.put("running", runningQueue.size());
        stats.put("completed", completedQueue.size());
        return stats;
    }
    
    /**
     * Clean up old completed tasks (older than 1 hour).
     */
    public void cleanupOldCompletedTasks() {
        lock.lock();
        try {
            long oneHourAgo = System.currentTimeMillis() - (60 * 60 * 1000);
            Iterator<TaskQueueItem> it = completedQueue.iterator();
            while (it.hasNext()) {
                TaskQueueItem task = it.next();
                if (task.getCompletedAt() > 0 && task.getCompletedAt() < oneHourAgo) {
                    it.remove();
                    taskMap.remove(task.getTaskId());
                }
            }
        } finally {
            lock.unlock();
        }
    }
}