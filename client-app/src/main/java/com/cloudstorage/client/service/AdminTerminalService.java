package com.cloudstorage.client.service;

import com.jcraft.jsch.*;
import javafx.application.Platform;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Admin Terminal Service using JSCH for SSH access.
 * 
 * Provides full terminal access for admin users to manage containers and system.
 * Supports both localhost and remote domain/DNS access.
 */
public class AdminTerminalService {
    
    private JSch jsch;
    private Session session;
    private Channel channel;
    private PipedInputStream channelInputStream;
    private PipedOutputStream channelOutputStream;
    private PrintWriter writer;
    private BufferedReader reader;
    private boolean connected = false;
    
    // Configuration
    private String host;
    private int port;
    private String username;
    private String password;
    private boolean useSSH;
    
    /**
     * Initialize admin terminal service.
     * 
     * @param host Hostname or IP (localhost for local, domain/DNS for remote)
     * @param port SSH port (22 for remote, or local terminal)
     * @param username Username for SSH
     * @param password Password for SSH (or null for key-based auth)
     * @param useSSH Whether to use SSH (true) or local terminal (false)
     */
    public AdminTerminalService(String host, int port, String username, String password, boolean useSSH) {
        this.host = host;
        this.port = port;
        this.username = username;
        this.password = password;
        this.useSSH = useSSH;
        this.jsch = new JSch();
    }
    
    /**
     * Connect to terminal (SSH or local).
     */
    public boolean connect() {
        if (useSSH) {
            return connectSSH();
        } else {
            return connectLocal();
        }
    }
    
    /**
     * Connect via SSH using JSCH.
     */
    private boolean connectSSH() {
        try {
            session = jsch.getSession(username, host, port);
            
            // Set password if provided
            if (password != null && !password.isEmpty()) {
                session.setPassword(password);
            }
            
            // Disable strict host key checking (for development)
            Properties config = new Properties();
            config.put("StrictHostKeyChecking", "no");
            session.setConfig(config);
            
            // Connect with timeout
            session.connect(30000);
            
            // Open shell channel
            channel = session.openChannel("shell");
            
            // Set up input/output streams
            channelInputStream = new PipedInputStream();
            channelOutputStream = new PipedOutputStream();
            PipedInputStream localInputStream = new PipedInputStream(channelOutputStream);
            PipedOutputStream localOutputStream = new PipedOutputStream(channelInputStream);
            
            channel.setInputStream(localInputStream);
            channel.setOutputStream(localOutputStream);
            
            // Connect channel
            channel.connect();
            
            // Set up reader/writer
            writer = new PrintWriter(new OutputStreamWriter(localOutputStream, StandardCharsets.UTF_8), true);
            reader = new BufferedReader(new InputStreamReader(localInputStream, StandardCharsets.UTF_8));
            
            connected = true;
            return true;
            
        } catch (JSchException | IOException e) {
            System.err.println("Failed to connect via SSH: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }
    
    /**
     * Connect to local terminal (using ProcessBuilder).
     */
    private boolean connectLocal() {
        try {
            // Determine OS and create appropriate shell process
            String os = System.getProperty("os.name").toLowerCase();
            ProcessBuilder pb;
            
            if (os.contains("win")) {
                // Windows: use cmd.exe
                pb = new ProcessBuilder("cmd.exe");
            } else {
                // Unix/Linux/Mac: use /bin/bash or /bin/sh
                String shell = System.getenv("SHELL");
                if (shell == null || shell.isEmpty()) {
                    shell = "/bin/bash";
                }
                pb = new ProcessBuilder(shell);
            }
            
            pb.redirectErrorStream(true);
            Process process = pb.start();
            
            // Set up input/output streams
            channelInputStream = new PipedInputStream();
            channelOutputStream = new PipedOutputStream();
            
            // Create threads to handle process I/O
            Thread inputThread = new Thread(() -> {
                try {
                    BufferedReader processReader = new BufferedReader(
                            new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
                    String line;
                    while ((line = processReader.readLine()) != null && connected) {
                        channelOutputStream.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                        channelOutputStream.flush();
                    }
                    processReader.close();
                } catch (IOException e) {
                    if (connected) {
                        System.err.println("Error reading from process: " + e.getMessage());
                    }
                }
            });
            
            Thread outputThread = new Thread(() -> {
                try (PrintWriter processWriter = new PrintWriter(
                        new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8), true)) {
                    byte[] buffer = new byte[1024];
                    int bytesRead;
                    while ((bytesRead = channelInputStream.read(buffer)) != -1 && connected) {
                        String input = new String(buffer, 0, bytesRead, StandardCharsets.UTF_8);
                        processWriter.print(input);
                        processWriter.flush();
                    }
                } catch (IOException e) {
                    if (connected) {
                        System.err.println("Error writing to process: " + e.getMessage());
                    }
                }
            });
            
            inputThread.setDaemon(true);
            outputThread.setDaemon(true);
            inputThread.start();
            outputThread.start();
            
            writer = new PrintWriter(new OutputStreamWriter(channelOutputStream, StandardCharsets.UTF_8), true);
            reader = new BufferedReader(new InputStreamReader(channelInputStream, StandardCharsets.UTF_8));
            
            connected = true;
            return true;
            
        } catch (IOException e) {
            System.err.println("Failed to connect to local terminal: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }
    
    /**
     * Disconnect from terminal.
     */
    public void disconnect() {
        connected = false;
        
        try {
            if (writer != null) {
                writer.close();
            }
            if (reader != null) {
                reader.close();
            }
            if (channel != null && channel.isConnected()) {
                channel.disconnect();
            }
            if (session != null && session.isConnected()) {
                session.disconnect();
            }
            if (channelInputStream != null) {
                channelInputStream.close();
            }
            if (channelOutputStream != null) {
                channelOutputStream.close();
            }
        } catch (Exception e) {
            System.err.println("Error disconnecting: " + e.getMessage());
        }
    }
    
    /**
     * Send command to terminal.
     */
    public void sendCommand(String command) {
        if (connected && writer != null) {
            writer.println(command);
            writer.flush();
        }
    }
    
    /**
     * Read output from terminal (non-blocking).
     */
    public String readOutput() {
        if (connected && reader != null) {
            try {
                if (reader.ready()) {
                    return reader.readLine();
                }
            } catch (IOException e) {
                System.err.println("Error reading output: " + e.getMessage());
            }
        }
        return null;
    }
    
    /**
     * Check if connected.
     */
    public boolean isConnected() {
        return connected;
    }
    
    /**
     * Create and configure a TextArea for terminal display with keyboard handling.
     * This method sets up real-time command execution and output display.
     */
    public void setupTerminalUI(TextArea terminalArea) {
        terminalArea.setEditable(true);
        terminalArea.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 12px;");
        
        // Handle keyboard input - send commands when Enter is pressed
        terminalArea.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER && connected) {
                String text = terminalArea.getText();
                int caretPos = terminalArea.getCaretPosition();
                
                // Find the last line (command to execute)
                int lastNewline = text.lastIndexOf('\n', caretPos - 1);
                String command = lastNewline >= 0 ? 
                    text.substring(lastNewline + 1, caretPos).trim() : 
                    text.substring(0, caretPos).trim();
                
                if (command.length() > 0) {
                    // Send command to terminal
                    sendCommand(command);
                    // Add newline after command
                    Platform.runLater(() -> {
                        terminalArea.appendText("\n");
                    });
                }
            }
        });
        
        // Start thread to read output and update UI in real-time
        Thread outputThread = new Thread(() -> {
            StringBuilder buffer = new StringBuilder();
            while (connected) {
                try {
                    String output = readOutput();
                    if (output != null) {
                        buffer.append(output);
                        // Send accumulated output to UI
                        String finalOutput = buffer.toString();
                        Platform.runLater(() -> {
                            terminalArea.appendText(finalOutput);
                            terminalArea.setScrollTop(Double.MAX_VALUE);
                        });
                        buffer.setLength(0);
                    }
                    Thread.sleep(100); // Check for output every 100ms
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    if (connected) {
                        System.err.println("Error reading terminal output: " + e.getMessage());
                    }
                }
            }
        });
        outputThread.setDaemon(true);
        outputThread.start();
    }
}
