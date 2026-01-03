package com.cloudstorage.loadbalancer.service;

import com.cloudstorage.common.dto.TaskQueueItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;

/**
 * Unit tests for TaskQueueManager.
 */
public class TaskQueueManagerTest {
    
    private TaskQueueManager manager;
    
    @BeforeEach
    public void setUp() {
        manager = new TaskQueueManager();
    }
    
    @Test
    public void testAddTask() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        
        assertNotNull(task, "Task should not be null");
        assertEquals("file1", task.getFileId(), "Task should have correct fileId");
        assertEquals("test.txt", task.getFilename(), "Task should have correct filename");
        assertEquals(1L, task.getOwnerId(), "Task should have correct ownerId");
        assertEquals(TaskQueueItem.TaskStatus.WAITING, task.getStatus(), "New task should be in WAITING status");
    }
    
    @Test
    public void testAddTaskPreventsDuplicates() {
        TaskQueueItem task1 = manager.addTask("file1", "test.txt", 1L);
        TaskQueueItem task2 = manager.addTask("file1", "test.txt", 1L);
        
        assertEquals(task1.getTaskId(), task2.getTaskId(), "Should return existing task for duplicate fileId");
        assertEquals(1, manager.getWaitingTasks().size(), "Should only have one task in waiting queue");
    }
    
    @Test
    public void testStartTask() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        String taskId = task.getTaskId();
        
        assertTrue(manager.startTask(taskId), "Should successfully start task");
        assertEquals(TaskQueueItem.TaskStatus.RUNNING, task.getStatus(), "Task should be in RUNNING status");
        assertTrue(manager.isWaitingQueueEmpty(), "Waiting queue should be empty");
        assertEquals(1, manager.getRunningTasks().size(), "Running queue should have one task");
    }
    
    @Test
    public void testStartTaskReturnsFalseForInvalidTaskId() {
        assertFalse(manager.startTask("invalid-task-id"), "Should return false for invalid task ID");
    }
    
    @Test
    public void testCompleteTask() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        String taskId = task.getTaskId();
        manager.startTask(taskId);
        
        assertTrue(manager.completeTask(taskId), "Should successfully complete task");
        assertEquals(TaskQueueItem.TaskStatus.COMPLETED, task.getStatus(), "Task should be in COMPLETED status");
        assertTrue(manager.isRunningQueueEmpty(), "Running queue should be empty");
        assertEquals(1, manager.getCompletedTasks().size(), "Completed queue should have one task");
    }
    
    @Test
    public void testCompleteTaskReturnsFalseForInvalidTaskId() {
        assertFalse(manager.completeTask("invalid-task-id"), "Should return false for invalid task ID");
    }
    
    @Test
    public void testCompleteTaskReturnsFalseForWaitingTask() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        String taskId = task.getTaskId();
        
        assertFalse(manager.completeTask(taskId), "Should return false for task in WAITING status");
    }
    
    @Test
    public void testFailTask() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        String taskId = task.getTaskId();
        manager.startTask(taskId);
        
        assertTrue(manager.failTask(taskId, "Test error"), "Should successfully fail task");
        assertEquals(TaskQueueItem.TaskStatus.COMPLETED, task.getStatus(), "Failed task should be in COMPLETED status");
        assertEquals("Test error", task.getErrorMessage(), "Task should have error message");
        assertTrue(manager.isRunningQueueEmpty(), "Running queue should be empty");
    }
    
    @Test
    public void testFailTaskFromWaiting() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        String taskId = task.getTaskId();
        
        assertTrue(manager.failTask(taskId, "Test error"), "Should successfully fail waiting task");
        assertEquals(TaskQueueItem.TaskStatus.COMPLETED, task.getStatus(), "Failed task should be in COMPLETED status");
        assertTrue(manager.isWaitingQueueEmpty(), "Waiting queue should be empty");
    }
    
    @Test
    public void testGetNextWaitingTask() {
        TaskQueueItem task1 = manager.addTask("file1", "test1.txt", 1L);
        TaskQueueItem task2 = manager.addTask("file2", "test2.txt", 2L);
        
        TaskQueueItem next = manager.getNextWaitingTask();
        assertEquals(task1.getTaskId(), next.getTaskId(), "Should return first task in queue");
    }
    
    @Test
    public void testGetNextWaitingTaskReturnsNullWhenEmpty() {
        assertNull(manager.getNextWaitingTask(), "Should return null when waiting queue is empty");
    }
    
    @Test
    public void testIsWaitingQueueEmpty() {
        assertTrue(manager.isWaitingQueueEmpty(), "Waiting queue should be empty initially");
        
        manager.addTask("file1", "test.txt", 1L);
        assertFalse(manager.isWaitingQueueEmpty(), "Waiting queue should not be empty after adding task");
    }
    
    @Test
    public void testIsRunningQueueEmpty() {
        assertTrue(manager.isRunningQueueEmpty(), "Running queue should be empty initially");
        
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        manager.startTask(task.getTaskId());
        assertFalse(manager.isRunningQueueEmpty(), "Running queue should not be empty after starting task");
    }
    
    @Test
    public void testAreAllQueuesEmpty() {
        assertTrue(manager.areAllQueuesEmpty(), "All queues should be empty initially");
        
        manager.addTask("file1", "test.txt", 1L);
        assertFalse(manager.areAllQueuesEmpty(), "Queues should not be empty after adding task");
        
        TaskQueueItem task = manager.getNextWaitingTask();
        manager.startTask(task.getTaskId());
        assertFalse(manager.areAllQueuesEmpty(), "Queues should not be empty while task is running");
        
        manager.completeTask(task.getTaskId());
        assertTrue(manager.areAllQueuesEmpty(), "All queues should be empty after completing task");
    }
    
    @Test
    public void testGetTask() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        String taskId = task.getTaskId();
        
        TaskQueueItem retrieved = manager.getTask(taskId);
        assertNotNull(retrieved, "Should retrieve task by ID");
        assertEquals(taskId, retrieved.getTaskId(), "Retrieved task should match");
    }
    
    @Test
    public void testGetTaskByFileId() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        
        TaskQueueItem retrieved = manager.getTaskByFileId("file1");
        assertNotNull(retrieved, "Should retrieve task by fileId");
        assertEquals("file1", retrieved.getFileId(), "Retrieved task should have correct fileId");
    }
    
    @Test
    public void testGetTaskByFileIdReturnsNullWhenNotFound() {
        assertNull(manager.getTaskByFileId("nonexistent"), "Should return null for non-existent fileId");
    }
    
    @Test
    public void testCompleteTaskByFileId() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        manager.startTask(task.getTaskId());
        
        assertTrue(manager.completeTaskByFileId("file1"), "Should complete task by fileId");
        assertEquals(TaskQueueItem.TaskStatus.COMPLETED, task.getStatus(), "Task should be completed");
    }
    
    @Test
    public void testCompleteTaskByFileIdReturnsFalseWhenNotFound() {
        assertFalse(manager.completeTaskByFileId("nonexistent"), "Should return false for non-existent fileId");
    }
    
    @Test
    public void testGetWaitingTasks() {
        manager.addTask("file1", "test1.txt", 1L);
        manager.addTask("file2", "test2.txt", 2L);
        
        List<TaskQueueItem> waiting = manager.getWaitingTasks();
        assertEquals(2, waiting.size(), "Should return all waiting tasks");
    }
    
    @Test
    public void testGetRunningTasks() {
        TaskQueueItem task1 = manager.addTask("file1", "test1.txt", 1L);
        TaskQueueItem task2 = manager.addTask("file2", "test2.txt", 2L);
        manager.startTask(task1.getTaskId());
        manager.startTask(task2.getTaskId());
        
        List<TaskQueueItem> running = manager.getRunningTasks();
        assertEquals(2, running.size(), "Should return all running tasks");
    }
    
    @Test
    public void testGetCompletedTasks() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        manager.startTask(task.getTaskId());
        manager.completeTask(task.getTaskId());
        
        List<TaskQueueItem> completed = manager.getCompletedTasks();
        assertEquals(1, completed.size(), "Should return completed tasks");
        assertEquals(task.getTaskId(), completed.get(0).getTaskId(), "Should return correct completed task");
    }
    
    @Test
    public void testGetQueueStats() {
        manager.addTask("file1", "test1.txt", 1L);
        TaskQueueItem task2 = manager.addTask("file2", "test2.txt", 2L);
        manager.startTask(task2.getTaskId());
        manager.completeTask(task2.getTaskId());
        
        Map<String, Integer> stats = manager.getQueueStats();
        assertEquals(1, stats.get("waiting"), "Should have 1 waiting task");
        assertEquals(0, stats.get("running"), "Should have 0 running tasks");
        assertEquals(1, stats.get("completed"), "Should have 1 completed task");
    }
    
    @Test
    public void testCleanupOldCompletedTasks() {
        TaskQueueItem task = manager.addTask("file1", "test.txt", 1L);
        manager.startTask(task.getTaskId());
        manager.completeTask(task.getTaskId());
        
        // Set completed time to more than 1 hour ago
        task.setCompletedAt(System.currentTimeMillis() - (2 * 60 * 60 * 1000));
        
        manager.cleanupOldCompletedTasks();
        
        assertEquals(0, manager.getCompletedTasks().size(), "Old completed tasks should be cleaned up");
        assertNull(manager.getTask(task.getTaskId()), "Task should be removed from task map");
    }
}

