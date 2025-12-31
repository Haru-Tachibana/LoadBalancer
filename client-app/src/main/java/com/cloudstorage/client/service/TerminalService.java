package com.cloudstorage.client.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Terminal command simulation service.
 * Simulates basic terminal commands for file operations.
 */
public class TerminalService {
    
    private final Map<String, String> environment;
    private String currentDirectory;
    
    public TerminalService() {
        this.environment = new ConcurrentHashMap<>();
        this.currentDirectory = System.getProperty("user.home");
        initializeEnvironment();
    }
    
    /**
     * Initialize environment variables.
     */
    private void initializeEnvironment() {
        environment.put("HOME", System.getProperty("user.home"));
        environment.put("USER", System.getProperty("user.name"));
        environment.put("PWD", currentDirectory);
    }
    
    /**
     * Execute a terminal command.
     * 
     * @param command The command to execute
     * @return CommandResult with output and exit code
     */
    public CommandResult executeCommand(String command) {
        if (command == null || command.trim().isEmpty()) {
            return new CommandResult("", 0, "Empty command");
        }
        
        String[] parts = command.trim().split("\\s+");
        String cmd = parts[0].toLowerCase();
        String[] args = parts.length > 1 ? Arrays.copyOfRange(parts, 1, parts.length) : new String[0];
        
        try {
            switch (cmd) {
                case "ls":
                case "dir":
                    return executeLs(args);
                case "cd":
                    return executeCd(args);
                case "pwd":
                    return executePwd();
                case "cat":
                    return executeCat(args);
                case "mkdir":
                    return executeMkdir(args);
                case "rm":
                case "del":
                    return executeRm(args);
                case "echo":
                    return executeEcho(args);
                case "env":
                    return executeEnv();
                case "clear":
                case "cls":
                    return new CommandResult("", 0, ""); // Clear handled by UI
                case "help":
                case "man":
                    return executeHelp();
                case "mv":
                    return executeMv(args);
                case "cp":
                    return executeCp(args);
                case "ps":
                    return executePs(args);
                case "whoami":
                    return executeWhoami();
                case "tree":
                    return executeTree(args);
                case "nano":
                    return executeNano(args);
                case "xterm":
                case "terminal":
                case "open-terminal":
                    return executeOpenTerminal(args);
                default:
                    return new CommandResult("", 1, cmd + ": command not found");
            }
        } catch (Exception e) {
            return new CommandResult("", 1, "Error: " + e.getMessage());
        }
    }
    
    /**
     * List directory contents (ls/dir) - Linux-style with options.
     */
    private CommandResult executeLs(String[] args) {
        try {
            boolean longFormat = false;
            boolean showAll = false;
            Path dir = Paths.get(currentDirectory);
            
            // Parse arguments
            for (String arg : args) {
                if (arg.startsWith("-")) {
                    if (arg.contains("l")) longFormat = true;
                    if (arg.contains("a")) showAll = true;
                } else {
                    dir = resolvePath(arg);
                }
            }
            
            // Make final for lambda
            final boolean finalLongFormat = longFormat;
            final boolean finalShowAll = showAll;
            final Path finalDir = dir;
            
            if (!Files.exists(dir)) {
                return new CommandResult("", 1, "ls: cannot access '" + dir + "': No such file or directory");
            }
            
            if (!Files.isDirectory(dir)) {
                return new CommandResult("", 1, "ls: cannot access '" + dir + "': Not a directory");
            }
            
            StringBuilder output = new StringBuilder();
            
            try {
                if (finalLongFormat) {
                    // Long format: permissions, size, date, name
                    Files.list(finalDir).sorted().forEach(path -> {
                        try {
                            String name = path.getFileName().toString();
                            if (!finalShowAll && name.startsWith(".")) {
                                return; // Skip hidden files unless -a
                            }
                            
                            boolean isDir = Files.isDirectory(path);
                            String perms = isDir ? "d---------" : "-rw-r--r--";
                            long size = isDir ? 0 : Files.size(path);
                            String date = new java.text.SimpleDateFormat("MMM dd HH:mm")
                                .format(new java.util.Date(Files.getLastModifiedTime(path).toMillis()));
                            
                            output.append(String.format("%s %10d %s %s%s\n", 
                                perms, size, date, name, isDir ? "/" : ""));
                        } catch (IOException e) {
                            output.append(path.getFileName()).append(" (error)\n");
                        }
                    });
                } else {
                    // Simple format
                    Files.list(finalDir).sorted().forEach(path -> {
                        String name = path.getFileName().toString();
                        if (!finalShowAll && name.startsWith(".")) {
                            return; // Skip hidden files unless -a
                        }
                        
                        if (Files.isDirectory(path)) {
                            output.append(name).append("/\n");
                        } else {
                            output.append(name).append("\n");
                        }
                    });
                }
            } catch (IOException ioEx) {
                return new CommandResult("", 1, "ls: cannot access directory: " + ioEx.getMessage());
            }
            
            return new CommandResult(output.toString(), 0, "");
        } catch (Exception ex) {
            return new CommandResult("", 1, "ls: " + ex.getMessage());
        }
    }
    
    /**
     * Change directory (cd) - Linux-style with ~ support.
     */
    private CommandResult executeCd(String[] args) {
        if (args.length == 0 || (args.length == 1 && args[0].equals("~"))) {
            currentDirectory = environment.get("HOME");
            environment.put("PWD", currentDirectory);
            return new CommandResult("", 0, "");
        }
        
        try {
            String target = args[0];
            // Handle ~ expansion
            if (target.startsWith("~")) {
                String home = environment.get("HOME");
                if (target.length() == 1) {
                    target = home;
                } else {
                    target = home + target.substring(1);
                }
            }
            
            Path newDir = resolvePath(target);
            
            if (!Files.exists(newDir)) {
                return new CommandResult("", 1, "cd: no such file or directory: " + args[0]);
            }
            
            if (!Files.isDirectory(newDir)) {
                return new CommandResult("", 1, "cd: not a directory: " + args[0]);
            }
            
            currentDirectory = newDir.toAbsolutePath().normalize().toString();
            environment.put("PWD", currentDirectory);
            return new CommandResult("", 0, "");
        } catch (Exception e) {
            return new CommandResult("", 1, "cd: " + e.getMessage());
        }
    }
    
    /**
     * Print working directory (pwd).
     */
    private CommandResult executePwd() {
        return new CommandResult(currentDirectory + "\n", 0, "");
    }
    
    /**
     * Display file contents (cat).
     */
    private CommandResult executeCat(String[] args) {
        if (args.length == 0) {
            return new CommandResult("", 1, "Usage: cat <file>");
        }
        
        try {
            Path file = resolvePath(args[0]);
            
            if (!Files.exists(file)) {
                return new CommandResult("", 1, "File not found: " + file);
            }
            
            if (Files.isDirectory(file)) {
                return new CommandResult("", 1, "Is a directory: " + file);
            }
            
            // Read first 1000 lines to avoid huge output
            List<String> lines = Files.readAllLines(file);
            int maxLines = Math.min(1000, lines.size());
            StringBuilder output = new StringBuilder();
            for (int i = 0; i < maxLines; i++) {
                output.append(lines.get(i)).append("\n");
            }
            if (lines.size() > maxLines) {
                output.append("... (").append(lines.size() - maxLines).append(" more lines)\n");
            }
            
            return new CommandResult(output.toString(), 0, "");
        } catch (IOException e) {
            return new CommandResult("", 1, "Error reading file: " + e.getMessage());
        }
    }
    
    /**
     * Create directory (mkdir).
     */
    private CommandResult executeMkdir(String[] args) {
        if (args.length == 0) {
            return new CommandResult("", 1, "Usage: mkdir <directory>");
        }
        
        try {
            Path dir = resolvePath(args[0]);
            Files.createDirectories(dir);
            return new CommandResult("", 0, "");
        } catch (IOException e) {
            return new CommandResult("", 1, "Error creating directory: " + e.getMessage());
        }
    }
    
    /**
     * Remove file or directory (rm/del).
     */
    private CommandResult executeRm(String[] args) {
        if (args.length == 0) {
            return new CommandResult("", 1, "Usage: rm <file>");
        }
        
        try {
            Path path = resolvePath(args[0]);
            
            if (!Files.exists(path)) {
                return new CommandResult("", 1, "File not found: " + path);
            }
            
            if (Files.isDirectory(path)) {
                // Recursive delete for directories
                deleteDirectory(path);
            } else {
                Files.delete(path);
            }
            
            return new CommandResult("", 0, "");
        } catch (IOException e) {
            return new CommandResult("", 1, "Error deleting: " + e.getMessage());
        }
    }
    
    /**
     * Recursively delete directory.
     */
    private void deleteDirectory(Path dir) throws IOException {
        Files.walk(dir)
            .sorted((a, b) -> b.compareTo(a)) // Delete files before directories
            .forEach(path -> {
                try {
                    Files.delete(path);
                } catch (IOException e) {
                    // Ignore errors during deletion
                }
            });
    }
    
    /**
     * Echo command (print arguments).
     */
    private CommandResult executeEcho(String[] args) {
        String output = String.join(" ", args) + "\n";
        return new CommandResult(output, 0, "");
    }
    
    /**
     * Display environment variables (env).
     */
    private CommandResult executeEnv() {
        StringBuilder output = new StringBuilder();
        environment.forEach((key, value) -> {
            output.append(key).append("=").append(value).append("\n");
        });
        return new CommandResult(output.toString(), 0, "");
    }
    
    /**
     * Display help message - Linux-style.
     */
    private CommandResult executeHelp() {
        String help = """
            Available commands (Linux-style):
            ls [-la] [dir]  - List directory contents
                              -l: long format, -a: show hidden files
            cd [dir]        - Change directory (cd ~ for home)
            pwd             - Print working directory
            cat <file>      - Display file contents
            mkdir [-p] <dir> - Create directory (-p: create parents)
            rm [-r] <file>  - Remove file or directory (-r: recursive)
            mv <src> <dst>  - Move/rename file or directory
            cp [-r] <src> <dst> - Copy file or directory (-r: recursive)
            ps [options]    - List running processes
            whoami          - Display current username
            tree [dir]      - Display directory tree structure
            nano <file>     - Open file in nano editor
            xterm           - Launch external terminal window (cross-platform)
            terminal        - Alias for xterm
            open-terminal   - Alias for xterm
            echo <text>     - Print text
            env             - Display environment variables
            clear           - Clear terminal screen
            help            - Show this help message
            
            Examples:
              ls -la        - List all files in long format
              cd ~          - Go to home directory
              mkdir -p a/b/c - Create nested directories
              rm -r folder  - Remove directory recursively
              mv file.txt newname.txt - Rename file
              cp -r dir1 dir2 - Copy directory recursively
              ps aux        - List all processes
              tree          - Show directory tree
              nano file.txt - Edit file with nano
            """;
        return new CommandResult(help, 0, "");
    }
    
    /**
     * Move/rename file or directory (mv) using ProcessBuilder.
     */
    private CommandResult executeMv(String[] args) {
        if (args.length < 2) {
            return new CommandResult("", 1, "Usage: mv <source> <destination>");
        }
        
        try {
            Path source = resolvePath(args[0]);
            Path dest = resolvePath(args[args.length - 1]);
            
            if (!Files.exists(source)) {
                return new CommandResult("", 1, "mv: cannot stat '" + args[0] + "': No such file or directory");
            }
            
            // Use ProcessBuilder to execute mv command
            ProcessBuilder pb = new ProcessBuilder("mv", source.toString(), dest.toString());
            pb.directory(new java.io.File(currentDirectory));
            Process process = pb.start();
            
            StringBuilder errorOutput = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    errorOutput.append(line).append("\n");
                }
            }
            
            int exitCode = process.waitFor();
            if (exitCode == 0) {
                return new CommandResult("", 0, "");
            } else {
                return new CommandResult("", exitCode, errorOutput.toString().trim());
            }
        } catch (Exception e) {
            // Fallback to Java NIO if ProcessBuilder fails
            try {
                Path source = resolvePath(args[0]);
                Path dest = resolvePath(args[args.length - 1]);
                Files.move(source, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return new CommandResult("", 0, "");
            } catch (IOException ioEx) {
                return new CommandResult("", 1, "mv: " + ioEx.getMessage());
            }
        }
    }
    
    /**
     * Copy file or directory (cp) using ProcessBuilder.
     */
    private CommandResult executeCp(String[] args) {
        if (args.length < 2) {
            return new CommandResult("", 1, "Usage: cp <source> <destination>");
        }
        
        try {
            Path source = resolvePath(args[0]);
            Path dest = resolvePath(args[args.length - 1]);
            
            if (!Files.exists(source)) {
                return new CommandResult("", 1, "cp: cannot stat '" + args[0] + "': No such file or directory");
            }
            
            // Use ProcessBuilder to execute cp command
            boolean recursive = false;
            List<String> cmdArgs = new java.util.ArrayList<>();
            cmdArgs.add("cp");
            
            // Check for -r flag
            if (args.length > 2 && args[0].equals("-r")) {
                cmdArgs.add("-r");
                recursive = true;
            }
            
            cmdArgs.add(source.toString());
            cmdArgs.add(dest.toString());
            
            ProcessBuilder pb = new ProcessBuilder(cmdArgs);
            pb.directory(new java.io.File(currentDirectory));
            Process process = pb.start();
            
            StringBuilder errorOutput = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    errorOutput.append(line).append("\n");
                }
            }
            
            int exitCode = process.waitFor();
            if (exitCode == 0) {
                return new CommandResult("", 0, "");
            } else {
                return new CommandResult("", exitCode, errorOutput.toString().trim());
            }
        } catch (Exception e) {
            // Fallback to Java NIO if ProcessBuilder fails
            try {
                Path source = resolvePath(args[0]);
                Path dest = resolvePath(args[args.length - 1]);
                
                if (Files.isDirectory(source)) {
                    // Recursive copy for directories
                    copyDirectory(source, dest);
                } else {
                    Files.copy(source, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                return new CommandResult("", 0, "");
            } catch (IOException ioEx) {
                return new CommandResult("", 1, "cp: " + ioEx.getMessage());
            }
        }
    }
    
    /**
     * Recursively copy directory.
     */
    private void copyDirectory(Path source, Path dest) throws IOException {
        Files.walk(source).forEach(sourcePath -> {
            try {
                Path targetPath = dest.resolve(source.relativize(sourcePath));
                if (Files.isDirectory(sourcePath)) {
                    Files.createDirectories(targetPath);
                } else {
                    Files.copy(sourcePath, targetPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
    }
    
    /**
     * List running processes (ps) using ProcessBuilder.
     */
    private CommandResult executePs(String[] args) {
        try {
            List<String> cmdArgs = new java.util.ArrayList<>();
            cmdArgs.add("ps");
            
            // Add common ps options
            if (args.length > 0 && args[0].startsWith("-")) {
                cmdArgs.addAll(Arrays.asList(args));
            } else {
                // Default: ps aux on Unix, tasklist on Windows
                String os = System.getProperty("os.name").toLowerCase();
                if (os.contains("win")) {
                    cmdArgs.clear();
                    cmdArgs.add("tasklist");
                } else {
                    cmdArgs.add("aux");
                }
            }
            
            ProcessBuilder pb = new ProcessBuilder(cmdArgs);
            Process process = pb.start();
            
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }
            
            int exitCode = process.waitFor();
            return new CommandResult(output.toString(), exitCode, "");
        } catch (Exception e) {
            return new CommandResult("", 1, "ps: " + e.getMessage());
        }
    }
    
    /**
     * Display current user (whoami) using ProcessBuilder.
     */
    private CommandResult executeWhoami() {
        try {
            ProcessBuilder pb = new ProcessBuilder("whoami");
            Process process = pb.start();
            
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }
            
            int exitCode = process.waitFor();
            if (exitCode == 0) {
                return new CommandResult(output.toString(), 0, "");
            } else {
                // Fallback to system property
                return new CommandResult(System.getProperty("user.name") + "\n", 0, "");
            }
        } catch (Exception e) {
            // Fallback to system property
            return new CommandResult(System.getProperty("user.name") + "\n", 0, "");
        }
    }
    
    /**
     * Display directory tree (tree) using ProcessBuilder.
     */
    private CommandResult executeTree(String[] args) {
        try {
            Path dir = currentDirectory != null ? Paths.get(currentDirectory) : Paths.get(".");
            
            if (args.length > 0 && !args[0].startsWith("-")) {
                dir = resolvePath(args[0]);
            }
            
            if (!Files.exists(dir) || !Files.isDirectory(dir)) {
                return new CommandResult("", 1, "tree: " + dir + ": No such file or directory");
            }
            
            // Try to use system tree command first
            try {
                ProcessBuilder pb = new ProcessBuilder("tree", dir.toString());
                Process process = pb.start();
                
                StringBuilder output = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        output.append(line).append("\n");
                    }
                }
                
                int exitCode = process.waitFor();
                if (exitCode == 0) {
                    return new CommandResult(output.toString(), 0, "");
                }
            } catch (Exception e) {
                // Fall through to Java implementation
            }
            
            // Fallback: Java implementation of tree
            StringBuilder output = new StringBuilder();
            output.append(dir.getFileName()).append("\n");
            buildTree(dir, output, "", true);
            return new CommandResult(output.toString(), 0, "");
        } catch (Exception e) {
            return new CommandResult("", 1, "tree: " + e.getMessage());
        }
    }
    
    /**
     * Build tree structure recursively.
     */
    private void buildTree(Path dir, StringBuilder output, String prefix, boolean isLast) {
        try {
            List<Path> entries = Files.list(dir)
                .sorted()
                .filter(p -> {
                    try {
                        return !Files.isHidden(p) || p.getFileName().toString().startsWith(".");
                    } catch (IOException e) {
                        return true;
                    }
                })
                .limit(50) // Limit to 50 entries per directory
                .toList();
            
            for (int i = 0; i < entries.size(); i++) {
                Path entry = entries.get(i);
                boolean isLastEntry = (i == entries.size() - 1);
                String name = entry.getFileName().toString();
                
                output.append(prefix).append(isLast ? "└── " : "├── ").append(name);
                if (Files.isDirectory(entry)) {
                    output.append("/\n");
                    String newPrefix = prefix + (isLast ? "    " : "│   ");
                    buildTree(entry, output, newPrefix, isLastEntry);
                } else {
                    output.append("\n");
                }
            }
        } catch (IOException e) {
            output.append(prefix).append("    [error reading directory]\n");
        }
    }
    
    /**
     * Open file in nano editor (nano) using ProcessBuilder.
     */
    private CommandResult executeNano(String[] args) {
        if (args.length == 0) {
            return new CommandResult("", 1, "Usage: nano <file>");
        }
        
        try {
            Path file = resolvePath(args[0]);
            
            // Create file if it doesn't exist
            if (!Files.exists(file)) {
                Files.createFile(file);
            }
            
            // Try to use system nano command
            try {
                ProcessBuilder pb = new ProcessBuilder("nano", file.toString());
                pb.inheritIO(); // Connect to terminal
                Process process = pb.start();
                int exitCode = process.waitFor();
                
                if (exitCode == 0) {
                    return new CommandResult("File saved: " + file + "\n", 0, "");
                } else {
                    return new CommandResult("", exitCode, "nano: Editor closed");
                }
            } catch (Exception e) {
                // Fallback: Open with system default editor
                if (java.awt.Desktop.isDesktopSupported()) {
                    java.awt.Desktop.getDesktop().edit(file.toFile());
                    return new CommandResult("Opened " + file + " in default editor\n", 0, "");
                } else {
                    return new CommandResult("", 1, "nano: Editor not available. Please install nano or use a different editor.");
                }
            }
        } catch (Exception e) {
            return new CommandResult("", 1, "nano: " + e.getMessage());
        }
    }
    
    /**
     * Launch external terminal window (xterm/terminal/open-terminal) - Cross-platform.
     * Supports Windows (cmd), macOS (Terminal.app), and Linux (terminator/gnome-terminal/xterm).
     */
    private CommandResult executeOpenTerminal(String[] args) {
        try {
            String os = System.getProperty("os.name").toLowerCase();
            ProcessBuilder pb;
            
            if (os.contains("win")) {
                // Windows: Launch cmd.exe
                pb = new ProcessBuilder("cmd", "/c", "start");
            } else if (os.contains("mac")) {
                // macOS: Launch Terminal.app
                pb = new ProcessBuilder("open", "-a", "Terminal");
            } else {
                // Linux: Try terminator, then gnome-terminal, then xterm
                pb = new ProcessBuilder("bash", "-lc", 
                    "command -v terminator >/dev/null && terminator || " +
                    "command -v gnome-terminal >/dev/null && gnome-terminal || " +
                    "command -v xterm >/dev/null && xterm || " +
                    "command -v konsole >/dev/null && konsole || " +
                    "echo 'No terminal emulator found. Please install terminator, gnome-terminal, xterm, or konsole.'");
                
                // Ensure X display is available for Linux
                String display = System.getenv("DISPLAY");
                if (display != null && !display.isEmpty()) {
                    pb.environment().put("DISPLAY", display);
                }
            }
            
            // Set working directory to current directory
            pb.directory(new java.io.File(currentDirectory));
            
            // Inherit IO to connect to terminal
            pb.inheritIO();
            
            // Start process (don't wait for it to finish - terminal should stay open)
            Process process = pb.start();
            
            // Verify process started successfully
            // Give it a small moment to start, then check if it's still alive or has exited with error
            try {
                Thread.sleep(100); // Brief pause to allow process to start
                if (!process.isAlive() && process.exitValue() != 0) {
                    return new CommandResult("", 1, "Terminal process exited with error code: " + process.exitValue());
                }
            } catch (IllegalThreadStateException e) {
                // Process is still running, which is expected for terminal launchers
                // This is good - the terminal window should stay open
            }
            
            // Don't wait for the process - let it run in background
            // The terminal window should remain open independently
            return new CommandResult("Terminal launched successfully\n", 0, "");
            
        } catch (Exception e) {
            return new CommandResult("", 1, "Failed to launch terminal: " + e.getMessage());
        }
    }
    
    /**
     * Resolve path relative to current directory.
     */
    private Path resolvePath(String pathStr) {
        Path path = Paths.get(pathStr);
        if (path.isAbsolute()) {
            return path.normalize();
        } else {
            return Paths.get(currentDirectory).resolve(path).normalize();
        }
    }
    
    /**
     * Get current directory.
     */
    public String getCurrentDirectory() {
        return currentDirectory;
    }
    
    /**
     * Command result model.
     */
    public static class CommandResult {
        private final String output;
        private final int exitCode;
        private final String error;
        
        public CommandResult(String output, int exitCode, String error) {
            this.output = output;
            this.exitCode = exitCode;
            this.error = error;
        }
        
        public String getOutput() {
            return output;
        }
        
        public int getExitCode() {
            return exitCode;
        }
        
        public String getError() {
            return error;
        }
        
        public boolean isSuccess() {
            return exitCode == 0;
        }
    }
}
