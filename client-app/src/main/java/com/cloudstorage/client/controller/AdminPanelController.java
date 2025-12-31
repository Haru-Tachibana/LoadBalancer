package com.cloudstorage.client.controller;

import com.cloudstorage.client.database.DatabaseManager;
import com.cloudstorage.client.service.AdminService;
import com.cloudstorage.client.util.ColorScheme;
import com.cloudstorage.client.util.DialogUtil;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.List;

/**
 * Admin Panel controller for user management.
 * Separate controller following lecturer's pattern - one controller per window.
 */
public class AdminPanelController {
    
    private final DatabaseManager databaseManager;
    private final AdminService adminService;
    private final Long adminUserId;
    private Stage primaryStage;
    
    // Store table references for refreshing without recreating
    private TableView<AdminService.UserInfo> userTableRef;
    private TableView<AdminService.UserInfo> blockedUsersTableRef;
    private TableView<AdminService.LockoutNotification> lockoutsTableRef;
    private TableView<AdminService.PasswordRequest> passwordRequestsTableRef;
    
    public AdminPanelController(DatabaseManager databaseManager, Long adminUserId) {
        this.databaseManager = databaseManager;
        this.adminService = new AdminService(databaseManager);
        this.adminUserId = adminUserId;
    }
    
    public void setPrimaryStage(Stage primaryStage) {
        this.primaryStage = primaryStage;
    }
    
    /**
     * Create the admin panel scene.
     */
    public Scene createScene() {
        BorderPane root = new BorderPane();
        root.setStyle(ColorScheme.STYLE_BACKGROUND);
        
        // Create tab pane with User Management and Notifications tabs
        TabPane tabPane = new TabPane();
        tabPane.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        
        // Tab 1: User Management
        Tab userManagementTab = new Tab("User Management");
        userManagementTab.setClosable(false);
        BorderPane userManagementPane = createUserManagementPane();
        userManagementTab.setContent(userManagementPane);
        
        // Tab 2: Notifications/Tickets
        Tab notificationsTab = new Tab("Notifications/Tickets");
        notificationsTab.setClosable(false);
        BorderPane notificationsPane = createNotificationsPane();
        notificationsTab.setContent(notificationsPane);
        
        tabPane.getTabs().addAll(userManagementTab, notificationsTab);
        
        root.setCenter(tabPane);
        
        Scene scene = new Scene(root, 900, 700);
        return scene;
    }
    
    /**
     * Create user management pane.
     */
    private BorderPane createUserManagementPane() {
        BorderPane root = new BorderPane();
        
        // User list table
        TableView<AdminService.UserInfo> userTable = new TableView<>();
        userTable.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        this.userTableRef = userTable; // Store reference for refreshing
        
        TableColumn<AdminService.UserInfo, String> usernameCol = new TableColumn<>("Username");
        usernameCol.setCellValueFactory(new PropertyValueFactory<>("username"));
        usernameCol.setPrefWidth(200);
        
        TableColumn<AdminService.UserInfo, String> emailCol = new TableColumn<>("Email");
        emailCol.setCellValueFactory(new PropertyValueFactory<>("email"));
        emailCol.setPrefWidth(250);
        
        TableColumn<AdminService.UserInfo, String> roleCol = new TableColumn<>("Role");
        roleCol.setCellValueFactory(new PropertyValueFactory<>("role"));
        roleCol.setPrefWidth(100);
        
        TableColumn<AdminService.UserInfo, String> statusCol = new TableColumn<>("Account Status");
        statusCol.setCellValueFactory(new PropertyValueFactory<>("accountStatus"));
        statusCol.setPrefWidth(180);
        
        @SuppressWarnings("unchecked")
        TableColumn<AdminService.UserInfo, ?>[] adminColumns = new TableColumn[] { usernameCol, emailCol, roleCol, statusCol };
        userTable.getColumns().addAll(adminColumns);
        
        // Load users
        refreshUserTable(userTable);
        
        // Buttons
        HBox buttonBox = new HBox(10);
        buttonBox.setPadding(new Insets(10));
        
        Button promoteBtn = new Button("Promote to Admin");
        promoteBtn.setStyle(ColorScheme.STYLE_BUTTON_PRIMARY);
        promoteBtn.setTooltip(new Tooltip("Grant administrator privileges to selected user"));
        promoteBtn.setOnAction(e -> {
            AdminService.UserInfo selected = userTable.getSelectionModel().getSelectedItem();
            if (selected != null && !"admin".equals(selected.getRole())) {
                if (adminService.promoteUser(selected.getId())) {
                    DialogUtil.showSuccess("User Promoted", "User promoted to admin", 
                        "User " + selected.getUsername() + " is now an administrator.");
                    refreshUserTable(userTable);
                } else {
                    DialogUtil.showError("Promotion Failed", "Failed to promote user", 
                        "Could not promote user to administrator.");
                }
            } else {
                DialogUtil.showWarning("Invalid Selection", "Cannot promote user", 
                    "Please select a non-admin user to promote.");
            }
        });
        
        Button demoteBtn = new Button("Demote to User");
        demoteBtn.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        demoteBtn.setTooltip(new Tooltip("Remove administrator privileges from selected user"));
        demoteBtn.setOnAction(e -> {
            AdminService.UserInfo selected = userTable.getSelectionModel().getSelectedItem();
            if (selected != null && "admin".equals(selected.getRole()) && !selected.getId().equals(adminUserId)) {
                boolean confirmed = DialogUtil.showConfirmation("Demote User", 
                    "Demote user: " + selected.getUsername() + "?", 
                    "This will remove administrator privileges from the user.");
                if (confirmed) {
                    if (adminService.demoteUser(selected.getId())) {
                        DialogUtil.showSuccess("User Demoted", "User demoted to regular user", 
                            "User " + selected.getUsername() + " is now a regular user.");
                        refreshUserTable(userTable);
                    } else {
                        DialogUtil.showError("Demotion Failed", "Failed to demote user", 
                            "Could not demote user.");
                    }
                }
            } else {
                DialogUtil.showWarning("Invalid Selection", "Cannot demote user", 
                    "Please select an admin user (cannot demote yourself).");
            }
        });
        
        Button blockBtn = new Button("Block User");
        blockBtn.setStyle(ColorScheme.STYLE_BUTTON_DANGER);
        blockBtn.setTooltip(new Tooltip("Block selected user from logging in"));
        blockBtn.setOnAction(e -> {
            AdminService.UserInfo selected = userTable.getSelectionModel().getSelectedItem();
            if (selected != null && !selected.getId().equals(adminUserId)) {
                boolean confirmed = DialogUtil.showConfirmation("Block User", 
                    "Block user: " + selected.getUsername() + "?", 
                    "This will prevent the user from logging in.");
                if (confirmed) {
                if (adminService.blockUser(selected.getId())) {
                    DialogUtil.showSuccess("User Blocked", "User blocked successfully", 
                        "User " + selected.getUsername() + " has been blocked.");
                    // Auto-refresh all tables to show status change
                    refreshAllTables();
                } else {
                        DialogUtil.showError("Block Failed", "Failed to block user", 
                            "Could not block user.");
                    }
                }
            } else {
                DialogUtil.showWarning("Invalid Selection", "Cannot block user", 
                    "Please select a user to block (cannot block yourself).");
            }
        });
        
        Button unblockBtn = new Button("Unblock User");
        unblockBtn.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        unblockBtn.setTooltip(new Tooltip("Unblock selected user to allow login"));
        unblockBtn.setOnAction(e -> {
            AdminService.UserInfo selected = userTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                if (adminService.unblockUser(selected.getId())) {
                    // Also clear login history to remove lockout
                    adminService.clearLoginHistory(selected.getUsername());
                    DialogUtil.showSuccess("User Unblocked", "User unblocked successfully", 
                        "User " + selected.getUsername() + " has been unblocked.");
                    // Auto-refresh all tables to show status change
                    refreshAllTables();
                } else {
                    DialogUtil.showError("Unblock Failed", "Failed to unblock user", 
                        "Could not unblock user.");
                }
            } else {
                DialogUtil.showWarning("Invalid Selection", "Cannot unblock user", 
                    "Please select a user to unblock.");
            }
        });
        
        Button deleteBtn = new Button("Delete User");
        deleteBtn.setStyle(ColorScheme.STYLE_BUTTON_DANGER);
        deleteBtn.setTooltip(new Tooltip("Permanently delete selected user account"));
        deleteBtn.setOnAction(e -> {
            AdminService.UserInfo selected = userTable.getSelectionModel().getSelectedItem();
            if (selected != null && !selected.getId().equals(adminUserId)) {
                boolean confirmed = DialogUtil.showConfirmation("Delete User", 
                    "Delete user: " + selected.getUsername() + "?", 
                    "This action cannot be undone. All user data will be deleted.");
                if (confirmed) {
                    if (adminService.deleteUser(selected.getId())) {
                        DialogUtil.showSuccess("User Deleted", "User deleted successfully", 
                            "User " + selected.getUsername() + " has been deleted.");
                        refreshAllTables();
                    } else {
                        DialogUtil.showError("Deletion Failed", "Failed to delete user", 
                            "Could not delete user.");
                    }
                }
            } else {
                DialogUtil.showWarning("Invalid Selection", "Cannot delete user", 
                    "Please select a user to delete (cannot delete yourself).");
            }
        });
        
        Button refreshBtn = new Button("Refresh");
        refreshBtn.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        refreshBtn.setTooltip(new Tooltip("Refresh all tables to show latest data"));
        refreshBtn.setOnAction(e -> {
            // Refresh all tables without recreating the pane
            refreshAllTables();
        });
        
        Button fileTroubleshootingBtn = new Button("File Troubleshooting");
        fileTroubleshootingBtn.setStyle(ColorScheme.STYLE_BUTTON_INFO);
        fileTroubleshootingBtn.setTooltip(new Tooltip("Open file troubleshooting tools"));
        fileTroubleshootingBtn.setOnAction(e -> {
            AdminFileTroubleshootingController troubleshootingController = 
                new AdminFileTroubleshootingController(databaseManager);
            troubleshootingController.show(primaryStage);
        });
        
        buttonBox.getChildren().addAll(promoteBtn, demoteBtn, blockBtn, unblockBtn, deleteBtn, refreshBtn, fileTroubleshootingBtn);
        
        root.setCenter(userTable);
        root.setBottom(buttonBox);
        
        return root;
    }
    
    /**
     * Create notifications/tickets pane.
     */
    private BorderPane createNotificationsPane() {
        BorderPane root = new BorderPane();
        root.setPadding(new Insets(10));
        
        // Tab pane for different notification types
        TabPane notificationTabs = new TabPane();
        notificationTabs.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        
        // Tab 1: Blocked Users
        Tab blockedUsersTab = new Tab("Blocked Users");
        blockedUsersTab.setClosable(false);
        VBox blockedUsersPane = createBlockedUsersPane();
        blockedUsersTab.setContent(blockedUsersPane);
        
        // Tab 2: Recent Lockouts
        Tab lockoutsTab = new Tab("Recent Lockouts");
        lockoutsTab.setClosable(false);
        VBox lockoutsPane = createLockoutsPane();
        lockoutsTab.setContent(lockoutsPane);
        
        // Tab 3: Password Requests
        Tab passwordRequestsTab = new Tab("Password Requests");
        passwordRequestsTab.setClosable(false);
        VBox passwordRequestsPane = createPasswordRequestsPane();
        passwordRequestsTab.setContent(passwordRequestsPane);
        
        notificationTabs.getTabs().addAll(blockedUsersTab, lockoutsTab, passwordRequestsTab);
        root.setCenter(notificationTabs);
        
        return root;
    }
    
    /**
     * Create blocked users pane.
     */
    private VBox createBlockedUsersPane() {
        // Split pane for blocked users and lockouts
        SplitPane splitPane = new SplitPane();
        splitPane.setOrientation(javafx.geometry.Orientation.VERTICAL);
        splitPane.setDividerPositions(0.5);
        
        // Top: Blocked Users
        VBox blockedUsersBox = new VBox(10);
        blockedUsersBox.setPadding(new Insets(5));
        
        Label blockedLabel = new Label("Blocked Users");
        blockedLabel.setStyle(ColorScheme.STYLE_LABEL_HEADER);
        
        TableView<AdminService.UserInfo> blockedTable = new TableView<>();
        blockedTable.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        this.blockedUsersTableRef = blockedTable; // Store reference for refreshing
        
        TableColumn<AdminService.UserInfo, String> blockedUsernameCol = new TableColumn<>("Username");
        blockedUsernameCol.setCellValueFactory(new PropertyValueFactory<>("username"));
        blockedUsernameCol.setPrefWidth(200);
        
        TableColumn<AdminService.UserInfo, String> blockedEmailCol = new TableColumn<>("Email");
        blockedEmailCol.setCellValueFactory(new PropertyValueFactory<>("email"));
        blockedEmailCol.setPrefWidth(250);
        
        @SuppressWarnings("unchecked")
        TableColumn<AdminService.UserInfo, ?>[] blockedColumns = new TableColumn[] { blockedUsernameCol, blockedEmailCol };
        blockedTable.getColumns().addAll(blockedColumns);
        
        refreshBlockedUsersTable(blockedTable);
        
        HBox blockedButtons = new HBox(10);
        Button unblockSelectedBtn = new Button("Unblock Selected");
        unblockSelectedBtn.setStyle(ColorScheme.STYLE_BUTTON_PRIMARY);
        unblockSelectedBtn.setTooltip(new Tooltip("Unblock the selected user"));
        unblockSelectedBtn.setOnAction(e -> {
            AdminService.UserInfo selected = blockedTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                if (adminService.unblockUser(selected.getId())) {
                    adminService.clearLoginHistory(selected.getUsername());
                    DialogUtil.showSuccess("User Unblocked", "User unblocked successfully", 
                        "User " + selected.getUsername() + " has been unblocked.");
                    // Auto-refresh all tables
                    refreshAllTables();
                } else {
                    DialogUtil.showError("Unblock Failed", "Failed to unblock user", 
                        "Could not unblock user.");
                }
            }
        });
        
        Button refreshBlockedBtn = new Button("Refresh");
        refreshBlockedBtn.setTooltip(new Tooltip("Refresh the blocked users table"));
        refreshBlockedBtn.setOnAction(e -> refreshBlockedUsersTable(blockedTable));
        blockedButtons.getChildren().addAll(unblockSelectedBtn, refreshBlockedBtn);
        
        blockedUsersBox.getChildren().addAll(blockedLabel, blockedTable, blockedButtons);
        
        splitPane.getItems().addAll(blockedUsersBox);
        
        VBox container = new VBox();
        container.getChildren().add(splitPane);
        return container;
    }
    
    /**
     * Create lockouts pane.
     */
    private VBox createLockoutsPane() {
        VBox lockoutsBox = new VBox(10);
        lockoutsBox.setPadding(new Insets(5));
        
        Label lockoutsLabel = new Label("Recent Account Lockouts (5+ failed attempts)");
        lockoutsLabel.setStyle(ColorScheme.STYLE_LABEL_HEADER);
        
        TableView<AdminService.LockoutNotification> lockoutsTable = new TableView<>();
        lockoutsTable.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        this.lockoutsTableRef = lockoutsTable; // Store reference for refreshing
        
        TableColumn<AdminService.LockoutNotification, String> lockoutUsernameCol = new TableColumn<>("Username");
        lockoutUsernameCol.setCellValueFactory(new PropertyValueFactory<>("username"));
        lockoutUsernameCol.setPrefWidth(200);
        
        TableColumn<AdminService.LockoutNotification, Integer> failedAttemptsCol = new TableColumn<>("Failed Attempts");
        failedAttemptsCol.setCellValueFactory(new PropertyValueFactory<>("failedAttempts"));
        failedAttemptsCol.setPrefWidth(150);
        
        TableColumn<AdminService.LockoutNotification, String> lastAttemptCol = new TableColumn<>("Last Attempt");
        lastAttemptCol.setCellValueFactory(cellData -> {
            long timestamp = cellData.getValue().getLastAttemptTime();
            java.text.SimpleDateFormat dateFormat = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            return new javafx.beans.property.SimpleStringProperty(dateFormat.format(new java.util.Date(timestamp)));
        });
        lastAttemptCol.setPrefWidth(200);
        
        @SuppressWarnings("unchecked")
        TableColumn<AdminService.LockoutNotification, ?>[] lockoutColumns = 
            new TableColumn[] { lockoutUsernameCol, failedAttemptsCol, lastAttemptCol };
        lockoutsTable.getColumns().addAll(lockoutColumns);
        
        refreshLockoutsTable(lockoutsTable);
        
        HBox lockoutButtons = new HBox(10);
        Button clearLockoutBtn = new Button("Clear Lockout (Unblock)");
        clearLockoutBtn.setStyle(ColorScheme.STYLE_BUTTON_PRIMARY);
        clearLockoutBtn.setTooltip(new Tooltip("Clear lockout and allow user to login again"));
        clearLockoutBtn.setOnAction(e -> {
            AdminService.LockoutNotification selected = lockoutsTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                // Clear login history to unblock
                if (adminService.clearLoginHistory(selected.getUsername())) {
                    DialogUtil.showSuccess("Lockout Cleared", "Lockout cleared successfully", 
                        "User " + selected.getUsername() + " can now login again.");
                    // Auto-refresh all tables
                    refreshAllTables();
                } else {
                    DialogUtil.showError("Clear Failed", "Failed to clear lockout", 
                        "Could not clear lockout.");
                }
            }
        });
        
        Button refreshLockoutsBtn = new Button("Refresh");
        refreshLockoutsBtn.setTooltip(new Tooltip("Refresh the lockouts table"));
        refreshLockoutsBtn.setOnAction(e -> refreshLockoutsTable(lockoutsTable));
        lockoutButtons.getChildren().addAll(clearLockoutBtn, refreshLockoutsBtn);
        
        lockoutsBox.getChildren().addAll(lockoutsLabel, lockoutsTable, lockoutButtons);
        return lockoutsBox;
    }
    
    /**
     * Create password requests pane.
     */
    private VBox createPasswordRequestsPane() {
        VBox passwordRequestsBox = new VBox(10);
        passwordRequestsBox.setPadding(new Insets(5));
        
        Label passwordRequestsLabel = new Label("Password Reset Requests");
        passwordRequestsLabel.setStyle(ColorScheme.STYLE_LABEL_HEADER);
        
        TableView<AdminService.PasswordRequest> passwordRequestsTable = new TableView<>();
        passwordRequestsTable.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        this.passwordRequestsTableRef = passwordRequestsTable; // Store reference for refreshing
        
        TableColumn<AdminService.PasswordRequest, String> requestUsernameCol = new TableColumn<>("Username");
        requestUsernameCol.setCellValueFactory(new PropertyValueFactory<>("username"));
        requestUsernameCol.setPrefWidth(200);
        
        TableColumn<AdminService.PasswordRequest, String> requestTimeCol = new TableColumn<>("Requested At");
        requestTimeCol.setCellValueFactory(cellData -> {
            long timestamp = cellData.getValue().getRequestedAt();
            java.text.SimpleDateFormat dateFormat = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            return new javafx.beans.property.SimpleStringProperty(dateFormat.format(new java.util.Date(timestamp)));
        });
        requestTimeCol.setPrefWidth(200);
        
        TableColumn<AdminService.PasswordRequest, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(new PropertyValueFactory<>("status"));
        statusCol.setPrefWidth(150);
        
        @SuppressWarnings("unchecked")
        TableColumn<AdminService.PasswordRequest, ?>[] requestColumns = 
            new TableColumn[] { requestUsernameCol, requestTimeCol, statusCol };
        passwordRequestsTable.getColumns().addAll(requestColumns);
        
        refreshPasswordRequestsTable(passwordRequestsTable);
        
        HBox requestButtons = new HBox(10);
        Button sendTempPasswordBtn = new Button("Send New Temp Password");
        sendTempPasswordBtn.setStyle(ColorScheme.STYLE_BUTTON_PRIMARY);
        sendTempPasswordBtn.setTooltip(new Tooltip("Generate and send a temporary password to selected user"));
        sendTempPasswordBtn.setOnAction(e -> {
            AdminService.PasswordRequest selected = passwordRequestsTable.getSelectionModel().getSelectedItem();
            if (selected != null && "pending".equals(selected.getStatus())) {
                boolean confirmed = DialogUtil.showConfirmation("Send Temporary Password", 
                    "Send temporary password to " + selected.getUsername() + "?", 
                    "A 6-character temporary password will be generated and set for this user.\n" +
                    "The user will be able to login with this temporary password and then change it.");
                if (confirmed) {
                    String tempPassword = adminService.sendTempPassword(selected.getId(), adminUserId);
                    if (tempPassword != null) {
                        DialogUtil.showSuccess("Temporary Password Sent", 
                            "Temporary password generated", 
                            "Temporary password for " + selected.getUsername() + ": " + tempPassword + "\n\n" +
                            "Please provide this password to the user. They will need to change it after login.");
                        refreshAllTables();
                    } else {
                        DialogUtil.showError("Failed", "Failed to send temporary password", 
                            "Could not generate and send temporary password.");
                    }
                }
            } else {
                DialogUtil.showWarning("Invalid Selection", "Cannot send password", 
                    "Please select a pending password request.");
            }
        });
        
        Button refreshRequestsBtn = new Button("Refresh");
        refreshRequestsBtn.setTooltip(new Tooltip("Refresh the password requests table"));
        refreshRequestsBtn.setOnAction(e -> refreshPasswordRequestsTable(passwordRequestsTable));
        requestButtons.getChildren().addAll(sendTempPasswordBtn, refreshRequestsBtn);
        
        passwordRequestsBox.getChildren().addAll(passwordRequestsLabel, passwordRequestsTable, requestButtons);
        return passwordRequestsBox;
    }
    
    /**
     * Refresh blocked users table.
     */
    private void refreshBlockedUsersTable(TableView<AdminService.UserInfo> table) {
        table.getItems().clear();
        List<AdminService.UserInfo> blockedUsers = adminService.getBlockedUsers();
        table.getItems().addAll(blockedUsers);
    }
    
    /**
     * Refresh lockouts table.
     */
    private void refreshLockoutsTable(TableView<AdminService.LockoutNotification> table) {
        table.getItems().clear();
        List<AdminService.LockoutNotification> lockouts = adminService.getRecentLockouts();
        table.getItems().addAll(lockouts);
    }
    
    /**
     * Refresh user table.
     */
    private void refreshUserTable(TableView<AdminService.UserInfo> table) {
        if (table == null) return;
        table.getItems().clear();
        List<AdminService.UserInfo> users = adminService.listUsers();
        table.getItems().addAll(users);
    }
    
    /**
     * Refresh password requests table.
     */
    private void refreshPasswordRequestsTable(TableView<AdminService.PasswordRequest> table) {
        if (table == null) return;
        table.getItems().clear();
        List<AdminService.PasswordRequest> requests = adminService.getPasswordRequests();
        table.getItems().addAll(requests);
    }
    
    /**
     * Refresh all tables (user table, blocked users, lockouts, password requests).
     * This method refreshes all tables without recreating the pane.
     */
    public void refreshAllTables() {
        Platform.runLater(() -> {
            if (userTableRef != null) {
                refreshUserTable(userTableRef);
            }
            if (blockedUsersTableRef != null) {
                refreshBlockedUsersTable(blockedUsersTableRef);
            }
            if (lockoutsTableRef != null) {
                refreshLockoutsTable(lockoutsTableRef);
            }
            if (passwordRequestsTableRef != null) {
                refreshPasswordRequestsTable(passwordRequestsTableRef);
            }
        });
    }
    
    /**
     * Show admin panel window.
     */
    public void show(Stage parentStage) {
        Stage adminStage = new Stage();
        adminStage.initOwner(parentStage);
        adminStage.setTitle("Admin Panel - User Management");
        adminStage.setWidth(800);
        adminStage.setHeight(600);
        
        setPrimaryStage(adminStage);
        Scene scene = createScene();
        adminStage.setScene(scene);
        adminStage.centerOnScreen();
        adminStage.show();
    }
}
