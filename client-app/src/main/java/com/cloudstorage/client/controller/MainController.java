package com.cloudstorage.client.controller;

import com.cloudstorage.client.database.DatabaseManager;
import com.cloudstorage.client.service.FileService;
import com.cloudstorage.client.service.FileChunkingService;
import com.cloudstorage.client.service.HttpClientService;
import com.cloudstorage.client.service.AdminService;
import com.cloudstorage.client.service.AuthService;
import com.cloudstorage.client.service.TerminalService;
import com.cloudstorage.client.service.AdminTerminalService;
import com.cloudstorage.client.service.RealTerminalEmulator;
import com.cloudstorage.client.util.ColorScheme;
import com.cloudstorage.client.util.DialogUtil;
import com.cloudstorage.common.dto.FileMetadata;
import javafx.stage.Stage;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Main file explorer controller with NetBeans-style interface.
 * Old-fashioned, clear, flat, easy to use design.
 * 
 * File operations implemented:
 * - File upload with progress
 * - File download
 * - File delete
 * - File open/preview
 * - Folder creation
 * - File preview
 * - Search functionality
 */
public class MainController {
    
    private final DatabaseManager databaseManager;
    private final String username;
    private final String sessionToken;
    private final Long userId;
    private final FileService fileService;
    private final AuthService authService;
    private final AdminService adminService;
    private final TerminalService terminalService;
    private AdminTerminalService adminTerminalService; // Only for admin users
    private com.cloudstorage.client.service.SyncService syncService; // For cleanup on shutdown
    private TreeView<String> fileTree;
    private TableView<FileItem> fileTable;
    private Label statusLabel;
    private ProgressBar progressBar;
    
    // Store admin panel controller reference for refreshing without recreating
    private com.cloudstorage.client.controller.AdminPanelController adminPanelControllerRef;
    
    // Track opened files: fileId -> (local file path, original checksum)
    private final Map<String, OpenFileInfo> openedFiles = new java.util.concurrent.ConcurrentHashMap<>();
    
    /**
     * Information about an opened file.
     */
    private static class OpenFileInfo {
        final File localFile;
        final long originalChecksum;
        
        OpenFileInfo(File localFile, long originalChecksum) {
            this.localFile = localFile;
            this.originalChecksum = originalChecksum;
        }
    }
    
    public MainController(DatabaseManager databaseManager, String username, String sessionToken) {
        this.databaseManager = databaseManager;
        this.username = username;
        this.sessionToken = sessionToken;
        this.userId = getUserId(username);
        
        // Initialize services
        HttpClientService httpClient = new HttpClientService();
        FileChunkingService chunkingService = new FileChunkingService();
        this.fileService = new FileService(httpClient, chunkingService, databaseManager);
        this.authService = new com.cloudstorage.client.service.AuthServiceImpl(databaseManager);
        this.adminService = new AdminService(databaseManager);
        this.terminalService = new TerminalService();
        
        // Initialize database synchronization service (Feature #12 & #13 - DISTINCTION level)
        // Event-based sync - triggers after file operations instead of periodic polling
        this.syncService = new com.cloudstorage.client.service.SyncService(databaseManager, httpClient);
        fileService.setSyncService(syncService); // Wire sync service to file service for event triggers
        System.out.println("Database synchronization service started (event-based)");
        
        // Trigger initial sync on login (async, non-blocking)
        syncService.syncWithServer(true);
        
        // Initialize admin terminal service if user is admin
        boolean isAdmin = authService.isAdmin(userId);
        if (isAdmin) {
            // Admin gets real terminal access (SSH or local)
            // Default: local terminal, can be configured for SSH
            String host = System.getenv().getOrDefault("ADMIN_SSH_HOST", "localhost");
            int port = Integer.parseInt(System.getenv().getOrDefault("ADMIN_SSH_PORT", "22"));
            String sshUser = System.getenv().getOrDefault("ADMIN_SSH_USER", System.getProperty("user.name"));
            String sshPassword = System.getenv().getOrDefault("ADMIN_SSH_PASSWORD", "");
            boolean useSSH = Boolean.parseBoolean(System.getenv().getOrDefault("ADMIN_USE_SSH", "false"));
            
            this.adminTerminalService = new AdminTerminalService(host, port, sshUser, sshPassword, useSSH);
        }
    }
    
    /**
     * Get user ID from database.
     */
    private Long getUserId(String username) {
        try (Connection conn = databaseManager.getConnection()) {
            String sql = "SELECT id FROM users WHERE username = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, username);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getLong("id");
                    }
                }
            }
        } catch (SQLException e) {
            DialogUtil.showException("Database Error", "Failed to get user ID", e);
        }
        return 1L; // Default fallback
    }
    
    /**
     * Create the main file explorer scene with NetBeans-style layout.
     */
    public Scene createScene() {
        BorderPane root = new BorderPane();
        root.setStyle(ColorScheme.STYLE_BACKGROUND);
        
        // Menu Bar (top)
        MenuBar menuBar = createMenuBar();
        root.setTop(menuBar);
        
        // Toolbar
        ToolBar toolBar = createToolBar();
        root.setTop(new VBox(menuBar, toolBar));
        
        // Main content area (center) - TabPane with File Explorer and Terminal
        TabPane mainContent = createMainContent();
        root.setCenter(mainContent);
        
        // Status Bar (bottom)
        HBox statusBar = createStatusBar();
        root.setBottom(statusBar);
        
        Scene scene = new Scene(root, 1000, 700);
        return scene;
    }
    
    /**
     * Create menu bar (NetBeans style - old fashioned, clear).
     */
    private MenuBar createMenuBar() {
        MenuBar menuBar = new MenuBar();
        menuBar.setStyle(ColorScheme.STYLE_MENU_BAR);
        
        // File Menu
        Menu fileMenu = new Menu("File");
        MenuItem newFile = new MenuItem("New File");
        newFile.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Ctrl+N"));
        newFile.setOnAction(e -> handleCreateFile());
        // REMOVED: newFolder - no handler/implementation
        MenuItem upload = new MenuItem("Upload...");
        upload.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Ctrl+U"));
        MenuItem download = new MenuItem("Download");
        download.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Ctrl+D"));
        MenuItem delete = new MenuItem("Delete");
        delete.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Delete"));
        MenuItem separator1 = new SeparatorMenuItem();
        MenuItem closeFile = new MenuItem("Close File");
        closeFile.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Ctrl+W"));
        closeFile.setOnAction(e -> handleCloseFile());
        MenuItem refresh = new MenuItem("Refresh");
        refresh.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("F5"));
        MenuItem separator2 = new SeparatorMenuItem();
        MenuItem logout = new MenuItem("Logout");
        logout.setOnAction(e -> handleLogout());
        MenuItem exit = new MenuItem("Exit");
        exit.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Alt+F4"));
        exit.setOnAction(e -> {
            cleanupServices();
            Platform.exit();
        });
        
        fileMenu.getItems().addAll(newFile, upload, download, delete, separator1, closeFile, refresh, separator2, logout, exit);
        
        // Edit Menu
        Menu editMenu = new Menu("Edit");
        // REMOVED: cut, copy, paste - no handlers/implementation
        MenuItem rename = new MenuItem("Rename");
        rename.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("F2"));
        rename.setOnAction(e -> handleRename());
        MenuItem separatorEdit1 = new SeparatorMenuItem();
        MenuItem editFile = new MenuItem("Edit File...");
        editFile.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Ctrl+E"));
        editFile.setOnAction(e -> handleEditFile());
        MenuItem saveFile = new MenuItem("Save File");
        saveFile.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Ctrl+S"));
        saveFile.setOnAction(e -> handleSaveFile());
        MenuItem shareFile = new MenuItem("Share File...");
        shareFile.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Ctrl+Shift+S"));
        shareFile.setOnAction(e -> handleShareFile());
        
        editMenu.getItems().addAll(rename, separatorEdit1, editFile, saveFile, shareFile);
        
        // View Menu - REMOVED: showHidden, details, list, icons - no handlers/implementation
        // Menu removed entirely as it had no working items
        
        // Tools Menu
        Menu toolsMenu = new Menu("Tools");
        // REMOVED: search, settings - no handlers/implementation
        MenuItem changePassword = new MenuItem("Change Password...");
        changePassword.setOnAction(e -> handleChangePassword());
        
        // Add menu items (only once - fixed duplicate items bug)
        toolsMenu.getItems().addAll(changePassword);
        
        // Admin menu (only for admin users)
        MenuItem adminPanel = new MenuItem("Admin Panel...");
        adminPanel.setOnAction(e -> {
            com.cloudstorage.client.controller.AdminPanelController adminController = 
                new com.cloudstorage.client.controller.AdminPanelController(databaseManager, userId);
            adminController.show((Stage) fileTable.getScene().getWindow());
        });
        
        // Add admin panel if user is admin
        if (authService.isAdmin(userId)) {
            toolsMenu.getItems().add(new SeparatorMenuItem());
            toolsMenu.getItems().add(adminPanel);
        }
        
        // Help Menu - REMOVED: about - no handler/implementation
        // Menu removed entirely as it had no working items
        
        menuBar.getMenus().addAll(fileMenu, editMenu, toolsMenu);
        
        // Menu actions implemented
        // Admins can upload/download/delete their own files, but not other users' files
        upload.setOnAction(e -> handleUpload());
        download.setOnAction(e -> handleDownload());
        delete.setOnAction(e -> handleDelete());
        refresh.setOnAction(e -> refreshFileList());
        
        return menuBar;
    }
    
    /**
     * Create toolbar with common actions (flat, clear icons).
     */
    private ToolBar createToolBar() {
        ToolBar toolBar = new ToolBar();
        toolBar.setStyle(ColorScheme.STYLE_TOOLBAR);
        
        // Hide file management buttons for admins
        // File management buttons - admins can manage their own files
        Button newFileBtn = new Button("New File");
        newFileBtn.setStyle(ColorScheme.STYLE_BUTTON_TOOLBAR);
        newFileBtn.setTooltip(new Tooltip("Create a new file"));
        newFileBtn.setOnAction(e -> handleCreateFile());
        
        Button uploadBtn = new Button("Upload");
        uploadBtn.setStyle(ColorScheme.STYLE_BUTTON_TOOLBAR);
        uploadBtn.setTooltip(new Tooltip("Upload a file to cloud storage"));
        uploadBtn.setOnAction(e -> handleUpload());
        
        Button downloadBtn = new Button("Download");
        downloadBtn.setStyle(ColorScheme.STYLE_BUTTON_TOOLBAR);
        downloadBtn.setTooltip(new Tooltip("Download selected file to local system"));
        downloadBtn.setOnAction(e -> handleDownload());
        
        Button deleteBtn = new Button("Delete");
        deleteBtn.setStyle(ColorScheme.STYLE_BUTTON_TOOLBAR);
        deleteBtn.setTooltip(new Tooltip("Delete selected file or folder"));
        deleteBtn.setOnAction(e -> handleDelete());
        
        Separator separator = new Separator();
        separator.setOrientation(javafx.geometry.Orientation.VERTICAL);
        
        Button refreshBtn = new Button("Refresh");
        refreshBtn.setStyle(ColorScheme.STYLE_BUTTON_TOOLBAR);
        refreshBtn.setTooltip(new Tooltip("Refresh the file list"));
        refreshBtn.setOnAction(e -> refreshFileList());
        
        toolBar.getItems().addAll(newFileBtn, uploadBtn, downloadBtn, deleteBtn, separator, refreshBtn);
        
        return toolBar;
    }
    
    /**
     * Create main content area with tabs: File Explorer and Terminal.
     * For admins, shows Admin Panel as default instead of File Explorer.
     */
    private TabPane createMainContent() {
        TabPane tabPane = new TabPane();
        tabPane.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        
        boolean isAdmin = authService.isAdmin(userId);
        
        if (isAdmin) {
            // For admins: Admin Panel as first tab (default)
            Tab adminPanelTab = new Tab("Admin Panel");
            adminPanelTab.setClosable(false);
            BorderPane adminPanelPane = createAdminPanelPane();
            adminPanelTab.setContent(adminPanelPane);
            tabPane.getTabs().add(adminPanelTab);
            
            // File Explorer as second tab (read-only view)
            Tab fileExplorerTab = new Tab("File Explorer");
            fileExplorerTab.setClosable(false);
            SplitPane fileExplorerPane = createFileExplorerPane();
            fileExplorerTab.setContent(fileExplorerPane);
            tabPane.getTabs().add(fileExplorerTab);
        } else {
            // For regular users: File Explorer as first tab (default)
            Tab fileExplorerTab = new Tab("File Explorer");
            fileExplorerTab.setClosable(false);
            SplitPane fileExplorerPane = createFileExplorerPane();
            fileExplorerTab.setContent(fileExplorerPane);
            tabPane.getTabs().add(fileExplorerTab);
        }
        
        // Terminal tab for everyone
        Tab terminalTab = new Tab("Terminal");
        terminalTab.setClosable(false);
        VBox terminalPane = createTerminalPane();
        terminalTab.setContent(terminalPane);
        tabPane.getTabs().add(terminalTab);
        
        return tabPane;
    }
    
    /**
     * Create admin panel pane.
     */
    private BorderPane createAdminPanelPane() {
        // Create admin panel controller and get its scene content
        adminPanelControllerRef = 
            new com.cloudstorage.client.controller.AdminPanelController(databaseManager, userId);
        
        // Get the scene from admin controller and extract its root
        Scene adminScene = adminPanelControllerRef.createScene();
        BorderPane root = (BorderPane) adminScene.getRoot();
        
        return root;
    }
    
    /**
     * Create file explorer pane with file tree and file list.
     */
    private SplitPane createFileExplorerPane() {
        SplitPane splitPane = new SplitPane();
        splitPane.setDividerPositions(0.25); // 25% for tree, 75% for table
        
        // Left: File Tree
        VBox treePane = new VBox();
        treePane.setPadding(new Insets(5));
        treePane.setStyle(ColorScheme.STYLE_PANEL_BORDERED);
        
        Label treeLabel = new Label("Files");
        treeLabel.setStyle(ColorScheme.STYLE_LABEL_HEADER);
        
        fileTree = createFileTree();
        VBox.setVgrow(fileTree, Priority.ALWAYS);
        
        treePane.getChildren().addAll(treeLabel, fileTree);
        
        // Right: File Table
        VBox tablePane = new VBox();
        tablePane.setPadding(new Insets(5));
        tablePane.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        
        fileTable = createFileTable();
        VBox.setVgrow(fileTable, Priority.ALWAYS);
        
        // Don't load all files initially - let tree selection handle it
        // Initial selection will be set in createFileTree() to show "My Files" -> "Documents"
        
        tablePane.getChildren().add(fileTable);
        
        splitPane.getItems().addAll(treePane, tablePane);
        
        return splitPane;
    }
    
    /**
     * Create terminal pane - real terminal for admin, emulated for regular users.
     */
    private VBox createTerminalPane() {
        boolean isAdmin = authService.isAdmin(userId);
        
        if (isAdmin && adminTerminalService != null) {
            // Admin gets REAL terminal (SSH or local shell)
            return createAdminTerminalPane();
        } else {
            // Regular users get emulated terminal
            return createEmulatedTerminalPane();
        }
    }
    
    /**
     * Create real admin terminal pane - proper terminal emulator embedded in GUI.
     */
    private VBox createAdminTerminalPane() {
        VBox terminalPane = new VBox();
        terminalPane.setPadding(new Insets(5));
        terminalPane.setStyle("-fx-background-color: #000000;"); // Black terminal background
        
        // Create terminal area - this will be a real terminal
        TextArea terminalOutput = new TextArea();
        terminalOutput.setPrefRowCount(30);
        terminalOutput.setWrapText(false); // Don't wrap lines
        VBox.setVgrow(terminalOutput, Priority.ALWAYS);
        
        // Create real terminal emulator
        RealTerminalEmulator terminalEmulator = new RealTerminalEmulator(terminalOutput);
        
        // Start terminal
        boolean started = terminalEmulator.start();
        
        // Control panel
        HBox controlPanel = new HBox(10);
        controlPanel.setPadding(new Insets(8));
        controlPanel.setStyle("-fx-background-color: #1a1a1a; -fx-border-color: #333333; -fx-border-width: 1 0 0 0;");
        
        // Status label
        Label statusLabel = new Label(started ? "● Connected" : "○ Disconnected");
        statusLabel.setStyle("-fx-text-fill: " + (started ? "#00ff00" : "#ff0000") + "; -fx-font-size: 12px; -fx-font-weight: bold;");
        
        // Reconnect button
        Button reconnectBtn = new Button("Reconnect");
        reconnectBtn.setStyle(ColorScheme.STYLE_BUTTON_PRIMARY);
        reconnectBtn.setPrefWidth(100);
        reconnectBtn.setOnAction(e -> {
            boolean reconnected = terminalEmulator.reconnect();
            statusLabel.setText(reconnected ? "● Connected" : "○ Disconnected");
            statusLabel.setStyle("-fx-text-fill: " + (reconnected ? "#00ff00" : "#ff0000") + "; -fx-font-size: 12px; -fx-font-weight: bold;");
        });
        
        // Disconnect button
        Button disconnectBtn = new Button("Disconnect");
        disconnectBtn.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        disconnectBtn.setPrefWidth(100);
        disconnectBtn.setOnAction(e -> {
            terminalEmulator.stop();
            statusLabel.setText("○ Disconnected");
            statusLabel.setStyle("-fx-text-fill: #ff0000; -fx-font-size: 12px; -fx-font-weight: bold;");
        });
        
        // Clear button
        Button clearBtn = new Button("Clear");
        clearBtn.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        clearBtn.setPrefWidth(80);
        clearBtn.setOnAction(e -> terminalEmulator.clear());
        
        // Info label
        Label infoLabel = new Label("Real Terminal - Type commands directly");
        infoLabel.setStyle("-fx-text-fill: #888888; -fx-font-size: 11px;");
        
        HBox.setHgrow(infoLabel, Priority.ALWAYS);
        controlPanel.getChildren().addAll(statusLabel, reconnectBtn, disconnectBtn, clearBtn, infoLabel);
        
        terminalPane.getChildren().addAll(terminalOutput, controlPanel);
        
        return terminalPane;
    }
    
    /**
     * Create emulated terminal pane for regular users.
     */
    private VBox createEmulatedTerminalPane() {
        VBox terminalPane = new VBox();
        terminalPane.setPadding(new Insets(10));
        terminalPane.setStyle("-fx-background-color: #1e1e1e;"); // Dark terminal background
        
        // Terminal output area (read-only)
        TextArea terminalOutput = new TextArea();
        terminalOutput.setEditable(false);
        terminalOutput.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 12px; " +
                               "-fx-background-color: #1e1e1e; -fx-text-fill: #00ff00; " +
                               "-fx-control-inner-background: #1e1e1e;");
        terminalOutput.setPrefRowCount(30);
        VBox.setVgrow(terminalOutput, Priority.ALWAYS);
        
        // Command input area
        HBox inputBox = new HBox(5);
        inputBox.setPadding(new Insets(5));
        inputBox.setStyle("-fx-background-color: #2d2d2d;");
        
        // Create Linux-style prompt: user@hostname:directory$
        final String username = System.getProperty("user.name");
        String hostnameTemp = "vm";
        try {
            hostnameTemp = java.net.InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            // Fallback to "vm" if hostname cannot be determined
        }
        final String hostname = hostnameTemp;
        String prompt = username + "@" + hostname + ":~$ ";
        
        Label promptLabel = new Label(prompt);
        promptLabel.setStyle("-fx-text-fill: #00ff00; -fx-font-family: 'Courier New', monospace; -fx-font-size: 12px;");
        
        TextField commandInput = new TextField();
        commandInput.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 12px; " +
                             "-fx-background-color: #1e1e1e; -fx-text-fill: #00ff00; " +
                             "-fx-control-inner-background: #1e1e1e;");
        commandInput.setPromptText("Enter command...");
        HBox.setHgrow(commandInput, Priority.ALWAYS);
        
        // Welcome message - Linux-style
        terminalOutput.appendText("Welcome to Cloud Storage Terminal Emulator\n");
        terminalOutput.appendText("Linux-style terminal interface\n");
        terminalOutput.appendText("Type 'help' or 'man' for available commands.\n");
        terminalOutput.appendText("Current directory: " + terminalService.getCurrentDirectory() + "\n\n");
        
        // Handle command execution
        commandInput.setOnAction(e -> {
            String command = commandInput.getText().trim();
            if (!command.isEmpty()) {
                // Handle clear command
                if (command.equals("clear") || command.equals("cls")) {
                    terminalOutput.clear();
                    terminalOutput.appendText("Welcome to Cloud Storage Terminal Emulator\n");
                    terminalOutput.appendText("Linux-style terminal interface\n");
                    terminalOutput.appendText("Type 'help' or 'man' for available commands.\n\n");
                    commandInput.clear();
                    terminalOutput.setScrollTop(Double.MAX_VALUE);
                    return;
                }
                
                // Get current directory for prompt
                String currentDir = terminalService.getCurrentDirectory();
                String homeDir = System.getProperty("user.home");
                String displayDir = currentDir.equals(homeDir) ? "~" : 
                    (currentDir.startsWith(homeDir) ? "~" + currentDir.substring(homeDir.length()) : currentDir);
                
                // Display command with Linux-style prompt (reuse variables from outer scope)
                String currentHostname = hostname;
                try {
                    currentHostname = java.net.InetAddress.getLocalHost().getHostName();
                } catch (Exception ex) {
                    // Fallback to hostname from outer scope if cannot be determined
                    currentHostname = hostname;
                }
                terminalOutput.appendText(username + "@" + currentHostname + ":" + displayDir + "$ " + command + "\n");
                
                // Execute command
                TerminalService.CommandResult result = terminalService.executeCommand(command);
                
                // Display output or error
                if (result.isSuccess()) {
                    if (!result.getOutput().isEmpty()) {
                        terminalOutput.appendText(result.getOutput());
                    }
                } else {
                    terminalOutput.appendText(result.getError() + "\n");
                }
                
                // New line after command
                terminalOutput.appendText("\n");
                commandInput.clear();
                
                // Auto-scroll to bottom
                terminalOutput.setScrollTop(Double.MAX_VALUE);
            }
        });
        
        inputBox.getChildren().addAll(promptLabel, commandInput);
        terminalPane.getChildren().addAll(terminalOutput, inputBox);
        
        return terminalPane;
    }
    
    /**
     * Create file tree view (NetBeans style - simple, flat).
     */
    private TreeView<String> createFileTree() {
        TreeItem<String> root = new TreeItem<>("All Files");
        root.setExpanded(true);
        
        // Create main categories: "My Files" and "Files Shared With Me"
        TreeItem<String> myFilesItem = new TreeItem<>("My Files");
        myFilesItem.setExpanded(true);
        
        TreeItem<String> sharedFilesItem = new TreeItem<>("Files Shared With Me");
        sharedFilesItem.setExpanded(true);
        
        // Sub-categories for "My Files"
        TreeItem<String> myDocumentsItem = new TreeItem<>("Documents");
        TreeItem<String> myImagesItem = new TreeItem<>("Images");
        TreeItem<String> myVideosItem = new TreeItem<>("Videos");
        myFilesItem.getChildren().addAll(myDocumentsItem, myImagesItem, myVideosItem);
        
        // Sub-categories for "Files Shared With Me"
        TreeItem<String> sharedDocumentsItem = new TreeItem<>("Documents");
        TreeItem<String> sharedImagesItem = new TreeItem<>("Images");
        TreeItem<String> sharedVideosItem = new TreeItem<>("Videos");
        sharedFilesItem.getChildren().addAll(sharedDocumentsItem, sharedImagesItem, sharedVideosItem);
        
        // Load file structure from database
        // Get user's own files
        List<FileMetadata> ownFiles = fileService.listFiles(userId);
        
        // Get shared files
        com.cloudstorage.client.service.PermissionService permissionService = 
            new com.cloudstorage.client.service.PermissionService(databaseManager);
        List<com.cloudstorage.common.dto.Permission> permissions = permissionService.getUserPermissions(userId);
        
        // Get file IDs from permissions
        java.util.Set<String> sharedFileIds = new java.util.HashSet<>();
        for (com.cloudstorage.common.dto.Permission perm : permissions) {
            sharedFileIds.add(perm.getFileId());
        }
        
        // Get all files to find shared ones
        List<FileMetadata> allFiles = fileService.listFiles(null);
        java.util.Set<String> ownFileIds = new java.util.HashSet<>();
        for (FileMetadata metadata : ownFiles) {
            ownFileIds.add(metadata.getFileId());
        }
        
        // Separate shared files (files user doesn't own but has permission for)
        List<FileMetadata> sharedFiles = new java.util.ArrayList<>();
        for (FileMetadata metadata : allFiles) {
            if (sharedFileIds.contains(metadata.getFileId()) && !ownFileIds.contains(metadata.getFileId())) {
                sharedFiles.add(metadata);
            }
        }
        
        // Don't add individual files to tree - only categories are shown
        // Files will be displayed in the table based on category selection
        
        // Add main categories to root
        root.getChildren().addAll(myFilesItem, sharedFilesItem);
        
        TreeView<String> tree = new TreeView<>(root);
        tree.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        tree.setShowRoot(true);
        
        // Handle tree selection
        tree.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal == null) {
                return;
            }
            
            String selectedValue = newVal.getValue();
            TreeItem<String> parent = newVal.getParent();
            
            // Handle root selection
            if (parent == null || "All Files".equals(selectedValue)) {
                // Root "All Files" selected - show all files (own + shared)
                filterAllFiles();
                updateStatus("Showing: All Files");
                return;
            }
            
            String parentValue = parent.getValue();
            
            // Handle "My Files" or "Files Shared With Me" selection
            if ("My Files".equals(selectedValue)) {
                filterFilesByOwnership(false);
                updateStatus("Showing: My Files");
                return;
            } else if ("Files Shared With Me".equals(selectedValue)) {
                filterFilesByOwnership(true);
                updateStatus("Showing: Files Shared With Me");
                return;
            }
            
            // Handle category selection (Documents, Images, Videos)
            // Check if parent is "My Files" or "Files Shared With Me"
            if ("My Files".equals(parentValue)) {
                // Category under "My Files"
                String category = selectedValue;
                filterFilesByCategoryAndOwnership(category, false);
                updateStatus("Showing: " + category + " (My Files)");
            } else if ("Files Shared With Me".equals(parentValue)) {
                // Category under "Files Shared With Me"
                String category = selectedValue;
                filterFilesByCategoryAndOwnership(category, true);
                updateStatus("Showing: " + category + " (Shared)");
            }
        });
        
        // Set initial selection to "My Files" -> "Documents" to show files by default
        Platform.runLater(() -> {
            if (myFilesItem != null && !myFilesItem.getChildren().isEmpty()) {
                TreeItem<String> defaultCategory = myFilesItem.getChildren().get(0); // Documents
                tree.getSelectionModel().select(defaultCategory);
            }
        });
        
        return tree;
    }
    
    /**
     * Create file table with details (NetBeans style - clear columns).
     */
    private TableView<FileItem> createFileTable() {
        TableView<FileItem> table = new TableView<>();
        table.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        @SuppressWarnings("deprecation")
        var resizePolicy = TableView.CONSTRAINED_RESIZE_POLICY;
        table.setColumnResizePolicy(resizePolicy);
        
        // Enable multi-select with shift+click and ctrl+click
        table.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);
        
        // Name column
        TableColumn<FileItem, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        nameCol.setPrefWidth(300);
        
        // Size column
        TableColumn<FileItem, String> sizeCol = new TableColumn<>("Size");
        sizeCol.setCellValueFactory(new PropertyValueFactory<>("size"));
        sizeCol.setPrefWidth(100);
        
        // Type column
        TableColumn<FileItem, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(new PropertyValueFactory<>("type"));
        typeCol.setPrefWidth(150);
        
        // Modified column
        TableColumn<FileItem, String> modifiedCol = new TableColumn<>("Modified");
        modifiedCol.setCellValueFactory(new PropertyValueFactory<>("modified"));
        modifiedCol.setPrefWidth(200);
        
        // Shared From column (only visible for shared files)
        TableColumn<FileItem, String> sharedFromCol = new TableColumn<>("Shared From");
        sharedFromCol.setCellValueFactory(new PropertyValueFactory<>("sharedFrom"));
        sharedFromCol.setPrefWidth(150);
        
        // Shared At column (only visible for shared files)
        TableColumn<FileItem, String> sharedAtCol = new TableColumn<>("Shared At");
        sharedAtCol.setCellValueFactory(new PropertyValueFactory<>("sharedAt"));
        sharedAtCol.setPrefWidth(200);
        
        @SuppressWarnings("unchecked")
        TableColumn<FileItem, ?>[] columns = new TableColumn[] { nameCol, sizeCol, typeCol, modifiedCol, sharedFromCol, sharedAtCol };
        table.getColumns().addAll(columns);
        
        // Add context menu for right-click actions
        ContextMenu contextMenu = createFileContextMenu();
        table.setContextMenu(contextMenu);
        
        // Note: loadFilesIntoTable() will be called after fileTable is assigned in createMainContent()
        
        // Handle table selection (single or multiple)
        table.getSelectionModel().getSelectedItems().addListener(
            (javafx.collections.ListChangeListener.Change<? extends FileItem> change) -> {
                int selectedCount = table.getSelectionModel().getSelectedItems().size();
                if (selectedCount > 0) {
                    if (selectedCount == 1) {
                        updateStatus("Selected: " + table.getSelectionModel().getSelectedItem().getName());
                    } else {
                        updateStatus("Selected: " + selectedCount + " files");
                    }
                }
            }
        );
        
        // Double-click to open/download (only for single selection)
        table.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                FileItem selected = table.getSelectionModel().getSelectedItem();
                if (selected != null && table.getSelectionModel().getSelectedItems().size() == 1) {
                    handleFileOpen(selected);
                }
            }
        });
        
        return table;
    }
    
    /**
     * Create status bar (bottom - NetBeans style).
     */
    private HBox createStatusBar() {
        HBox statusBar = new HBox(10);
        statusBar.setPadding(new Insets(5));
        statusBar.setStyle(ColorScheme.STYLE_STATUS_BAR);
        
        statusLabel = new Label("Ready");
        statusLabel.setStyle(ColorScheme.STYLE_TEXT_REGULAR);
        
        progressBar = new ProgressBar();
        progressBar.setVisible(false);
        progressBar.setPrefWidth(200);
        
        Label userLabel = new Label("User: " + username);
        userLabel.setStyle(ColorScheme.STYLE_TEXT_MUTED);
        
        HBox.setHgrow(statusLabel, Priority.ALWAYS);
        statusBar.getChildren().addAll(statusLabel, progressBar, userLabel);
        
        return statusBar;
    }
    
    // Action handlers
    private void handleUpload() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select File to Upload");
        File file = fileChooser.showOpenDialog(null);
        if (file != null) {
            // Ask user if they want to keep the local file after upload
            javafx.scene.control.Alert confirmDialog = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION);
            confirmDialog.setTitle("Upload");
            confirmDialog.setHeaderText(file.getName());
            confirmDialog.setContentText("Keep local copy after upload?");
            
            javafx.scene.control.ButtonType keepButton = new javafx.scene.control.ButtonType("Keep Local Copy");
            javafx.scene.control.ButtonType deleteButton = new javafx.scene.control.ButtonType("Delete After Upload");
            javafx.scene.control.ButtonType cancelButton = javafx.scene.control.ButtonType.CANCEL;
            
            confirmDialog.getButtonTypes().setAll(keepButton, deleteButton, cancelButton);
            
            java.util.Optional<javafx.scene.control.ButtonType> result = confirmDialog.showAndWait();
            if (result.isEmpty() || result.get() == cancelButton) {
                updateStatus("Upload cancelled");
                return;
            }
            
            boolean deleteLocalFileAfterUpload = (result.get() == deleteButton);
            
            updateStatus("Uploading: " + file.getName());
            showProgress(true);
            
            // Upload in background thread
            Task<FileMetadata> uploadTask = new Task<FileMetadata>() {
                @Override
                protected FileMetadata call() throws Exception {
                    return fileService.uploadFile(file, userId, deleteLocalFileAfterUpload, progress -> {
                        Platform.runLater(() -> {
                            progressBar.setProgress(progress);
                            updateStatus(String.format("Uploading: %.0f%%", progress * 100));
                        });
                    });
                }
            };
            
            uploadTask.setOnSucceeded(e -> {
                FileMetadata metadata = uploadTask.getValue();
                Platform.runLater(() -> {
                    showProgress(false);
                    String statusMsg = "Upload complete: " + metadata.getFilename();
                    if (deleteLocalFileAfterUpload) {
                        statusMsg += " (local file deleted)";
                    } else {
                        statusMsg += " (local file kept)";
                    }
                    updateStatus(statusMsg);
                    refreshFileList();
                    // Refresh file tree to show new file in appropriate category
                    refreshFileTree();
                });
            });
            
            uploadTask.setOnFailed(e -> {
                Platform.runLater(() -> {
                    showProgress(false);
                    Throwable ex = uploadTask.getException();
                    updateStatus("Upload failed: " + ex.getMessage() + " (local file preserved)");
                    if (ex instanceof Exception) {
                        DialogUtil.showException("Upload Error", "Failed to upload file", (Exception) ex);
                    } else {
                        DialogUtil.showError("Upload Error", "Failed to upload file", ex.getMessage());
                    }
                });
            });
            
            new Thread(uploadTask).start();
        }
    }
    
    private void handleDownload() {
        javafx.collections.ObservableList<FileItem> selectedItems = fileTable.getSelectionModel().getSelectedItems();
        if (selectedItems == null || selectedItems.isEmpty()) {
            updateStatus("Please select one or more files to download");
            return;
        }
        
        DirectoryChooser directoryChooser = new DirectoryChooser();
        directoryChooser.setTitle("Select Download Location");
        File directory = directoryChooser.showDialog(null);
        if (directory == null) {
            return;
        }
        
        if (selectedItems.size() == 1) {
            // Single file download
            FileItem selected = selectedItems.get(0);
            File destinationFile = new File(directory, selected.getName());
            updateStatus("Downloading: " + selected.getName());
            showProgress(true);
            
            // Download in background thread
            Task<Void> downloadTask = new Task<Void>() {
                @Override
                protected Void call() throws Exception {
                    fileService.downloadFile(selected.getFileId(), destinationFile, progress -> {
                        Platform.runLater(() -> {
                            progressBar.setProgress(progress);
                            updateStatus(String.format("Downloading: %.0f%%", progress * 100));
                        });
                    });
                    return null;
                }
            };
            
            downloadTask.setOnSucceeded(e -> {
                Platform.runLater(() -> {
                    showProgress(false);
                    updateStatus("Download complete: " + selected.getName());
                    
                    // Ask user if they want to remove the file from cloud after download
                    javafx.scene.control.Alert confirmDialog = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION);
                    confirmDialog.setTitle("Download Complete");
                    confirmDialog.setHeaderText(selected.getName());
                    confirmDialog.setContentText("Remove from cloud?");
                    
                    javafx.scene.control.ButtonType keepButton = new javafx.scene.control.ButtonType("Keep in Cloud");
                    javafx.scene.control.ButtonType removeButton = new javafx.scene.control.ButtonType("Remove from Cloud");
                    
                    confirmDialog.getButtonTypes().setAll(keepButton, removeButton);
                    
                    java.util.Optional<javafx.scene.control.ButtonType> result = confirmDialog.showAndWait();
                    if (result.isPresent() && result.get() == removeButton) {
                        // User wants to remove from cloud - delete the file
                        updateStatus("Removing file from cloud: " + selected.getName());
                        showProgress(true);
                        
                        Task<Void> deleteTask = new Task<Void>() {
                            @Override
                            protected Void call() throws Exception {
                                fileService.deleteFile(selected.getFileId());
                                return null;
                            }
                        };
                        
                        deleteTask.setOnSucceeded(event -> {
                            Platform.runLater(() -> {
                                showProgress(false);
                                updateStatus("File removed from cloud: " + selected.getName());
                                refreshFileList();
                                refreshFileTree();
                            });
                        });
                        
                        deleteTask.setOnFailed(event -> {
                            Platform.runLater(() -> {
                                showProgress(false);
                                Throwable ex = deleteTask.getException();
                                updateStatus("Failed to remove from cloud: " + ex.getMessage());
                                DialogUtil.showError("Delete Error", "Failed to remove file from cloud", ex.getMessage());
                            });
                        });
                        
                        new Thread(deleteTask).start();
                    } else {
                        updateStatus("Download complete: " + selected.getName() + " (kept in cloud)");
                    }
                });
            });
            
            downloadTask.setOnFailed(e -> {
                Platform.runLater(() -> {
                    showProgress(false);
                    Throwable ex = downloadTask.getException();
                    updateStatus("Download failed: " + ex.getMessage());
                    if (ex instanceof Exception) {
                        DialogUtil.showException("Download Error", "Failed to download file", (Exception) ex);
                    } else {
                        DialogUtil.showError("Download Error", "Failed to download file", ex.getMessage());
                    }
                });
            });
            
            new Thread(downloadTask).start();
        } else {
            // Multiple files download
            updateStatus("Downloading: " + selectedItems.size() + " files...");
            showProgress(true);
            
            // Download all files in background thread
            Task<Integer> downloadTask = new Task<Integer>() {
                @Override
                protected Integer call() throws Exception {
                    int successCount = 0;
                    int totalCount = selectedItems.size();
                    
                    for (int i = 0; i < selectedItems.size(); i++) {
                        FileItem item = selectedItems.get(i);
                        if (item.getFileId() != null) {
                            try {
                                File destinationFile = new File(directory, item.getName());
                                
                                // Calculate overall progress: (current file index + file progress) / total files
                                final int currentIndex = i;
                                fileService.downloadFile(item.getFileId(), destinationFile, fileProgress -> {
                                    double overallProgress = (currentIndex + fileProgress) / totalCount;
                                    Platform.runLater(() -> {
                                        progressBar.setProgress(overallProgress);
                                        updateStatus(String.format("Downloading %d/%d: %s (%.0f%%)", 
                                            currentIndex + 1, totalCount, item.getName(), fileProgress * 100));
                                    });
                                });
                                
                                successCount++;
                            } catch (Exception e) {
                                System.err.println("Failed to download file " + item.getName() + ": " + e.getMessage());
                                Platform.runLater(() -> {
                                    updateStatus("Failed to download: " + item.getName());
                                });
                            }
                        }
                    }
                    
                    return successCount;
                }
            };
            
            downloadTask.setOnSucceeded(e -> {
                int successCount = downloadTask.getValue();
                Platform.runLater(() -> {
                    showProgress(false);
                    if (successCount == selectedItems.size()) {
                        updateStatus("Download complete: " + successCount + " files");
                        // Show success dialog with file names and path
                        StringBuilder fileList = new StringBuilder();
                        for (FileItem item : selectedItems) {
                            fileList.append(item.getName()).append("\n");
                        }
                        String message = fileList.toString() + "\nDownloaded successfully to:\n" + directory.getAbsolutePath();
                        DialogUtil.showSuccess("Download Successful", "Files downloaded successfully", message);
                    } else {
                        updateStatus("Downloaded: " + successCount + " of " + selectedItems.size() + " files");
                        DialogUtil.showWarning("Download Warning", "Some files failed to download", 
                            successCount + " of " + selectedItems.size() + " files downloaded successfully.\n\nLocation: " + directory.getAbsolutePath());
                    }
                });
            });
            
            downloadTask.setOnFailed(e -> {
                Platform.runLater(() -> {
                    showProgress(false);
                    Throwable ex = downloadTask.getException();
                    updateStatus("Download failed: " + ex.getMessage());
                    if (ex instanceof Exception) {
                        DialogUtil.showException("Download Error", "Failed to download files", (Exception) ex);
                    } else {
                        DialogUtil.showError("Download Error", "Failed to download files", ex.getMessage());
                    }
                });
            });
            
            new Thread(downloadTask).start();
        }
    }
    
    private void handleDelete() {
        javafx.collections.ObservableList<FileItem> selectedItems = fileTable.getSelectionModel().getSelectedItems();
        if (selectedItems == null || selectedItems.isEmpty()) {
            updateStatus("Please select one or more files to delete");
            return;
        }
        
        // Build confirmation message
        String confirmMessage;
        if (selectedItems.size() == 1) {
            FileItem selected = selectedItems.get(0);
            confirmMessage = "Delete " + selected.getName() + "?";
        } else {
            confirmMessage = "Delete " + selectedItems.size() + " files?";
        }
        
        boolean confirmed = DialogUtil.showConfirmation("Delete File(s)", confirmMessage, 
            "This action cannot be undone.");
        if (confirmed) {
            if (selectedItems.size() == 1) {
                updateStatus("Deleting: " + selectedItems.get(0).getName());
            } else {
                updateStatus("Deleting: " + selectedItems.size() + " files...");
            }
            
            // Delete in background thread
            Task<Integer> deleteTask = new Task<Integer>() {
                @Override
                protected Integer call() throws Exception {
                    int successCount = 0;
                    
                    for (FileItem item : selectedItems) {
                        if (item.getFileId() != null) {
                            try {
                                boolean success = fileService.deleteFile(item.getFileId());
                                if (success) {
                                    successCount++;
                                }
                            } catch (Exception e) {
                                System.err.println("Failed to delete file " + item.getName() + ": " + e.getMessage());
                            }
                        }
                    }
                    
                    return successCount;
                }
            };
            
            deleteTask.setOnSucceeded(e -> {
                int successCount = deleteTask.getValue();
                Platform.runLater(() -> {
                    if (selectedItems.size() == 1) {
                        updateStatus("Deleted: " + selectedItems.get(0).getName());
                    } else {
                        updateStatus("Deleted: " + successCount + " of " + selectedItems.size() + " files");
                    }
                    refreshFileList();
                });
            });
            
            deleteTask.setOnFailed(e -> {
                Platform.runLater(() -> {
                    Throwable ex = deleteTask.getException();
                    updateStatus("Delete failed: " + ex.getMessage());
                    if (ex instanceof Exception) {
                        DialogUtil.showException("Delete Error", "Failed to delete file(s)", (Exception) ex);
                    } else {
                        DialogUtil.showError("Delete Error", "Failed to delete file(s)", ex.getMessage());
                    }
                    refreshFileList();
                });
            });
            
            new Thread(deleteTask).start();
        }
    }
    
    /**
     * Refresh the file tree to show updated file structure.
     */
    private void refreshFileTree() {
        if (fileTree == null) return;
        
        TreeItem<String> root = fileTree.getRoot();
        if (root == null) return;
        
        // Clear existing children
        root.getChildren().clear();
        
        // Recreate the "My Files" and "Shared with Me" structure
        TreeItem<String> myFilesItem = new TreeItem<>("My Files");
        myFilesItem.setExpanded(true);
        
        TreeItem<String> sharedFilesItem = new TreeItem<>("Shared with Me");
        sharedFilesItem.setExpanded(true);
        
        // Sub-categories for "My Files"
        TreeItem<String> myDocumentsItem = new TreeItem<>("Documents");
        TreeItem<String> myImagesItem = new TreeItem<>("Images");
        TreeItem<String> myVideosItem = new TreeItem<>("Videos");
        myFilesItem.getChildren().addAll(myDocumentsItem, myImagesItem, myVideosItem);
        
        // Sub-categories for "Shared with Me"
        TreeItem<String> sharedDocumentsItem = new TreeItem<>("Documents");
        TreeItem<String> sharedImagesItem = new TreeItem<>("Images");
        TreeItem<String> sharedVideosItem = new TreeItem<>("Videos");
        sharedFilesItem.getChildren().addAll(sharedDocumentsItem, sharedImagesItem, sharedVideosItem);
        
        // Do NOT add individual file names to tree - only categories are shown
        // Files will be displayed in the table based on category selection
        
        // Add main categories to root
        root.getChildren().addAll(myFilesItem, sharedFilesItem);
    }
    
    private void refreshFileList() {
        updateStatus("Refreshing...");
        boolean isAdmin = authService.isAdmin(userId);
        
        if (isAdmin && fileTable != null && fileTable.getScene() != null) {
            // For admin: refresh admin panel if it's visible, otherwise refresh file list
            BorderPane root = (BorderPane) fileTable.getScene().getRoot();
            TabPane tabPane = (TabPane) root.getCenter();
            
            if (tabPane != null) {
                Tab selectedTab = tabPane.getSelectionModel().getSelectedItem();
                if (selectedTab != null && "Admin Panel".equals(selectedTab.getText())) {
                    // Refresh admin panel without recreating - use stored controller reference
                    if (adminPanelControllerRef != null) {
                        adminPanelControllerRef.refreshAllTables();
                        updateStatus("Admin panel refreshed");
                    } else {
                        // Fallback: recreate if reference is lost
                        BorderPane adminPanelPane = createAdminPanelPane();
                        selectedTab.setContent(adminPanelPane);
                        updateStatus("Admin panel refreshed");
                    }
                    return;
                }
            }
        }
        
        // Refresh file list based on current tree selection
        // If tree is available, re-trigger the current selection to refresh filtered view
        if (fileTree != null) {
            TreeItem<String> selectedItem = fileTree.getSelectionModel().getSelectedItem();
            if (selectedItem != null) {
                // Re-trigger selection to refresh filtered view
                String selectedValue = selectedItem.getValue();
                TreeItem<String> parent = selectedItem.getParent();
                
                if (parent != null) {
                    String parentValue = parent.getValue();
                    
                    if ("My Files".equals(selectedValue)) {
                        filterFilesByOwnership(false);
                        updateStatus("Showing: My Files");
                    } else if ("Files Shared With Me".equals(selectedValue)) {
                        filterFilesByOwnership(true);
                        updateStatus("Showing: Files Shared With Me");
                    } else if ("My Files".equals(parentValue)) {
                        filterFilesByCategoryAndOwnership(selectedValue, false);
                        updateStatus("Showing: " + selectedValue + " (My Files)");
                    } else if ("Files Shared With Me".equals(parentValue)) {
                        filterFilesByCategoryAndOwnership(selectedValue, true);
                        updateStatus("Showing: " + selectedValue + " (Shared)");
                    } else if ("All Files".equals(parentValue)) {
                        // Root "All Files" selected - show all files
                        filterAllFiles();
                        updateStatus("Showing: All Files");
                    } else {
                        // Fallback: show all own files
                        filterFilesByOwnership(false);
                        updateStatus("Ready");
                    }
                } else {
                    // Root "All Files" selected - show all files
                    if ("All Files".equals(selectedValue)) {
                        filterAllFiles();
                        updateStatus("Showing: All Files");
                    } else {
                        // No selection - show nothing
                        fileTable.getItems().clear();
                        updateStatus("Select a category to view files");
                    }
                }
            } else {
                // No selection - default to "My Files" -> "Documents"
                if (fileTree.getRoot() != null && !fileTree.getRoot().getChildren().isEmpty()) {
                    TreeItem<String> myFiles = fileTree.getRoot().getChildren().get(0);
                    if (myFiles != null && !myFiles.getChildren().isEmpty()) {
                        TreeItem<String> documents = myFiles.getChildren().get(0);
                        fileTree.getSelectionModel().select(documents);
                    }
                }
            }
        } else {
            // Fallback: load all files if tree not available
            loadFilesIntoTable();
            updateStatus("Ready");
        }
    }
    
    /**
     * Handle create new file action.
     */
    private void handleCreateFile() {
        // Show dialog to get filename
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("Create New File");
        dialog.setHeaderText("Enter filename for new file");
        dialog.setContentText("Filename:");
        
        Optional<String> result = dialog.showAndWait();
        if (result.isPresent() && !result.get().trim().isEmpty()) {
            String filename = result.get().trim();
            
            // Validate filename
            if (!com.cloudstorage.common.util.FilenameValidator.isValid(filename)) {
                DialogUtil.showError("Invalid Filename", "Filename contains invalid characters", 
                    "Filename can only contain letters, numbers, spaces, dots, hyphens, and underscores.");
                return;
            }
            
            // Show text area dialog for file content
            Dialog<String> contentDialog = new Dialog<>();
            contentDialog.setTitle("Create New File");
            contentDialog.setHeaderText("Enter content for: " + filename);
            
            ButtonType createButtonType = new ButtonType("Create", ButtonBar.ButtonData.OK_DONE);
            contentDialog.getDialogPane().getButtonTypes().addAll(createButtonType, ButtonType.CANCEL);
            
            TextArea textArea = new TextArea();
            textArea.setPromptText("Enter file content here...");
            textArea.setPrefRowCount(15);
            textArea.setPrefColumnCount(50);
            textArea.setWrapText(true);
            
            contentDialog.getDialogPane().setContent(textArea);
            
            // Request focus on text area
            Platform.runLater(() -> textArea.requestFocus());
            
            // Convert result to string when create button is clicked
            contentDialog.setResultConverter(dialogButton -> {
                if (dialogButton == createButtonType) {
                    return textArea.getText();
                }
                return null;
            });
            
            Optional<String> contentResult = contentDialog.showAndWait();
            if (contentResult.isPresent()) {
                String content = contentResult.get();
                
                // Create temporary file with content
                try {
                    java.io.File tempFile = java.io.File.createTempFile("newfile_", "_" + filename);
                    try (java.io.FileWriter writer = new java.io.FileWriter(tempFile)) {
                        writer.write(content);
                    }
                    
                    // Upload the file
                    updateStatus("Creating file: " + filename);
                    showProgress(true);
                    
                    Task<FileMetadata> createTask = new Task<FileMetadata>() {
                        @Override
                        protected FileMetadata call() throws Exception {
                            // Rename temp file to desired filename
                            java.io.File finalFile = new java.io.File(tempFile.getParent(), filename);
                            tempFile.renameTo(finalFile);
                            
                            return fileService.uploadFile(finalFile, userId, true, progress -> {
                                Platform.runLater(() -> {
                                    progressBar.setProgress(progress);
                                    updateStatus(String.format("Creating: %.0f%%", progress * 100));
                                });
                            });
                        }
                    };
                    
                    createTask.setOnSucceeded(e -> {
                        FileMetadata metadata = createTask.getValue();
                        Platform.runLater(() -> {
                            showProgress(false);
                            updateStatus("File created: " + metadata.getFilename());
                            refreshFileList();
                            // Clean up temp file
                            try {
                                java.io.File createdFile = new java.io.File(tempFile.getParent(), filename);
                                if (createdFile.exists()) {
                                    createdFile.delete();
                                }
                            } catch (Exception ex) {
                                // Ignore cleanup errors
                            }
                        });
                    });
                    
                    createTask.setOnFailed(e -> {
                        Platform.runLater(() -> {
                            showProgress(false);
                            Throwable ex = createTask.getException();
                            updateStatus("Failed to create file: " + ex.getMessage());
                            if (ex instanceof Exception) {
                                DialogUtil.showException("Create File Error", "Failed to create file", (Exception) ex);
                            } else {
                                DialogUtil.showError("Create File Error", "Failed to create file", ex.getMessage());
                            }
                            // Clean up temp file
                            try {
                                if (tempFile.exists()) {
                                    tempFile.delete();
                                }
                            } catch (Exception cleanupEx) {
                                // Ignore cleanup errors
                            }
                        });
                    });
                    
                    new Thread(createTask).start();
                } catch (IOException e) {
                    DialogUtil.showException("Create File Error", "Failed to create temporary file", e);
                }
            }
        }
    }
    
    /**
     * Load files from database into the table.
     */
    private void loadFilesIntoTable() {
        if (fileTable == null) {
            // Table not initialized yet, skip
            return;
        }
        fileTable.getItems().clear();
        
        boolean isAdmin = authService.isAdmin(userId);
        List<FileMetadata> files;
        
        if (isAdmin) {
            // Admins see their own files (files they uploaded) plus files shared with them
            com.cloudstorage.client.service.PermissionService permissionService = 
                new com.cloudstorage.client.service.PermissionService(databaseManager);
            List<com.cloudstorage.common.dto.Permission> permissions = permissionService.getUserPermissions(userId);
            
            // Get file IDs from permissions
            java.util.Set<String> sharedFileIds = new java.util.HashSet<>();
            for (com.cloudstorage.common.dto.Permission perm : permissions) {
                sharedFileIds.add(perm.getFileId());
            }
            
            // Load admin's own files
            List<FileMetadata> ownFiles = fileService.listFiles(userId);
            
            // Load all files and filter to only those shared with admin
            List<FileMetadata> allFiles = fileService.listFiles(null); // Get all files
            java.util.Set<String> ownFileIds = new java.util.HashSet<>();
            for (FileMetadata metadata : ownFiles) {
                ownFileIds.add(metadata.getFileId());
            }
            
            files = new java.util.ArrayList<>(ownFiles);
            // Add shared files that admin doesn't own
            for (FileMetadata metadata : allFiles) {
                if (sharedFileIds.contains(metadata.getFileId()) && !ownFileIds.contains(metadata.getFileId())) {
                    files.add(metadata);
                }
            }
        } else {
            // Regular users see their own files
            files = fileService.listFiles(userId);
        }
        
        // Create map of fileId -> permission for shared files
        com.cloudstorage.client.service.PermissionService permissionService = 
            new com.cloudstorage.client.service.PermissionService(databaseManager);
        List<com.cloudstorage.common.dto.Permission> allPermissions = permissionService.getUserPermissions(userId);
        java.util.Map<String, com.cloudstorage.common.dto.Permission> permissionMap = new java.util.HashMap<>();
        java.util.Set<String> allSharedFileIds = new java.util.HashSet<>();
        for (com.cloudstorage.common.dto.Permission perm : allPermissions) {
            allSharedFileIds.add(perm.getFileId());
            permissionMap.put(perm.getFileId(), perm);
        }
        
        java.util.Set<String> allOwnFileIds = new java.util.HashSet<>();
        for (FileMetadata metadata : files) {
            // Check if file is actually owned by current user
            if (metadata.getOwnerId() != null && metadata.getOwnerId().equals(userId)) {
                allOwnFileIds.add(metadata.getFileId());
            }
        }
        
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        
        for (FileMetadata metadata : files) {
            String sizeStr = formatFileSize(metadata.getSize());
            String typeStr = metadata.getMimeType() != null ? metadata.getMimeType() : "Unknown";
            String modifiedStr = dateFormat.format(new Date(metadata.getModifiedAt()));
            
            // Check if this is a shared file (not owned by current user)
            String sharedFrom = null;
            String sharedAt = null;
            if (allSharedFileIds.contains(metadata.getFileId()) && !allOwnFileIds.contains(metadata.getFileId())) {
                com.cloudstorage.common.dto.Permission perm = permissionMap.get(metadata.getFileId());
                if (perm != null && perm.getGrantedBy() != null) {
                    sharedFrom = getUsernameById(perm.getGrantedBy());
                    if (perm.getGrantedAt() != null) {
                        sharedAt = dateFormat.format(new Date(perm.getGrantedAt()));
                    }
                }
            }
            
            FileItem item = new FileItem(
                metadata.getFileId(),
                metadata.getFilename(),
                sizeStr,
                typeStr,
                modifiedStr,
                sharedFrom,
                sharedAt
            );
            fileTable.getItems().add(item);
        }
    }
    
    /**
     * Format file size in human-readable format.
     */
    private String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format("%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }
    
    /**
     * Get file category from MIME type and filename.
     */
    private String getFileCategory(String mimeType, String filename) {
        // First check by file extension (more reliable)
        if (filename != null) {
            String lowerName = filename.toLowerCase();
            if (lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") || 
                lowerName.endsWith(".png") || lowerName.endsWith(".gif") || 
                lowerName.endsWith(".bmp") || lowerName.endsWith(".svg") ||
                lowerName.endsWith(".webp") || lowerName.endsWith(".ico")) {
                return "Images";
            }
            if (lowerName.endsWith(".mp4") || lowerName.endsWith(".avi") || 
                lowerName.endsWith(".mov") || lowerName.endsWith(".wmv") || 
                lowerName.endsWith(".flv") || lowerName.endsWith(".mkv") ||
                lowerName.endsWith(".webm") || lowerName.endsWith(".m4v")) {
                return "Videos";
            }
            if (lowerName.endsWith(".pdf") || lowerName.endsWith(".doc") || 
                lowerName.endsWith(".docx") || lowerName.endsWith(".txt") || 
                lowerName.endsWith(".rtf") || lowerName.endsWith(".odt") ||
                lowerName.endsWith(".xls") || lowerName.endsWith(".xlsx") ||
                lowerName.endsWith(".ppt") || lowerName.endsWith(".pptx") ||
                lowerName.endsWith(".csv") || lowerName.endsWith(".tex")) {
                return "Documents";
            }
        }
        
        // Fallback to MIME type
        if (mimeType == null) return "Documents"; // Default to Documents
        if (mimeType.startsWith("image/")) return "Images";
        if (mimeType.startsWith("video/")) return "Videos";
        if (mimeType.startsWith("audio/")) return "Documents"; // Audio files go to Documents
        if (mimeType.contains("pdf") || mimeType.contains("document") || 
            mimeType.contains("word") || mimeType.contains("excel") ||
            mimeType.contains("powerpoint") || mimeType.contains("text")) {
            return "Documents";
        }
        return "Documents"; // Default to Documents instead of "Other"
    }
    
    /**
     * Filter files by category.
     */
    private void filterFilesByCategory(String category) {
        filterFilesByCategoryAndOwnership(category, false);
    }
    
    /**
     * Filter files by category and ownership (own files vs shared files).
     */
    private void filterFilesByCategoryAndOwnership(String category, boolean showSharedOnly) {
        if (fileTable == null) {
            return;
        }
        
        fileTable.getItems().clear();
        
        // Get own files and shared files
        List<FileMetadata> ownFiles = fileService.listFiles(userId);
        
        com.cloudstorage.client.service.PermissionService permissionService = 
            new com.cloudstorage.client.service.PermissionService(databaseManager);
        List<com.cloudstorage.common.dto.Permission> permissions = permissionService.getUserPermissions(userId);
        
        // Create map of fileId -> permission for quick lookup
        java.util.Map<String, com.cloudstorage.common.dto.Permission> permissionMap = new java.util.HashMap<>();
        java.util.Set<String> sharedFileIds = new java.util.HashSet<>();
        for (com.cloudstorage.common.dto.Permission perm : permissions) {
            sharedFileIds.add(perm.getFileId());
            permissionMap.put(perm.getFileId(), perm);
        }
        
        List<FileMetadata> allFiles = fileService.listFiles(null);
        java.util.Set<String> ownFileIds = new java.util.HashSet<>();
        for (FileMetadata metadata : ownFiles) {
            ownFileIds.add(metadata.getFileId());
        }
        
        List<FileMetadata> sharedFiles = new java.util.ArrayList<>();
        for (FileMetadata metadata : allFiles) {
            if (sharedFileIds.contains(metadata.getFileId()) && !ownFileIds.contains(metadata.getFileId())) {
                sharedFiles.add(metadata);
            }
        }
        
        // Select which files to show
        List<FileMetadata> filesToShow = showSharedOnly ? sharedFiles : ownFiles;
        
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        
        int matchedCount = 0;
        for (FileMetadata metadata : filesToShow) {
            String fileCategory = getFileCategory(metadata.getMimeType(), metadata.getFilename());
            // Match category exactly
            if (category != null && category.equals(fileCategory)) {
                String sizeStr = formatFileSize(metadata.getSize());
                String typeStr = metadata.getMimeType() != null ? metadata.getMimeType() : "Unknown";
                String modifiedStr = dateFormat.format(new Date(metadata.getModifiedAt()));
                
                // For shared files, get shared from and shared at info
                String sharedFrom = null;
                String sharedAt = null;
                if (showSharedOnly) {
                    com.cloudstorage.common.dto.Permission perm = permissionMap.get(metadata.getFileId());
                    if (perm != null && perm.getGrantedBy() != null) {
                        sharedFrom = getUsernameById(perm.getGrantedBy());
                        if (perm.getGrantedAt() != null) {
                            sharedAt = dateFormat.format(new Date(perm.getGrantedAt()));
                        }
                    }
                }
                
                FileItem item = new FileItem(
                    metadata.getFileId(),
                    metadata.getFilename(),
                    sizeStr,
                    typeStr,
                    modifiedStr,
                    sharedFrom,
                    sharedAt
                );
                fileTable.getItems().add(item);
                matchedCount++;
            }
        }
        
        // Debug output
        System.out.println("Filtered files: category=" + category + ", showSharedOnly=" + showSharedOnly + 
                         ", totalFiles=" + filesToShow.size() + ", matched=" + matchedCount);
    }
    
    /**
     * Filter files by ownership (own files vs shared files).
     */
    private void filterFilesByOwnership(boolean showSharedOnly) {
        if (fileTable == null) {
            return;
        }
        
        fileTable.getItems().clear();
        
        // Get own files and shared files
        List<FileMetadata> ownFiles = fileService.listFiles(userId);
        
        com.cloudstorage.client.service.PermissionService permissionService = 
            new com.cloudstorage.client.service.PermissionService(databaseManager);
        List<com.cloudstorage.common.dto.Permission> permissions = permissionService.getUserPermissions(userId);
        
        // Create map of fileId -> permission for quick lookup
        java.util.Map<String, com.cloudstorage.common.dto.Permission> permissionMap = new java.util.HashMap<>();
        java.util.Set<String> sharedFileIds = new java.util.HashSet<>();
        for (com.cloudstorage.common.dto.Permission perm : permissions) {
            sharedFileIds.add(perm.getFileId());
            permissionMap.put(perm.getFileId(), perm);
        }
        
        List<FileMetadata> allFiles = fileService.listFiles(null);
        java.util.Set<String> ownFileIds = new java.util.HashSet<>();
        for (FileMetadata metadata : ownFiles) {
            ownFileIds.add(metadata.getFileId());
        }
        
        List<FileMetadata> sharedFiles = new java.util.ArrayList<>();
        for (FileMetadata metadata : allFiles) {
            if (sharedFileIds.contains(metadata.getFileId()) && !ownFileIds.contains(metadata.getFileId())) {
                sharedFiles.add(metadata);
            }
        }
        
        // Select which files to show
        List<FileMetadata> filesToShow = showSharedOnly ? sharedFiles : ownFiles;
        
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        
        for (FileMetadata metadata : filesToShow) {
            String sizeStr = formatFileSize(metadata.getSize());
            String typeStr = metadata.getMimeType() != null ? metadata.getMimeType() : "Unknown";
            String modifiedStr = dateFormat.format(new Date(metadata.getModifiedAt()));
            
            // For shared files, get shared from and shared at info
            String sharedFrom = null;
            String sharedAt = null;
            if (showSharedOnly) {
                com.cloudstorage.common.dto.Permission perm = permissionMap.get(metadata.getFileId());
                if (perm != null && perm.getGrantedBy() != null) {
                    sharedFrom = getUsernameById(perm.getGrantedBy());
                    if (perm.getGrantedAt() != null) {
                        sharedAt = dateFormat.format(new Date(perm.getGrantedAt()));
                    }
                }
            }
            
            FileItem item = new FileItem(
                metadata.getFileId(),
                metadata.getFilename(),
                sizeStr,
                typeStr,
                modifiedStr,
                sharedFrom,
                sharedAt
            );
            fileTable.getItems().add(item);
        }
        
        System.out.println("Filtered by ownership: showSharedOnly=" + showSharedOnly + ", files=" + filesToShow.size());
    }
    
    /**
     * Filter and show all files (own files + shared files).
     */
    private void filterAllFiles() {
        if (fileTable == null) {
            return;
        }
        
        fileTable.getItems().clear();
        
        // Get own files and shared files
        List<FileMetadata> ownFiles = fileService.listFiles(userId);
        
        com.cloudstorage.client.service.PermissionService permissionService = 
            new com.cloudstorage.client.service.PermissionService(databaseManager);
        List<com.cloudstorage.common.dto.Permission> permissions = permissionService.getUserPermissions(userId);
        
        // Create map of fileId -> permission for quick lookup
        java.util.Map<String, com.cloudstorage.common.dto.Permission> permissionMap = new java.util.HashMap<>();
        java.util.Set<String> sharedFileIds = new java.util.HashSet<>();
        for (com.cloudstorage.common.dto.Permission perm : permissions) {
            sharedFileIds.add(perm.getFileId());
            permissionMap.put(perm.getFileId(), perm);
        }
        
        List<FileMetadata> allFiles = fileService.listFiles(null);
        java.util.Set<String> ownFileIds = new java.util.HashSet<>();
        for (FileMetadata metadata : ownFiles) {
            ownFileIds.add(metadata.getFileId());
        }
        
        // Combine own files and shared files
        List<FileMetadata> sharedFiles = new java.util.ArrayList<>();
        for (FileMetadata metadata : allFiles) {
            if (sharedFileIds.contains(metadata.getFileId()) && !ownFileIds.contains(metadata.getFileId())) {
                sharedFiles.add(metadata);
            }
        }
        
        // Combine all files
        List<FileMetadata> allFilesToShow = new java.util.ArrayList<>(ownFiles);
        allFilesToShow.addAll(sharedFiles);
        
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        
        for (FileMetadata metadata : allFilesToShow) {
            String sizeStr = formatFileSize(metadata.getSize());
            String typeStr = metadata.getMimeType() != null ? metadata.getMimeType() : "Unknown";
            String modifiedStr = dateFormat.format(new Date(metadata.getModifiedAt()));
            
            // Check if this is a shared file (not owned by current user)
            String sharedFrom = null;
            String sharedAt = null;
            if (sharedFileIds.contains(metadata.getFileId()) && !ownFileIds.contains(metadata.getFileId())) {
                com.cloudstorage.common.dto.Permission perm = permissionMap.get(metadata.getFileId());
                if (perm != null && perm.getGrantedBy() != null) {
                    sharedFrom = getUsernameById(perm.getGrantedBy());
                    if (perm.getGrantedAt() != null) {
                        sharedAt = dateFormat.format(new Date(perm.getGrantedAt()));
                    }
                }
            }
            
            FileItem item = new FileItem(
                metadata.getFileId(),
                metadata.getFilename(),
                sizeStr,
                typeStr,
                modifiedStr,
                sharedFrom,
                sharedAt
            );
            fileTable.getItems().add(item);
        }
        
        System.out.println("Filtered all files: total=" + allFilesToShow.size());
    }
    
    /**
     * Get username by user ID.
     */
    private String getUsernameById(Long userId) {
        if (userId == null) {
            return "Unknown";
        }
        try (java.sql.Connection conn = databaseManager.getConnection()) {
            String sql = "SELECT username FROM users WHERE id = ?";
            try (java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setLong(1, userId);
                try (java.sql.ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getString("username");
                    }
                }
            }
        } catch (java.sql.SQLException e) {
            System.err.println("Error getting username: " + e.getMessage());
        }
        return "Unknown";
    }
    
    /**
     * Handle file open/preview.
     */
    private void handleFileOpen(FileItem selected) {
        final String fileId = selected.getFileId();
        final String fileName = selected.getName();
        
        // Just open the file - no dialog here, dialog will show when closing
        openFileFresh(selected, fileId, fileName);
    }
    
    /**
     * Download and open a file fresh.
     */
    private void openFileFresh(FileItem selected, String fileId, String fileName) {
        updateStatus("Opening: " + fileName);
        showProgress(true);
        
        try {
            java.io.File tempDir = new java.io.File(System.getProperty("java.io.tmpdir"));
            java.io.File tempFile = new java.io.File(tempDir, fileName);
            // Add timestamp to avoid conflicts if file already exists
            if (tempFile.exists()) {
                String nameWithoutExt = fileName;
                String ext = "";
                int lastDot = nameWithoutExt.lastIndexOf('.');
                if (lastDot > 0) {
                    ext = nameWithoutExt.substring(lastDot);
                    nameWithoutExt = nameWithoutExt.substring(0, lastDot);
                }
                tempFile = new java.io.File(tempDir, nameWithoutExt + "_" + System.currentTimeMillis() + ext);
            }
            
            final java.io.File finalTempFile = tempFile;
            
            // Download in background Task to avoid blocking UI
            // Use Task's built-in progress mechanism for better VM compatibility
            Task<java.io.File> downloadTask = new Task<java.io.File>() {
                @Override
                protected java.io.File call() throws Exception {
                    System.out.println("Download task started for file: " + fileName);
                    try {
                        // Use Task's updateProgress and updateMessage methods (thread-safe, VM-friendly)
                        // Also directly update UI as fallback for VM JavaFX issues
                        fileService.downloadFile(fileId, finalTempFile, progress -> {
                            try {
                                System.out.println("Progress update: " + (progress * 100) + "%");
                                // Use Task's built-in progress update (automatically thread-safe)
                                updateProgress(progress, 1.0);
                                // Use Task's message property (automatically thread-safe, bound to statusLabel)
                                updateMessage(String.format("Downloading: %.0f%%", progress * 100));
                                
                                // Also directly update progress bar as fallback for VM JavaFX binding issues
                                // This ensures UI updates even if property binding doesn't work
                                Platform.runLater(() -> {
                                    try {
                                        progressBar.setProgress(progress);
                                        updateStatus(String.format("Downloading: %.0f%%", progress * 100));
                                    } catch (Exception ex) {
                                        // Ignore - property binding should handle it
                                    }
                                });
                            } catch (Exception ex) {
                                System.err.println("Error in progress callback: " + ex.getMessage());
                                ex.printStackTrace();
                            }
                        });
                        System.out.println("Download task completed successfully");
                        return finalTempFile;
                    } catch (Exception ex) {
                        System.err.println("Download task failed: " + ex.getMessage());
                        ex.printStackTrace();
                        throw ex;
                    }
                }
            };
            
            // Bind progress bar to task's progress property (automatic updates)
            progressBar.progressProperty().bind(downloadTask.progressProperty());
            
            downloadTask.setOnSucceeded(e -> {
                System.out.println("Download task onSucceeded callback triggered");
                // Always use Platform.runLater to ensure UI updates happen
                Platform.runLater(() -> {
                    try {
                        // Unbind when done and ensure progress is at 100%
                        progressBar.progressProperty().unbind();
                        statusLabel.textProperty().unbind();
                        progressBar.setProgress(1.0); // Ensure it's at 100%
                        showProgress(false);
                        handleDownloadSuccess(finalTempFile, fileId, fileName);
                    } catch (Exception ex) {
                        System.err.println("Error in onSucceeded Platform.runLater: " + ex.getMessage());
                        ex.printStackTrace();
                        progressBar.progressProperty().unbind();
                        statusLabel.textProperty().unbind();
                        progressBar.setProgress(0);
                        showProgress(false);
                        updateStatus("Failed to process file: " + ex.getMessage());
                    }
                });
            });
            
            downloadTask.setOnFailed(e -> {
                System.err.println("Download task onFailed callback triggered");
                // Unbind progress bar when failed
                progressBar.progressProperty().unbind();
                Throwable error = downloadTask.getException();
                System.err.println("Download failed: " + (error != null ? error.getMessage() : "Unknown error"));
                if (error != null) {
                    error.printStackTrace();
                }
                
                try {
                    if (Platform.isFxApplicationThread()) {
                        showProgress(false);
                        updateStatus("Failed to open file: " + (error != null ? error.getMessage() : "Unknown error"));
                        if (error instanceof Exception) {
                            DialogUtil.showException("Open Error", "Failed to open file", (Exception) error);
                        } else {
                            DialogUtil.showException("Open Error", "Failed to open file", new Exception(error != null ? error.getMessage() : "Unknown error"));
                        }
                    } else {
                        Platform.runLater(() -> {
                            showProgress(false);
                            updateStatus("Failed to open file: " + (error != null ? error.getMessage() : "Unknown error"));
                            if (error instanceof Exception) {
                                DialogUtil.showException("Open Error", "Failed to open file", (Exception) error);
                            } else {
                                DialogUtil.showException("Open Error", "Failed to open file", new Exception(error != null ? error.getMessage() : "Unknown error"));
                            }
                        });
                    }
                } catch (Exception ex) {
                    System.err.println("Error in onFailed handler: " + ex.getMessage());
                    ex.printStackTrace();
                }
            });
            
            // Start the download task
            new Thread(downloadTask).start();
            
        } catch (Exception e) {
            showProgress(false);
            updateStatus("Failed to open file: " + e.getMessage());
            DialogUtil.showException("Open Error", "Failed to open file", e);
        }
    }
    
    /**
     * Helper method to handle download success - extracted to avoid code duplication
     * and ensure proper error handling in VM environment.
     */
    private void handleDownloadSuccess(java.io.File finalTempFile, String fileId, String fileName) {
        try {
            showProgress(false);
            System.out.println("handleDownloadSuccess called for file: " + fileName);
            System.out.println("File path: " + finalTempFile.getAbsolutePath());
            System.out.println("File exists: " + finalTempFile.exists());
            
            // Calculate original checksum
            byte[] fileBytes = java.nio.file.Files.readAllBytes(finalTempFile.toPath());
            long originalChecksum = com.cloudstorage.common.util.CRC32Util.calculate(fileBytes);
            System.out.println("File checksum calculated: " + originalChecksum);
            
            // Track this opened file
            openedFiles.put(fileId, new OpenFileInfo(finalTempFile, originalChecksum));
            System.out.println("File tracked in openedFiles map");
            
            // Open file with system default application
            // Use a background thread with timeout to prevent hanging in VM
            if (java.awt.Desktop.isDesktopSupported()) {
                System.out.println("Desktop is supported, attempting to open file in background thread...");
                // Run file opening in a separate thread with timeout to prevent hanging
                Thread openThread = new Thread(() -> {
                    try {
                        System.out.println("Calling Desktop.open()...");
                        java.awt.Desktop.getDesktop().open(finalTempFile);
                        System.out.println("File opened successfully with Desktop.open()");
                        Platform.runLater(() -> {
                            updateStatus("Opened: " + fileName);
                        });
                    } catch (java.io.IOException e) {
                        System.err.println("Failed to open file with Desktop.open(): " + e.getMessage());
                        e.printStackTrace();
                        System.err.println("This usually means:");
                        System.err.println("  1. No application is associated with this file type");
                        System.err.println("  2. VM display server is not properly configured");
                        System.err.println("  3. File permissions issue");
                        Platform.runLater(() -> {
                            updateStatus("Downloaded: " + fileName + " (saved to " + finalTempFile.getAbsolutePath() + ")");
                            DialogUtil.showInformation("File Downloaded", 
                                "File downloaded successfully but could not be opened automatically.",
                                "File saved to: " + finalTempFile.getAbsolutePath() + "\n\n" +
                                "You can open it manually from the file manager.");
                        });
                    } catch (Exception e) {
                        System.err.println("Unexpected error opening file: " + e.getMessage());
                        e.printStackTrace();
                        Platform.runLater(() -> {
                            updateStatus("Downloaded: " + fileName + " (saved to " + finalTempFile.getAbsolutePath() + ")");
                            DialogUtil.showInformation("File Downloaded", 
                                "File downloaded successfully.",
                                "File saved to: " + finalTempFile.getAbsolutePath());
                        });
                    }
                });
                openThread.setDaemon(true); // Don't prevent JVM shutdown
                openThread.start();
                
                // Set a timeout to detect if Desktop.open() hangs
                Thread timeoutThread = new Thread(() -> {
                    try {
                        Thread.sleep(3000); // 3 second timeout
                        if (openThread.isAlive()) {
                            System.err.println("WARNING: Desktop.open() appears to be hanging (thread still alive after 3 seconds)");
                            System.err.println("This is common in VM environments where Desktop integration doesn't work properly");
                            Platform.runLater(() -> {
                                updateStatus("Downloaded: " + fileName + " (saved to " + finalTempFile.getAbsolutePath() + ")");
                                DialogUtil.showInformation("File Downloaded", 
                                    "File downloaded successfully.",
                                    "File opening timed out (common in VM environments).\n\n" +
                                    "File saved to: " + finalTempFile.getAbsolutePath() + "\n\n" +
                                    "You can open it manually from the file manager.");
                            });
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                timeoutThread.setDaemon(true);
                timeoutThread.start();
                
                // Show immediate success message (don't wait for file to open)
                updateStatus("Downloaded: " + fileName + " (opening...)");
            } else {
                System.out.println("Desktop is NOT supported in this environment (likely VM/headless)");
                updateStatus("Downloaded: " + fileName + " (saved to " + finalTempFile.getAbsolutePath() + ")");
                DialogUtil.showInformation("File Downloaded", 
                    "File downloaded successfully.",
                    "Desktop integration is not available in this environment.\n" +
                    "File saved to: " + finalTempFile.getAbsolutePath() + "\n\n" +
                    "You can open it manually from the file manager.");
            }
        } catch (Exception ex) {
            System.err.println("Error in handleDownloadSuccess: " + ex.getMessage());
            ex.printStackTrace();
            updateStatus("Failed to process file: " + ex.getMessage());
            DialogUtil.showException("Error", "Failed to process file", ex);
        }
    }
    
    
    /**
     * Handle edit file action - allows users to update file content.
     */
    private void handleEditFile() {
        FileItem selected = fileTable.getSelectionModel().getSelectedItem();
        if (selected == null || selected.getFileId() == null) {
            updateStatus("Please select a file to edit");
            return;
        }
        
        // Make final for inner classes
        final FileItem finalSelected = selected;
        final String selectedFileId = selected.getFileId();
        final String selectedFileName = selected.getName();
        
        // Download file to user's Downloads folder (or home directory if Downloads doesn't exist)
        File tempFile = null;
        // Try to use Downloads folder, fallback to home directory
        java.io.File downloadDir = new java.io.File(System.getProperty("user.home"), "Downloads");
        if (!downloadDir.exists() || !downloadDir.isDirectory()) {
            downloadDir = new java.io.File(System.getProperty("user.home"));
        }
        
        // Create temp file with a unique name to avoid conflicts
        // The original filename will be preserved when saving (handled in FileService.updateFile)
        String nameWithoutExt = selectedFileName;
        String ext = "";
        int lastDot = nameWithoutExt.lastIndexOf('.');
        if (lastDot > 0) {
            ext = nameWithoutExt.substring(lastDot);
            nameWithoutExt = nameWithoutExt.substring(0, lastDot);
        }
        // Use timestamp-based unique name (behind the scenes, not visible to user after save)
        String tempFileName = "." + nameWithoutExt + "_" + System.currentTimeMillis() + ext;
        tempFile = new File(downloadDir, tempFileName);
        // Don't delete on exit - user might want to save it
        
        final File finalTempFile = tempFile;
        
        updateStatus("Downloading file for editing: " + selected.getName());
        showProgress(true);
        
        // Download in background
        Task<File> downloadTask = new Task<File>() {
            @Override
            protected File call() throws Exception {
                fileService.downloadFile(selectedFileId, finalTempFile, progress -> {
                    Platform.runLater(() -> {
                        progressBar.setProgress(progress);
                        updateStatus(String.format("Downloading: %.0f%%", progress * 100));
                    });
                });
                return finalTempFile;
            }
        };
        
        downloadTask.setOnSucceeded(e -> {
            Platform.runLater(() -> {
                showProgress(false);
                // Open file in system default editor
                try {
                    java.awt.Desktop.getDesktop().open(finalTempFile);
                    updateStatus("File opened for editing: " + selectedFileName);
                    
                    // Track this file as opened for editing (so we can detect changes later)
                    try {
                        byte[] fileBytes = java.nio.file.Files.readAllBytes(finalTempFile.toPath());
                        long originalChecksum = com.cloudstorage.common.util.CRC32Util.calculate(fileBytes);
                        openedFiles.put(selectedFileId, new OpenFileInfo(finalTempFile, originalChecksum));
                    } catch (Exception ex) {
                        System.err.println("Failed to track file for editing: " + ex.getMessage());
                    }
                    
                    // Note: We don't show popup immediately - it will show when user tries to open the file again
                    // or when they interact with the file in the app
                } catch (Exception ex) {
                    DialogUtil.showException("Error", "Failed to open file for editing", ex);
                }
            });
        });
        
        downloadTask.setOnFailed(e -> {
            Platform.runLater(() -> {
                showProgress(false);
                Throwable ex = downloadTask.getException();
                DialogUtil.showException("Error", "Failed to download file for editing", (Exception) ex);
            });
        });
        
        new Thread(downloadTask).start();
    }
    
    /**
     * Upload updated file content.
     */
    private void handleUploadUpdatedFile(String fileId, File updatedFile) {
        updateStatus("Uploading updated file...");
        showProgress(true);
        
        Task<Void> updateTask = new Task<Void>() {
            @Override
            protected Void call() throws Exception {
                fileService.updateFile(fileId, updatedFile, userId, progress -> {
                    Platform.runLater(() -> {
                        progressBar.setProgress(progress);
                        updateStatus(String.format("Uploading: %.0f%%", progress * 100));
                    });
                });
                return null;
            }
        };
        
        updateTask.setOnSucceeded(e -> {
            Platform.runLater(() -> {
                showProgress(false);
                updateStatus("File updated successfully");
                
                // Update the tracking info with new checksum after successful upload
                try {
                    byte[] fileBytes = java.nio.file.Files.readAllBytes(updatedFile.toPath());
                    long newChecksum = com.cloudstorage.common.util.CRC32Util.calculate(fileBytes);
                    OpenFileInfo updatedInfo = openedFiles.get(fileId);
                    if (updatedInfo != null) {
                        // Update with new checksum
                        openedFiles.put(fileId, new OpenFileInfo(updatedInfo.localFile, newChecksum));
                    }
                } catch (Exception ex) {
                    System.err.println("Failed to update checksum tracking: " + ex.getMessage());
                }
                
                refreshFileList();
                refreshFileTree();
                DialogUtil.showSuccess("File Updated", "File updated successfully", 
                    "The file has been updated and saved.");
            });
        });
        
        updateTask.setOnFailed(e -> {
            Platform.runLater(() -> {
                showProgress(false);
                Throwable ex = updateTask.getException();
                DialogUtil.showException("Error", "Failed to update file", (Exception) ex);
            });
        });
        
        new Thread(updateTask).start();
    }
    
    /**
     * Upload updated file and close it after successful save.
     */
    private void handleUploadUpdatedFileAndClose(String fileId, File updatedFile, String fileName) {
        System.out.println("[FILE EDIT] Starting upload for file: " + fileName + " (ID: " + fileId + ")");
        updateStatus("Uploading updated file...");
        showProgress(true);
        
        // Verify file exists and has content
        if (!updatedFile.exists()) {
            Platform.runLater(() -> {
                showProgress(false);
                DialogUtil.showError("Save Failed", "File not found", 
                    "The file to save could not be found. Please try editing the file again.");
            });
            return;
        }
        
        try {
            long fileSize = java.nio.file.Files.size(updatedFile.toPath());
            System.out.println("[FILE EDIT] File size: " + fileSize + " bytes");
            if (fileSize == 0) {
                Platform.runLater(() -> {
                    showProgress(false);
                    DialogUtil.showWarning("Save Warning", "Empty file", 
                        "The file appears to be empty. Are you sure you want to save it?");
                });
            }
        } catch (Exception e) {
            System.err.println("[FILE EDIT] Error checking file size: " + e.getMessage());
        }
        
        Task<Void> updateTask = new Task<Void>() {
            @Override
            protected Void call() throws Exception {
                System.out.println("[FILE EDIT] Calling fileService.updateFile()...");
                try {
                    fileService.updateFile(fileId, updatedFile, userId, progress -> {
                        Platform.runLater(() -> {
                            progressBar.setProgress(progress);
                            updateStatus(String.format("Uploading: %.0f%%", progress * 100));
                        });
                    });
                    System.out.println("[FILE EDIT] fileService.updateFile() completed successfully");
                } catch (Exception e) {
                    System.err.println("[FILE EDIT] Error in fileService.updateFile(): " + e.getMessage());
                    e.printStackTrace();
                    throw e;
                }
                return null;
            }
        };
        
        updateTask.setOnSucceeded(e -> {
            Platform.runLater(() -> {
                System.out.println("[FILE EDIT] Upload task succeeded");
                showProgress(false);
                updateStatus("File saved and closed: " + fileName);
                
                // Remove from tracking and delete local temp file
                OpenFileInfo openInfo = openedFiles.remove(fileId);
                if (openInfo != null && openInfo.localFile.exists()) {
                    try {
                        boolean deleted = openInfo.localFile.delete();
                        System.out.println("[FILE EDIT] Local temp file deleted: " + deleted);
                    } catch (Exception ex) {
                        System.err.println("[FILE EDIT] Error deleting temp file: " + ex.getMessage());
                    }
                }
                
                refreshFileList();
                refreshFileTree();
                DialogUtil.showSuccess("File Saved", "File saved and closed", 
                    "The file has been updated and saved successfully.");
            });
        });
        
        updateTask.setOnFailed(e -> {
            Platform.runLater(() -> {
                System.out.println("[FILE EDIT] Upload task failed");
                showProgress(false);
                Throwable ex = updateTask.getException();
                System.err.println("[FILE EDIT] Exception: " + ex.getMessage());
                if (ex != null) {
                    ex.printStackTrace();
                }
                String errorMessage = "The file could not be saved.";
                if (ex != null) {
                    errorMessage += " Error: " + ex.getMessage();
                    DialogUtil.showException("Error", "Failed to save file", (Exception) ex);
                } else {
                    DialogUtil.showError("Error", "Failed to save file", errorMessage);
                }
            });
        });
        
        new Thread(updateTask).start();
    }
    
    /**
     * Handle save file action - saves the currently edited file.
     */
    private void handleSaveFile() {
        FileItem selected = fileTable.getSelectionModel().getSelectedItem();
        if (selected == null || selected.getFileId() == null) {
            updateStatus("Please select a file to save");
            return;
        }
        
        String fileId = selected.getFileId();
        String fileName = selected.getName();
        
        // Check if file is currently opened
        OpenFileInfo openInfo = openedFiles.get(fileId);
        if (openInfo == null) {
            updateStatus("File is not currently open for editing: " + fileName);
            DialogUtil.showWarning("Save File", "File not open", 
                "Please open the file for editing first using 'Edit File'.");
            return;
        }
        
        // Check if file exists
        if (!openInfo.localFile.exists()) {
            updateStatus("Local file not found: " + fileName);
            DialogUtil.showWarning("Save File", "File not found", 
                "The local file could not be found. Please re-open the file for editing.");
            openedFiles.remove(fileId);
            return;
        }
        
        // Check if file has been modified
        boolean isModified = false;
        try {
            byte[] currentFileBytes = java.nio.file.Files.readAllBytes(openInfo.localFile.toPath());
            long currentChecksum = com.cloudstorage.common.util.CRC32Util.calculate(currentFileBytes);
            isModified = (currentChecksum != openInfo.originalChecksum);
        } catch (Exception e) {
            System.err.println("Failed to check file status: " + e.getMessage());
            e.printStackTrace();
            DialogUtil.showException("Error", "Failed to check file status", e);
            return;
        }
        
        if (!isModified) {
            updateStatus("File has no unsaved changes: " + fileName);
            DialogUtil.showInformation("Save File", "No changes", 
                "The file has no unsaved changes.");
            return;
        }
        
        // Save the file
        updateStatus("Saving file: " + fileName);
        handleUploadUpdatedFile(fileId, openInfo.localFile);
    }
    
    /**
     * Handle close file action - checks for unsaved changes and prompts to save.
     */
    private void handleCloseFile() {
        FileItem selected = fileTable.getSelectionModel().getSelectedItem();
        if (selected == null || selected.getFileId() == null) {
            updateStatus("Please select a file to close");
            return;
        }
        
        String fileId = selected.getFileId();
        String fileName = selected.getName();
        
        // Check if file is currently opened
        OpenFileInfo openInfo = openedFiles.get(fileId);
        if (openInfo == null) {
            updateStatus("File is not currently open: " + fileName);
            return;
        }
        
        // Check if file has been modified
        boolean isModified = false;
        try {
            if (openInfo.localFile.exists()) {
                byte[] currentFileBytes = java.nio.file.Files.readAllBytes(openInfo.localFile.toPath());
                long currentChecksum = com.cloudstorage.common.util.CRC32Util.calculate(currentFileBytes);
                isModified = (currentChecksum != openInfo.originalChecksum);
            }
        } catch (Exception e) {
            System.err.println("Failed to check file status: " + e.getMessage());
            // If we can't check, assume not modified and just close
        }
        
        if (isModified) {
            // File has been modified - show save dialog
            javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
                javafx.scene.control.Alert.AlertType.CONFIRMATION);
            alert.setTitle("Save Changes?");
            alert.setHeaderText("Save changes to " + fileName + "?");
            alert.setContentText("The file has been modified. Do you want to save the changes before closing?");
            
            javafx.scene.control.ButtonType yesButton = new javafx.scene.control.ButtonType("Yes");
            javafx.scene.control.ButtonType noButton = new javafx.scene.control.ButtonType("No");
            javafx.scene.control.ButtonType cancelButton = new javafx.scene.control.ButtonType("Cancel");
            
            alert.getButtonTypes().setAll(yesButton, noButton, cancelButton);
            
            java.util.Optional<javafx.scene.control.ButtonType> result = alert.showAndWait();
            
            if (!result.isPresent() || result.get() == cancelButton) {
                // Cancel or closed dialog - don't close
                updateStatus("Close cancelled");
                return;
            }
            
            javafx.scene.control.ButtonType choice = result.get();
            
            if (choice == yesButton) {
                // Save changes - upload the modified file and close after save
                System.out.println("[FILE EDIT] Saving changes to file: " + fileName);
                handleUploadUpdatedFileAndClose(fileId, openInfo.localFile, fileName);
                return; // Don't close here, wait for save to complete
            } else if (choice == noButton) {
                // Don't save - just close
                openedFiles.remove(fileId);
                try {
                    if (openInfo.localFile.exists()) {
                        openInfo.localFile.delete();
                    }
                } catch (Exception e) {
                    // Ignore deletion errors
                }
                updateStatus("File closed without saving: " + fileName);
            }
        } else {
            // File not modified - just close
            openedFiles.remove(fileId);
            try {
                if (openInfo.localFile.exists()) {
                    openInfo.localFile.delete();
                }
            } catch (Exception e) {
                // Ignore deletion errors
            }
            updateStatus("File closed: " + fileName);
        }
    }
    
    /**
     * Handle share file action - allows users to share files with other users.
     */
    private void handleShareFile() {
        FileItem selected = fileTable.getSelectionModel().getSelectedItem();
        if (selected == null || selected.getFileId() == null) {
            updateStatus("Please select a file to share");
            return;
        }
        
        // Make final for inner classes
        final FileItem finalSelected = selected;
        final String selectedFileId = selected.getFileId();
        final String selectedFileName = selected.getName();
        
        // Get list of all users
        List<com.cloudstorage.client.service.AdminService.UserInfo> allUsers = adminService.listUsers();
        if (allUsers.isEmpty()) {
            DialogUtil.showWarning("No Users", "No other users found", 
                "There are no other users to share with.");
            return;
        }
        
        // Create dialog for sharing
        javafx.scene.control.Dialog<java.util.Map<String, Object>> dialog = 
            new javafx.scene.control.Dialog<>();
        dialog.setTitle("Share File");
        dialog.setHeaderText("Share: " + selectedFileName);
        dialog.setContentText("Select user and permissions:");
        
        javafx.scene.control.ButtonType shareButtonType = 
            new javafx.scene.control.ButtonType("Share", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(shareButtonType, javafx.scene.control.ButtonType.CANCEL);
        
        // Create form
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20, 150, 10, 10));
        
        javafx.scene.control.ComboBox<String> userCombo = new javafx.scene.control.ComboBox<>();
        for (com.cloudstorage.client.service.AdminService.UserInfo user : allUsers) {
            if (!user.getId().equals(userId)) { // Exclude current user
                userCombo.getItems().add(user.getUsername() + " (ID: " + user.getId() + ")");
            }
        }
        userCombo.setPromptText("Select user");
        
        javafx.scene.control.CheckBox readCheck = new javafx.scene.control.CheckBox("Read");
        readCheck.setSelected(true);
        javafx.scene.control.CheckBox writeCheck = new javafx.scene.control.CheckBox("Write");
        
        grid.add(new javafx.scene.control.Label("User:"), 0, 0);
        grid.add(userCombo, 1, 0);
        grid.add(new javafx.scene.control.Label("Permissions:"), 0, 1);
        javafx.scene.layout.HBox permBox = new javafx.scene.layout.HBox(10);
        permBox.getChildren().addAll(readCheck, writeCheck);
        grid.add(permBox, 1, 1);
        
        dialog.getDialogPane().setContent(grid);
        
        // Enable/disable share button
        javafx.scene.control.Button shareButton = (javafx.scene.control.Button) 
            dialog.getDialogPane().lookupButton(shareButtonType);
        shareButton.setDisable(true);
        
        userCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            shareButton.setDisable(newVal == null);
        });
        
        // Convert result
        dialog.setResultConverter(dialogButton -> {
            if (dialogButton == shareButtonType) {
                String selectedUser = userCombo.getValue();
                if (selectedUser != null) {
                    // Extract user ID from selection
                    Long targetUserId = Long.parseLong(
                        selectedUser.substring(selectedUser.indexOf("ID: ") + 4, selectedUser.indexOf(")")));
                    
                    java.util.Map<String, Object> result = new java.util.HashMap<>();
                    result.put("userId", targetUserId);
                    result.put("read", readCheck.isSelected());
                    result.put("write", writeCheck.isSelected());
                    result.put("userDisplay", selectedUser);
                    return result;
                }
            }
            return null;
        });
        
        java.util.Optional<java.util.Map<String, Object>> result = dialog.showAndWait();
        result.ifPresent(shareData -> {
            Long targetUserId = (Long) shareData.get("userId");
            boolean read = (Boolean) shareData.get("read");
            boolean write = (Boolean) shareData.get("write");
            String userDisplay = (String) shareData.get("userDisplay");
            
            // Grant permissions
            com.cloudstorage.client.service.PermissionService permissionService = 
                new com.cloudstorage.client.service.PermissionService(databaseManager);
            
            boolean success = true;
            if (read) {
                success = permissionService.grantPermission(
                    selectedFileId, targetUserId, 
                    com.cloudstorage.common.dto.Permission.PermissionType.READ, userId);
            }
            if (write && success) {
                success = permissionService.grantPermission(
                    selectedFileId, targetUserId, 
                    com.cloudstorage.common.dto.Permission.PermissionType.WRITE, userId);
            }
            
            if (success) {
                DialogUtil.showSuccess("File Shared", "File shared successfully", 
                    "File has been shared with " + userDisplay + 
                    "\nPermissions: " + (read ? "Read" : "") + 
                    (read && write ? ", " : "") + (write ? "Write" : ""));
                updateStatus("File shared: " + selectedFileName);
            } else {
                DialogUtil.showError("Share Failed", "Failed to share file", 
                    "Could not grant permissions. Please try again.");
            }
        });
    }
    
    /**
     * Create context menu for file table (right-click menu).
     */
    private ContextMenu createFileContextMenu() {
        ContextMenu contextMenu = new ContextMenu();
        
        MenuItem openItem = new MenuItem("Open");
        openItem.setOnAction(e -> {
            FileItem selected = fileTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                handleFileOpen(selected);
            }
        });
        
        MenuItem downloadItem = new MenuItem("Download");
        downloadItem.setOnAction(e -> handleDownload());
        
        MenuItem renameItem = new MenuItem("Rename");
        renameItem.setOnAction(e -> handleRename());
        
        MenuItem editItem = new MenuItem("Edit File...");
        editItem.setOnAction(e -> handleEditFile());
        MenuItem saveItem = new MenuItem("Save File");
        saveItem.setOnAction(e -> handleSaveFile());
        
        MenuItem shareItem = new MenuItem("Share File...");
        shareItem.setOnAction(e -> handleShareFile());
        
        MenuItem deleteItem = new MenuItem("Delete");
        deleteItem.setStyle(ColorScheme.STYLE_BUTTON_DANGER);
        deleteItem.setOnAction(e -> handleDelete());
        
        contextMenu.getItems().addAll(
            openItem,
            new SeparatorMenuItem(),
            downloadItem,
            renameItem,
            editItem,
            saveItem,
            shareItem,
            new SeparatorMenuItem(),
            deleteItem
        );
        
        return contextMenu;
    }
    
    /**
     * Handle rename file action.
     */
    private void handleRename() {
        FileItem selected = fileTable.getSelectionModel().getSelectedItem();
        if (selected == null || selected.getFileId() == null) {
            updateStatus("Please select a file to rename");
            DialogUtil.showWarning("No Selection", "No file selected", 
                "Please select a file to rename.");
            return;
        }
        
        // Show rename dialog
        javafx.scene.control.TextInputDialog dialog = new javafx.scene.control.TextInputDialog(selected.getName());
        dialog.setTitle("Rename File");
        dialog.setHeaderText("Enter new filename");
        dialog.setContentText("Filename:");
        
        java.util.Optional<String> result = dialog.showAndWait();
        result.ifPresent(newName -> {
            if (newName.trim().isEmpty()) {
                DialogUtil.showError("Invalid Name", "Filename cannot be empty", 
                    "Please enter a valid filename.");
                return;
            }
            
            // Validate filename
            if (!com.cloudstorage.common.util.FilenameValidator.isValid(newName.trim())) {
                DialogUtil.showError("Invalid Filename", "Filename contains invalid characters", 
                    "Filename cannot contain: < > : \" | ? * \\ /");
                return;
            }
            
            // Check if file with same name already exists
            List<com.cloudstorage.common.dto.FileMetadata> allFiles = fileService.listFiles(userId);
            for (com.cloudstorage.common.dto.FileMetadata file : allFiles) {
                if (file.getFilename().equals(newName.trim()) && !file.getFileId().equals(selected.getFileId())) {
                    DialogUtil.showError("Filename Exists", "A file with this name already exists", 
                        "Please choose a different filename.");
                    return;
                }
            }
            
            // Rename file
            try {
                boolean success = fileService.renameFile(selected.getFileId(), newName.trim());
                if (success) {
                    DialogUtil.showSuccess("File Renamed", "File renamed successfully", 
                        "File renamed from '" + selected.getName() + "' to '" + newName.trim() + "'");
                    updateStatus("File renamed: " + newName.trim());
                    refreshFileList();
                    refreshFileTree();
                } else {
                    DialogUtil.showError("Rename Failed", "Failed to rename file", 
                        "Could not rename the file. Please try again.");
                }
            } catch (Exception e) {
                DialogUtil.showException("Rename Error", "An error occurred while renaming", e);
            }
        });
    }
    
    /**
     * Handle change password action.
     */
    private void handleChangePassword() {
        javafx.scene.control.Dialog<java.util.Map<String, String>> dialog = 
            new javafx.scene.control.Dialog<>();
        dialog.setTitle("Change Password");
        dialog.setHeaderText("Update your password");
        
        javafx.scene.control.ButtonType changeButtonType = 
            new javafx.scene.control.ButtonType("Change Password", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(changeButtonType, javafx.scene.control.ButtonType.CANCEL);
        
        // Create form
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20, 150, 10, 10));
        
        javafx.scene.control.PasswordField currentPassword = new javafx.scene.control.PasswordField();
        currentPassword.setPromptText("Current password");
        javafx.scene.control.PasswordField newPassword = new javafx.scene.control.PasswordField();
        newPassword.setPromptText("New password");
        javafx.scene.control.PasswordField confirmPassword = new javafx.scene.control.PasswordField();
        confirmPassword.setPromptText("Confirm new password");
        
        grid.add(new javafx.scene.control.Label("Current Password:"), 0, 0);
        grid.add(currentPassword, 1, 0);
        grid.add(new javafx.scene.control.Label("New Password:"), 0, 1);
        grid.add(newPassword, 1, 1);
        grid.add(new javafx.scene.control.Label("Confirm:"), 0, 2);
        grid.add(confirmPassword, 1, 2);
        
        dialog.getDialogPane().setContent(grid);
        
        // Enable/disable change button
        javafx.scene.control.Button changeButton = (javafx.scene.control.Button) 
            dialog.getDialogPane().lookupButton(changeButtonType);
        changeButton.setDisable(true);
        
        javafx.beans.value.ChangeListener<String> listener = (obs, oldVal, newVal) -> {
            changeButton.setDisable(
                currentPassword.getText().isEmpty() || 
                newPassword.getText().isEmpty() || 
                confirmPassword.getText().isEmpty()
            );
        };
        currentPassword.textProperty().addListener(listener);
        newPassword.textProperty().addListener(listener);
        confirmPassword.textProperty().addListener(listener);
        
        // Convert result
        dialog.setResultConverter(dialogButton -> {
            if (dialogButton == changeButtonType) {
                java.util.Map<String, String> result = new java.util.HashMap<>();
                result.put("current", currentPassword.getText());
                result.put("new", newPassword.getText());
                result.put("confirm", confirmPassword.getText());
                return result;
            }
            return null;
        });
        
        java.util.Optional<java.util.Map<String, String>> result = dialog.showAndWait();
        result.ifPresent(passwordData -> {
            String current = passwordData.get("current");
            String newPwd = passwordData.get("new");
            String confirm = passwordData.get("confirm");
            
            // COMMENTED OUT FOR LIVE DEMO - Allow any password (e.g., "1")
            // Validate
            if (newPwd.isEmpty()) {
                DialogUtil.showError("Invalid Password", "Password cannot be empty", 
                    "Password cannot be empty.");
                return;
            }
            
            // COMMENTED OUT - Password validation rules
            /*
            if (newPwd.isEmpty()) {
                DialogUtil.showError("Invalid Password", "Password cannot be empty", 
                    "Password must meet the requirements: UPPER CASE, lowercase, numbers, 6-15 characters.");
                return;
            }
            
            // Check password rules
            if (newPwd.length() < 6 || newPwd.length() > 15) {
                DialogUtil.showError("Invalid Password", "Password length invalid", 
                    "Password must be between 6 and 15 characters.");
                return;
            }
            
            boolean hasUpperCase = false;
            boolean hasLowerCase = false;
            boolean hasNumber = false;
            
            for (char c : newPwd.toCharArray()) {
                if (Character.isUpperCase(c)) {
                    hasUpperCase = true;
                } else if (Character.isLowerCase(c)) {
                    hasLowerCase = true;
                } else if (Character.isDigit(c)) {
                    hasNumber = true;
                }
            }
            
            if (!hasUpperCase) {
                DialogUtil.showError("Invalid Password", "Password requirements not met", 
                    "Password must contain at least one UPPER CASE letter.");
                return;
            }
            
            if (!hasLowerCase) {
                DialogUtil.showError("Invalid Password", "Password requirements not met", 
                    "Password must contain at least one lowercase letter.");
                return;
            }
            
            if (!hasNumber) {
                DialogUtil.showError("Invalid Password", "Password requirements not met", 
                    "Password must contain at least one number.");
                return;
            }
            */
            
            if (!newPwd.equals(confirm)) {
                DialogUtil.showError("Password Mismatch", "Passwords do not match", 
                    "New password and confirmation must match.");
                return;
            }
            
            // Verify current password
            String token = authService.authenticate(username, current);
            if (token == null) {
                DialogUtil.showError("Authentication Failed", "Current password is incorrect", 
                    "Please enter your current password correctly.");
                return;
            }
            
            // Check if new password is the same as old password
            if (current.equals(newPwd)) {
                DialogUtil.showError("Invalid Password", "New password cannot be the same", 
                    "The new password must be different from your current password.");
                return;
            }
            
            // Update password
            try (java.sql.Connection conn = databaseManager.getConnection()) {
                String passwordHash = com.cloudstorage.common.util.PasswordUtil.hashPassword(newPwd);
                String sql = "UPDATE users SET password_hash = ? WHERE id = ?";
                try (java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
                    stmt.setString(1, passwordHash);
                    stmt.setLong(2, userId);
                    int rows = stmt.executeUpdate();
                    if (rows > 0) {
                        DialogUtil.showSuccess("Password Updated", "Password changed successfully", 
                            "Your password has been updated. Please login again.");
                        // Logout after password change
                        handleLogout();
                    } else {
                        DialogUtil.showError("Update Failed", "Failed to update password", 
                            "Could not update password. Please try again.");
                    }
                }
            } catch (java.sql.SQLException e) {
                DialogUtil.showException("Database Error", "Failed to update password", e);
            }
        });
    }
    
    /**
     * Handle logout action.
     */
    private void handleLogout() {
        boolean confirmed = DialogUtil.showConfirmation("Logout", "Logout?", 
            "Are you sure you want to logout?");
        if (confirmed) {
            // Store username before invalidating session
            final String currentUsername = username;
            
            // Invalidate session
            if (sessionToken != null) {
                authService.logout(sessionToken);
            }
            
            // Show logout options dialog
            Platform.runLater(() -> {
                javafx.scene.control.Alert logoutDialog = new javafx.scene.control.Alert(
                    javafx.scene.control.Alert.AlertType.CONFIRMATION);
                logoutDialog.setTitle("Logout");
                logoutDialog.setHeaderText("What would you like to do?");
                logoutDialog.setContentText("Choose an option:");
                
                // Create custom buttons
                javafx.scene.control.ButtonType closeAppButton = new javafx.scene.control.ButtonType("Close App");
                javafx.scene.control.ButtonType loginSameButton = new javafx.scene.control.ButtonType("Login as " + currentUsername);
                javafx.scene.control.ButtonType loginDifferentButton = new javafx.scene.control.ButtonType("Sign in as Different User");
                
                logoutDialog.getButtonTypes().setAll(closeAppButton, loginSameButton, loginDifferentButton);
                
                java.util.Optional<javafx.scene.control.ButtonType> result = logoutDialog.showAndWait();
                
                if (result.isPresent()) {
                    javafx.scene.control.ButtonType selected = result.get();
                    
                    if (selected == closeAppButton) {
                        // Cleanup services before shutdown
                        cleanupServices();
                        // Close the application
                        Platform.exit();
                    } else if (selected == loginSameButton) {
                        // Login again as same user (directly sign in)
                        javafx.stage.Stage stage = (javafx.stage.Stage) fileTable.getScene().getWindow();
                        com.cloudstorage.client.controller.LoginController loginController = 
                            new com.cloudstorage.client.controller.LoginController(databaseManager);
                        loginController.setPrimaryStage(stage);
                        javafx.scene.Scene loginScene = loginController.createScene();
                        stage.setScene(loginScene);
                        stage.setTitle("Cloud Storage Client - Login");
                        // Reset to default login window size
                        stage.setWidth(450);
                        stage.setHeight(450);
                        stage.setMinWidth(400);
                        stage.setMinHeight(400);
                        stage.centerOnScreen();
                        
                        // Auto-login with stored username
                        loginController.autoLogin(currentUsername);
                    } else if (selected == loginDifferentButton) {
                        // Back to login page
                        javafx.stage.Stage stage = (javafx.stage.Stage) fileTable.getScene().getWindow();
                        com.cloudstorage.client.controller.LoginController loginController = 
                            new com.cloudstorage.client.controller.LoginController(databaseManager);
                        loginController.setPrimaryStage(stage);
                        javafx.scene.Scene loginScene = loginController.createScene();
                        stage.setScene(loginScene);
                        stage.setTitle("Cloud Storage Client - Login");
                        // Reset to default login window size
                        stage.setWidth(450);
                        stage.setHeight(450);
                        stage.setMinWidth(400);
                        stage.setMinHeight(400);
                        stage.centerOnScreen();
                    }
                }
            });
        }
    }
    
    private void updateStatus(String message) {
        statusLabel.setText(message);
    }
    
    private void showProgress(boolean show) {
        progressBar.setVisible(show);
        if (show) {
            progressBar.setProgress(-1); // Indeterminate
        } else {
            progressBar.setProgress(0);
        }
    }
    
    /**
     * File item data model for table.
     */
    public static class FileItem {
        private final String fileId;
        private final String name;
        private final String size;
        private final String type;
        private final String modified;
        private final String sharedFrom;
        private final String sharedAt;
        
        public FileItem(String fileId, String name, String size, String type, String modified) {
            this(fileId, name, size, type, modified, null, null);
        }
        
        public FileItem(String fileId, String name, String size, String type, String modified, String sharedFrom, String sharedAt) {
            this.fileId = fileId;
            this.name = name;
            this.size = size;
            this.type = type;
            this.modified = modified;
            this.sharedFrom = sharedFrom;
            this.sharedAt = sharedAt;
        }
        
        public String getFileId() { return fileId; }
        public String getName() { return name; }
        public String getSize() { return size; }
        public String getType() { return type; }
        public String getModified() { return modified; }
        public String getSharedFrom() { return sharedFrom != null ? sharedFrom : ""; }
        public String getSharedAt() { return sharedAt != null ? sharedAt : ""; }
    }
    
    /**
     * Cleanup services before application shutdown.
     * Ensures all background threads and connections are properly closed.
     */
    private void cleanupServices() {
        try {
            // Shutdown sync service scheduler
            if (syncService != null) {
                syncService.shutdown();
            }
        } catch (Exception e) {
            System.err.println("Error during service cleanup: " + e.getMessage());
        }
    }
}
