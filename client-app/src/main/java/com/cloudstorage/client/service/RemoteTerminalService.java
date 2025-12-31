package com.cloudstorage.client.service;

import com.jcraft.jsch.*;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.util.Properties;

/**
 * Remote terminal service using JSch for SSH access to containers.
 * Allows users to remotely access containers and execute commands.
 */
public class RemoteTerminalService {
    
    private Session session;
    private Channel channel;
    private InputStream inputStream;
    private OutputStream outputStream;
    private int connectionPort;
    
    /**
     * Connect to a remote container via SSH.
     * 
     * @param host Hostname or IP address
     * @param port SSH port (default: 22)
     * @param username Username for SSH connection
     * @param password Password for SSH connection
     * @return true if connection successful
     */
    public boolean connect(String host, int port, String username, String password) {
        this.connectionPort = port;
        try {
            JSch jsch = new JSch();
            session = jsch.getSession(username, host, port);
            session.setPassword(password);
            
            // Disable strict host key checking (for development)
            Properties config = new Properties();
            config.put("StrictHostKeyChecking", "no");
            session.setConfig(config);
            
            session.connect(30000); // 30 second timeout
            
            // Open shell channel
            channel = session.openChannel("shell");
            try {
                inputStream = channel.getInputStream();
                outputStream = channel.getOutputStream();
            } catch (java.io.IOException e) {
                System.err.println("Failed to get input/output streams: " + e.getMessage());
                return false;
            }
            channel.connect();
            
            return true;
        } catch (JSchException e) {
            System.err.println("Failed to connect to remote container: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Execute a command on the remote container.
     * 
     * @param command Command to execute
     * @return Command output
     */
    public String executeCommand(String command) {
        if (channel == null || !channel.isConnected()) {
            return "Error: Not connected to remote container";
        }
        
        try {
            // Send command
            PrintWriter writer = new PrintWriter(outputStream, true);
            writer.println(command);
            writer.flush();
            
            // Read output
            StringBuilder output = new StringBuilder();
            byte[] buffer = new byte[1024];
            int bytesRead;
            
            // Wait a bit for output
            Thread.sleep(500);
            
            while (inputStream.available() > 0) {
                bytesRead = inputStream.read(buffer);
                if (bytesRead > 0) {
                    output.append(new String(buffer, 0, bytesRead));
                }
            }
            
            return output.toString();
        } catch (Exception e) {
            return "Error executing command: " + e.getMessage();
        }
    }
    
    /**
     * Check if connected to remote container.
     */
    public boolean isConnected() {
        return session != null && session.isConnected() && 
               channel != null && channel.isConnected();
    }
    
    /**
     * Disconnect from remote container.
     */
    public void disconnect() {
        if (channel != null && channel.isConnected()) {
            channel.disconnect();
        }
        if (session != null && session.isConnected()) {
            session.disconnect();
        }
    }
    
    /**
     * Get connection info.
     */
    public String getConnectionInfo() {
        if (session != null && session.isConnected()) {
            return "Connected to " + session.getHost() + ":" + connectionPort + 
                   " as " + session.getUserName();
        }
        return "Not connected";
    }
}
