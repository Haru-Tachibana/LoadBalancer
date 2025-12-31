package com.cloudstorage.client.service;

import javafx.application.Platform;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Real Terminal Emulator - Provides a proper terminal interface embedded in JavaFX.
 * Handles character-by-character input/output like a real terminal.
 */
public class RealTerminalEmulator {
    
    private TextArea terminalArea;
    private Process process;
    private PrintWriter processWriter;
    private BufferedReader processReader;
    private Thread outputReaderThread;
    private AtomicBoolean isRunning = new AtomicBoolean(false);
    private AtomicInteger currentPromptPosition = new AtomicInteger(0);
    private String currentPrompt = "";
    
    /**
     * Initialize terminal emulator with a TextArea.
     */
    public RealTerminalEmulator(TextArea terminalArea) {
        this.terminalArea = terminalArea;
        setupTerminalArea();
    }
    
    /**
     * Setup terminal TextArea with proper styling and behavior.
     */
    private void setupTerminalArea() {
        terminalArea.setEditable(true);
        terminalArea.setStyle(
            "-fx-font-family: 'Courier New', 'Consolas', 'Monaco', monospace; " +
            "-fx-font-size: 13px; " +
            "-fx-background-color: #000000; " +
            "-fx-text-fill: #00ff00; " +
            "-fx-control-inner-background: #000000; " +
            "-fx-highlight-fill: #333333; " +
            "-fx-highlight-text-fill: #00ff00;"
        );
        
        // Handle keyboard input
        terminalArea.setOnKeyPressed(this::handleKeyPress);
        terminalArea.setOnKeyTyped(this::handleKeyTyped);
    }
    
    /**
     * Start the terminal with a shell process.
     */
    public boolean start() {
        if (isRunning.get()) {
            return true; // Already running
        }
        
        try {
            // Determine shell based on OS
            String os = System.getProperty("os.name").toLowerCase();
            ProcessBuilder pb;
            
            if (os.contains("win")) {
                pb = new ProcessBuilder("cmd.exe");
            } else {
                String shell = System.getenv("SHELL");
                if (shell == null || shell.isEmpty()) {
                    shell = "/bin/bash";
                }
                pb = new ProcessBuilder(shell);
            }
            
            // Set up environment
            pb.environment().put("TERM", "xterm-256color");
            pb.redirectErrorStream(true);
            
            // Start process
            process = pb.start();
            
            // Set up streams
            processWriter = new PrintWriter(
                new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8), true);
            processReader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
            
            // Start output reader thread
            startOutputReader();
            
            isRunning.set(true);
            
            // Send initial message
            Platform.runLater(() -> {
                terminalArea.appendText("Terminal connected. Type commands below.\n");
                updatePrompt();
            });
            
            return true;
            
        } catch (IOException e) {
            System.err.println("Failed to start terminal: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }
    
    /**
     * Stop the terminal.
     */
    public void stop() {
        if (!isRunning.get()) {
            return;
        }
        
        isRunning.set(false);
        
        try {
            if (processWriter != null) {
                processWriter.close();
            }
            if (processReader != null) {
                processReader.close();
            }
            if (process != null && process.isAlive()) {
                process.destroy();
            }
            if (outputReaderThread != null && outputReaderThread.isAlive()) {
                outputReaderThread.interrupt();
            }
        } catch (Exception e) {
            System.err.println("Error stopping terminal: " + e.getMessage());
        }
        
        Platform.runLater(() -> {
            terminalArea.appendText("\n\n=== Terminal disconnected ===\n");
        });
    }
    
    /**
     * Reconnect the terminal.
     */
    public boolean reconnect() {
        stop();
        try {
            Thread.sleep(500); // Brief pause before reconnecting
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return start();
    }
    
    /**
     * Start thread to read process output character-by-character for real-time display.
     */
    private void startOutputReader() {
        outputReaderThread = new Thread(() -> {
            char[] buffer = new char[1024];
            
            while (isRunning.get() && process != null && process.isAlive()) {
                try {
                    int bytesRead = processReader.read(buffer, 0, buffer.length);
                    if (bytesRead > 0) {
                        String output = new String(buffer, 0, bytesRead);
                        
                        // Append output immediately (character-by-character for real-time feel)
                        Platform.runLater(() -> {
                            terminalArea.appendText(output);
                            
                            // Update prompt position when we see a prompt
                            String fullText = terminalArea.getText();
                            int lastPromptIndex = fullText.lastIndexOf("$ ");
                            if (lastPromptIndex >= 0) {
                                // Set prompt position to after the "$ "
                                currentPromptPosition.set(lastPromptIndex + 2);
                            } else {
                                // No prompt found yet, set to end
                                currentPromptPosition.set(fullText.length());
                            }
                            
                            // Move cursor to end
                            terminalArea.positionCaret(terminalArea.getText().length());
                            terminalArea.setScrollTop(Double.MAX_VALUE);
                        });
                    } else if (bytesRead == -1) {
                        // End of stream
                        break;
                    }
                } catch (IOException e) {
                    if (isRunning.get()) {
                        System.err.println("Error reading terminal output: " + e.getMessage());
                    }
                    break;
                }
            }
        });
        
        outputReaderThread.setDaemon(true);
        outputReaderThread.start();
    }
    
    /**
     * Handle key press events.
     */
    private void handleKeyPress(KeyEvent event) {
        if (!isRunning.get()) {
            return;
        }
        
        int caretPos = terminalArea.getCaretPosition();
        int promptPos = currentPromptPosition.get();
        
        // Only allow editing after the prompt
        if (caretPos < promptPos) {
            terminalArea.positionCaret(promptPos);
            event.consume();
            return;
        }
        
        // Handle special keys
        if (event.getCode() == KeyCode.ENTER) {
            event.consume();
            handleEnterKey();
        } else if (event.getCode() == KeyCode.BACK_SPACE) {
            if (caretPos <= promptPos) {
                event.consume(); // Prevent deleting prompt
            }
        } else if (event.getCode() == KeyCode.UP || event.getCode() == KeyCode.DOWN) {
            // Could implement command history here
            event.consume();
        } else if (event.getCode() == KeyCode.LEFT || event.getCode() == KeyCode.RIGHT) {
            // Allow normal cursor movement
            if (caretPos < promptPos) {
                terminalArea.positionCaret(promptPos);
                event.consume();
            }
        }
    }
    
    /**
     * Handle key typed events.
     * Send characters to shell immediately for real terminal behavior.
     * The shell will echo them back, so we don't insert them in TextArea.
     */
    private void handleKeyTyped(KeyEvent event) {
        if (!isRunning.get()) {
            event.consume();
            return;
        }
        
        int caretPos = terminalArea.getCaretPosition();
        int promptPos = currentPromptPosition.get();
        
        // Prevent typing before prompt
        if (caretPos < promptPos) {
            terminalArea.positionCaret(promptPos);
            event.consume();
            return;
        }
        
        // Get the character
        String character = event.getCharacter();
        if (character != null && !character.isEmpty() && character.charAt(0) != '\r') {
            // Send character to shell immediately (shell will echo it back)
            if (processWriter != null) {
                processWriter.print(character);
                processWriter.flush();
            }
            // Don't let TextArea insert it - shell will echo it back
            event.consume();
        }
    }
    
    /**
     * Handle Enter key - execute command.
     */
    private void handleEnterKey() {
        // Just send newline to shell - shell will handle command execution
        // All characters were already sent via handleKeyTyped
        if (processWriter != null) {
            processWriter.print("\n");
            processWriter.flush();
        }
        
        // Shell will echo back the newline and execute the command
        // We don't need to do anything here - output reader will handle it
    }
    
    /**
     * Update prompt position marker.
     * Note: The actual prompt comes from the shell, we just track its position.
     */
    private void updatePrompt() {
        // Get current directory for prompt - use system properties
        // The actual prompt will come from the shell output
        String user = System.getProperty("user.name");
        String hostname = "localhost";
        try {
            hostname = java.net.InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            // Use default
        }
        
        String home = System.getProperty("user.home");
        String pwd = System.getProperty("user.dir");
        String displayDir = pwd.equals(home) ? "~" : 
            (pwd.startsWith(home) ? "~" + pwd.substring(home.length()) : pwd);
        
        currentPrompt = user + "@" + hostname + ":" + displayDir + "$ ";
        
        // Update prompt position - set to current end of text
        // The shell will output its own prompt, we just track where it is
        String text = terminalArea.getText();
        int newPromptPos = text.length();
        
        // Only append our prompt if shell hasn't output one yet
        // (This is mainly for initial connection)
        if (!text.contains("$ ") || text.endsWith("\n")) {
            terminalArea.appendText(currentPrompt);
            newPromptPos = terminalArea.getText().length();
        } else {
            // Find the last prompt position
            int lastPrompt = text.lastIndexOf("$ ");
            if (lastPrompt >= 0) {
                newPromptPos = lastPrompt + 2; // Position after "$ "
            }
        }
        
        currentPromptPosition.set(newPromptPos);
        terminalArea.positionCaret(terminalArea.getText().length());
        terminalArea.setScrollTop(Double.MAX_VALUE);
    }
    
    /**
     * Send a command programmatically.
     */
    public void sendCommand(String command) {
        if (isRunning.get() && processWriter != null) {
            processWriter.println(command);
            processWriter.flush();
            
            Platform.runLater(() -> {
                terminalArea.appendText(command + "\n");
                updatePrompt();
            });
        }
    }
    
    /**
     * Check if terminal is running.
     */
    public boolean isRunning() {
        return isRunning.get();
    }
    
    /**
     * Clear terminal screen.
     */
    public void clear() {
        Platform.runLater(() -> {
            terminalArea.clear();
            currentPromptPosition.set(0);
            updatePrompt();
        });
    }
}
