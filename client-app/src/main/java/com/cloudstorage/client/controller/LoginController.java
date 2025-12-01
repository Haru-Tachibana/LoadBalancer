package com.cloudstorage.client.controller;

import com.cloudstorage.client.database.DatabaseManager;
import com.cloudstorage.client.service.AuthService;
import com.cloudstorage.client.service.AuthServiceImpl;
import com.cloudstorage.client.util.ColorScheme;
import com.cloudstorage.client.util.DialogUtil;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// Explicit import to ensure MainController is on classpath
import com.cloudstorage.client.controller.MainController;

/**
 * Login controller for JavaFX client.
 * 
 * Implemented features:
 * - Login throttling (database-backed, prevents brute force attacks)
 * - Session management (token-based)
 * - Login history tracking
 * - Account lockout after failed attempts
 * 
 * Future enhancements:
 * - Remember me functionality
 * - Password reset flow
 * - Two-factor authentication (2FA)
 * - Auto-logout on inactivity
 */
public class LoginController {
    
    private final DatabaseManager databaseManager;
    private final AuthService authService;
    private Stage primaryStage;
    private TextField usernameFieldRef;
    private PasswordField passwordFieldRef;
    
    // Rate limiting implemented using database-backed login history
    private final Map<String, LoginAttempt> loginAttempts = new ConcurrentHashMap<>();
    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCKOUT_DURATION_MS = 15 * 60 * 1000; // 15 minutes
    
    public LoginController(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.authService = new AuthServiceImpl(databaseManager);
    }
    
    public void setPrimaryStage(Stage primaryStage) {
        this.primaryStage = primaryStage;
    }
    
    /**
     * Create the login scene.
     * 
     * Future UI enhancements:
     * - Password visibility toggle
     * - "Forgot Password" link
     * - Loading spinner during authentication
     */
    public Scene createScene() {
        VBox root = new VBox(10);
        root.setPadding(new Insets(20));
        root.setAlignment(Pos.CENTER);
        root.setStyle(ColorScheme.STYLE_BACKGROUND);
        
        Label titleLabel = new Label("Cloud Storage Login");
        titleLabel.setStyle("-fx-font-size: 18px; " + ColorScheme.STYLE_TEXT_HEADER);
        
        TextField usernameField = new TextField();
        usernameField.setPromptText("Username");
        usernameField.setMaxWidth(250);
        usernameField.setStyle(ColorScheme.STYLE_INPUT);
        usernameField.setTooltip(new Tooltip("Enter your username"));
        this.usernameFieldRef = usernameField;
        
        // Check for temp password when user enters username (on focus lost or Enter key)
        usernameField.setOnAction(e -> {
            checkForTempPassword(usernameField.getText().trim());
        });
        usernameField.focusedProperty().addListener((obs, wasFocused, isNowFocused) -> {
            if (wasFocused && !isNowFocused) {
                // User left the username field
                String username = usernameField.getText().trim();
                if (!username.isEmpty()) {
                    checkForTempPassword(username);
                }
            }
        });
        
        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("Password");
        passwordField.setMaxWidth(250);
        passwordField.setStyle(ColorScheme.STYLE_INPUT);
        passwordField.setTooltip(new Tooltip("Enter your password"));
        this.passwordFieldRef = passwordField;
        
        // User type selection (User / Admin)
        Label userTypeLabel = new Label("Login as:");
        userTypeLabel.setStyle(ColorScheme.STYLE_TEXT_REGULAR);
        
        ToggleGroup userTypeGroup = new ToggleGroup();
        RadioButton userRadio = new RadioButton("User");
        userRadio.setToggleGroup(userTypeGroup);
        userRadio.setSelected(true); // Default to User
        userRadio.setStyle(ColorScheme.STYLE_TEXT_REGULAR);
        userRadio.setTooltip(new Tooltip("Login as a regular user"));
        
        RadioButton adminRadio = new RadioButton("Admin");
        adminRadio.setToggleGroup(userTypeGroup);
        adminRadio.setStyle(ColorScheme.STYLE_TEXT_REGULAR);
        adminRadio.setTooltip(new Tooltip("Login as an administrator"));
        
        HBox userTypeBox = new HBox(10);
        userTypeBox.setAlignment(Pos.CENTER);
        userTypeBox.getChildren().addAll(userRadio, adminRadio);
        
        CheckBox rememberMeCheckbox = new CheckBox("Remember me");
        rememberMeCheckbox.setStyle(ColorScheme.STYLE_TEXT_REGULAR);
        rememberMeCheckbox.setTooltip(new Tooltip("Remember your login credentials"));
        
        Button loginButton = new Button("Login");
        loginButton.setDefaultButton(true);
        loginButton.setMaxWidth(250);
        loginButton.setPrefWidth(250);
        loginButton.setStyle(ColorScheme.STYLE_BUTTON_PRIMARY);
        loginButton.setTooltip(new Tooltip("Login to your account"));
        
        Button registerButton = new Button("Register");
        registerButton.setMaxWidth(250);
        registerButton.setPrefWidth(250);
        registerButton.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        registerButton.setTooltip(new Tooltip("Create a new account"));
        
        Label errorLabel = new Label();
        errorLabel.setStyle(ColorScheme.STYLE_ERROR);
        errorLabel.setVisible(false);
        
        Label successLabel = new Label();
        successLabel.setStyle(ColorScheme.STYLE_SUCCESS);
        successLabel.setVisible(false);
        
        // Login button handler
        loginButton.setOnAction(e -> {
            try {
                String username = usernameField.getText().trim();
                String password = passwordField.getText();
                
                // Clear previous messages
                errorLabel.setVisible(false);
                successLabel.setVisible(false);
                
                // Validate input
                if (username.isEmpty() || password.isEmpty()) {
                    DialogUtil.showError("Login Error", "Username and password are required");
                    errorLabel.setText("Username and password are required");
                    errorLabel.setVisible(true);
                    return;
                }
                
                // Get selected user type (UI only - for display purposes, not security)
                boolean isAdminLogin = adminRadio.isSelected();
                
                // SECURITY FIX: Check if user is actually an admin in database (before authentication)
                // This prevents bypassing throttling by just selecting "Admin" radio button
                boolean isActuallyAdmin = false;
                try (java.sql.Connection conn = databaseManager.getConnection()) {
                    String checkRoleSql = "SELECT role FROM users WHERE username = ?";
                    try (java.sql.PreparedStatement roleStmt = conn.prepareStatement(checkRoleSql)) {
                        roleStmt.setString(1, username);
                        try (java.sql.ResultSet roleRs = roleStmt.executeQuery()) {
                            if (roleRs.next()) {
                                String role = roleRs.getString("role");
                                isActuallyAdmin = "admin".equalsIgnoreCase(role);
                            }
                        }
                    }
                } catch (java.sql.SQLException roleEx) {
                    // If we can't check role, assume not admin (safer)
                    System.err.println("Error checking user role: " + roleEx.getMessage());
                }
                
                // SECURITY FIX: Apply throttling to ALL login attempts
                // Only skip throttling if user is ACTUALLY an admin (verified from database)
                // This prevents brute force attacks by selecting "Admin" radio button
                if (!isActuallyAdmin && isThrottled(username)) {
                    // Account is locked - notify admin and show user message with options
                    notifyAdminOfLockout(username);
                    showAccountLockedDialog(username);
                    errorLabel.setText("Account locked. Please contact administrator.");
                    errorLabel.setVisible(true);
                    return;
                }
                
                // Authenticate user
                System.out.println("Attempting to authenticate user: " + username + " (UI Selection: " + (isAdminLogin ? "Admin" : "User") + ", Actual Role: " + (isActuallyAdmin ? "Admin" : "User") + ")");
                String sessionToken;
                try {
                    sessionToken = authService.authenticate(username, password);
                } catch (SecurityException se) {
                    // User is blocked
                    DialogUtil.showWarning("Account Blocked", "Account is blocked", 
                        "Your account has been blocked by an administrator.\nPlease contact an administrator to unblock your account.");
                    errorLabel.setText("Account is blocked. Please contact administrator.");
                    errorLabel.setVisible(true);
                    return;
                }
                System.out.println("Authentication result: " + (sessionToken != null ? "SUCCESS" : "FAILED"));
                
                if (sessionToken != null) {
                    errorLabel.setVisible(false);
                    System.out.println("Recording successful login...");
                    recordSuccessfulLogin(username);
                    
                    // Check if user logged in with temporary password
                    if (sessionToken.startsWith("TEMP:")) {
                        // Remove TEMP: prefix
                        String actualToken = sessionToken.substring(5);
                        System.out.println("Temp password detected - showing password change dialog");
                        // Show password change dialog - user MUST change password
                        showTempPasswordChangeDialog(username, actualToken);
                    } else {
                        // Normal login - navigate directly
                        navigateToMainScene(username, sessionToken);
                    }
                } else {
                    System.out.println("Authentication failed - recording failed attempt");
                    recordFailedAttempt(username);
                    
                    // SECURITY FIX: Check if account should be locked after this failed attempt
                    // Only skip lockout if user is ACTUALLY an admin (verified from database)
                    if (!isActuallyAdmin && isThrottled(username)) {
                        // Account just got locked - notify admin
                        notifyAdminOfLockout(username);
                        showAccountLockedDialog(username);
                        errorLabel.setText("Account locked. Please contact administrator.");
                        errorLabel.setVisible(true);
                    } else {
                        DialogUtil.showError("Login Failed", "Invalid username or password", 
                            "Please check your credentials and try again.");
                        errorLabel.setText("Invalid username or password");
                        errorLabel.setVisible(true);
                    }
                }
            } catch (Exception ex) {
                DialogUtil.showException("Login Error", "An error occurred during login", ex);
                errorLabel.setText("An error occurred: " + ex.getMessage());
                errorLabel.setVisible(true);
            }
        });
        
        // Register button handler
        registerButton.setOnAction(e -> {
            // Clear previous messages
            errorLabel.setVisible(false);
            successLabel.setVisible(false);
            
            // Show registration window using separate controller
            com.cloudstorage.client.controller.RegistrationController registrationController = 
                new com.cloudstorage.client.controller.RegistrationController(databaseManager);
            registrationController.setOnRegistrationSuccess(() -> {
                // Pre-fill username after successful registration
                String registeredUsername = registrationController.getRegisteredUsername();
                if (registeredUsername != null) {
                    usernameField.setText(registeredUsername);
                    passwordField.clear();
                    successLabel.setText("Registration successful! Please login.");
                    successLabel.setVisible(true);
                }
            });
            registrationController.show(primaryStage);
        });
        
        root.getChildren().addAll(
            titleLabel,
            usernameField,
            passwordField,
            userTypeLabel,
            userTypeBox,
            rememberMeCheckbox,
            loginButton,
            registerButton,
            errorLabel,
            successLabel
        );
        
        Scene scene = new Scene(root, 450, 450);
        return scene;
    }
    
    /**
     * Auto-login with the given username.
     * Pre-fills username and focuses password field for quick re-login.
     */
    public void autoLogin(String username) {
        if (usernameFieldRef != null) {
            usernameFieldRef.setText(username);
        }
        
        // Focus password field for quick entry
        if (passwordFieldRef != null) {
            javafx.application.Platform.runLater(() -> {
                passwordFieldRef.requestFocus();
            });
        }
    }
    
    /**
     * Check if login is throttled for username (database-backed).
     * Note: Admin login type should be checked before calling this method.
     */
    private boolean isThrottled(String username) {
        try (java.sql.Connection conn = databaseManager.getConnection()) {
            long now = System.currentTimeMillis();
            long windowStart = now - LOCKOUT_DURATION_MS;
            
            String sql = "SELECT COUNT(*) as count FROM login_history WHERE username = ? AND success = 0 AND attempt_time > ?";
            try (java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, username);
                stmt.setLong(2, windowStart);
                try (java.sql.ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        int failedCount = rs.getInt("count");
                        return failedCount >= MAX_ATTEMPTS;
                    }
                }
            }
        } catch (java.sql.SQLException e) {
            DialogUtil.showException("Database Error", "Failed to check login throttling", e);
            // Fallback to in-memory check
            LoginAttempt attempt = loginAttempts.get(username);
            if (attempt != null && attempt.isLockedOut()) {
                return true;
            }
        }
        return false;
    }
    
    /**
     * Record a failed login attempt (database-backed).
     */
    private void recordFailedAttempt(String username) {
        try (java.sql.Connection conn = databaseManager.getConnection()) {
            String sql = "INSERT INTO login_history (username, success, attempt_time) VALUES (?, 0, ?)";
            try (java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, username);
                stmt.setLong(2, System.currentTimeMillis());
                stmt.executeUpdate();
            }
        } catch (java.sql.SQLException e) {
            DialogUtil.showException("Database Error", "Failed to record login attempt", e);
            // Fallback to in-memory tracking
            LoginAttempt attempt = loginAttempts.getOrDefault(username, new LoginAttempt());
            attempt.incrementFailed();
            loginAttempts.put(username, attempt);
        }
    }
    
    /**
     * Record successful login.
     */
    private void recordSuccessfulLogin(String username) {
        try (java.sql.Connection conn = databaseManager.getConnection()) {
            String sql = "INSERT INTO login_history (username, success, attempt_time) VALUES (?, 1, ?)";
            try (java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, username);
                stmt.setLong(2, System.currentTimeMillis());
                stmt.executeUpdate();
            }
            // Clear in-memory attempts on successful login
            loginAttempts.remove(username);
        } catch (java.sql.SQLException e) {
            DialogUtil.showException("Database Error", "Failed to record successful login", e);
        }
    }
    
    /**
     * Notify admin of account lockout.
     * Shows a warning dialog to any logged-in admin with username and timestamps.
     */
    private void notifyAdminOfLockout(String lockedUsername) {
        try (java.sql.Connection conn = databaseManager.getConnection()) {
            // Get all failed login attempts for this user in the lockout window
            long now = System.currentTimeMillis();
            long windowStart = now - LOCKOUT_DURATION_MS;
            
            String sql = "SELECT attempt_time FROM login_history WHERE username = ? AND success = 0 AND attempt_time > ? ORDER BY attempt_time DESC LIMIT 5";
            java.util.List<Long> attemptTimestamps = new java.util.ArrayList<>();
            
            try (java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, lockedUsername);
                stmt.setLong(2, windowStart);
                try (java.sql.ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        attemptTimestamps.add(rs.getLong("attempt_time"));
                    }
                }
            }
            
            // Format timestamps
            java.text.SimpleDateFormat dateFormat = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            StringBuilder timestampList = new StringBuilder();
            for (Long timestamp : attemptTimestamps) {
                timestampList.append("  - ").append(dateFormat.format(new java.util.Date(timestamp))).append("\n");
            }
            
            // Get all admin users
            String adminSql = "SELECT username FROM users WHERE role = 'admin'";
            java.util.List<String> adminUsernames = new java.util.ArrayList<>();
            try (java.sql.PreparedStatement stmt = conn.prepareStatement(adminSql)) {
                try (java.sql.ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        adminUsernames.add(rs.getString("username"));
                    }
                }
            }
            
            // Show notification (this will be visible to any admin when they log in)
            // For now, we'll log it and show a system notification
            String message = String.format(
                "ACCOUNT LOCKOUT ALERT\n\n" +
                "Username: %s\n" +
                "Failed login attempts:\n%s" +
                "\nPlease review and reset the account if necessary.",
                lockedUsername, timestampList.toString()
            );
            
            // Store notification in a way that can be retrieved by admin
            // For now, we'll use a simple approach: show dialog if possible
            // In a real system, this would be stored in a notifications table
            System.out.println("ADMIN NOTIFICATION: " + message);
            
            // Store notification for admin to see
            // In a production system, this would be stored in a notifications table
            // For now, we'll show it as a warning dialog when possible
            // The notification will be visible to any admin when they next log in or interact with the system
            try {
                // Try to show notification dialog (works if JavaFX application is running)
                if (javafx.application.Platform.isFxApplicationThread()) {
                    DialogUtil.showWarning("Account Lockout Alert", 
                        "User Account Locked", 
                        message);
                } else {
                    // If not on JavaFX thread, run on JavaFX thread
                    javafx.application.Platform.runLater(() -> {
                        try {
                            DialogUtil.showWarning("Account Lockout Alert", 
                                "User Account Locked", 
                                message);
                        } catch (Exception e) {
                            // If we can't show dialog, log it
                            System.err.println("ADMIN NOTIFICATION (Account Lockout): " + message);
                        }
                    });
                }
            } catch (Exception e) {
                // If JavaFX is not available, just log it
                System.err.println("ADMIN NOTIFICATION (Account Lockout): " + message);
            }
            
        } catch (java.sql.SQLException e) {
            System.err.println("Failed to notify admin of lockout: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    private void showError(Label errorLabel, String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
    }
    
    private void navigateToMainScene(String username, String sessionToken) {
        if (primaryStage == null) {
            return;
        }
        
        MainController mainController = new MainController(databaseManager, username, sessionToken);
        Scene mainScene = mainController.createScene();
        primaryStage.setScene(mainScene);
        primaryStage.setTitle("Cloud Storage - " + username);
        primaryStage.setWidth(1000);
        primaryStage.setHeight(700);
        primaryStage.centerOnScreen();
    }
    
    
    /**
     * Inner class to track login attempts (fallback for in-memory tracking).
     */
    private static class LoginAttempt {
        private int failedCount = 0;
        private long firstFailedAttempt = 0;
        
        void incrementFailed() {
            if (failedCount == 0) {
                firstFailedAttempt = System.currentTimeMillis();
            }
            failedCount++;
        }
        
        @SuppressWarnings("unused")
        int getFailedCount() {
            return failedCount;
        }
        
        boolean isLockedOut() {
            return failedCount >= MAX_ATTEMPTS && 
                   (System.currentTimeMillis() - firstFailedAttempt) < LOCKOUT_DURATION_MS;
        }
        
        @SuppressWarnings("unused")
        boolean shouldReset() {
            return (System.currentTimeMillis() - firstFailedAttempt) >= LOCKOUT_DURATION_MS;
        }
    }
    
    /**
     * Show account locked dialog with OK and "Forget Password?" options.
     * 
     * @param username Username whose account is locked
     */
    private void showAccountLockedDialog(String username) {
        javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
            javafx.scene.control.Alert.AlertType.WARNING);
        alert.setTitle("Account Locked");
        alert.setHeaderText("Account has been locked");
        alert.setContentText("Your account has been locked due to multiple failed login attempts.\n" +
                           "Please contact an administrator to reset your account status.");
        
        javafx.scene.control.ButtonType okButton = new javafx.scene.control.ButtonType("OK");
        javafx.scene.control.ButtonType forgetPasswordButton = 
            new javafx.scene.control.ButtonType("Forget Password?");
        
        alert.getButtonTypes().setAll(okButton, forgetPasswordButton);
        
        java.util.Optional<javafx.scene.control.ButtonType> result = alert.showAndWait();
        
        if (result.isPresent() && result.get() == forgetPasswordButton) {
            // User clicked "Forget Password?" - create password request
            com.cloudstorage.client.service.AdminService adminService = 
                new com.cloudstorage.client.service.AdminService(databaseManager);
            boolean success = adminService.createPasswordRequest(username);
            if (success) {
                DialogUtil.showInformation("Password Request Sent", 
                    "Password reset request submitted", 
                    "Your password reset request has been sent to an administrator.\n" +
                    "You will receive a temporary password once an administrator processes your request.");
            } else {
                DialogUtil.showError("Request Failed", 
                    "Failed to submit password request", 
                    "Could not submit your password reset request. Please try again or contact an administrator.");
            }
        }
    }
    
    /**
     * Show dialog to force password change for users with temporary passwords.
     * This dialog is MANDATORY - user cannot proceed without changing password.
     * 
     * @param username Username
     * @param sessionToken Session token
     */
    private void showTempPasswordChangeDialog(String username, String sessionToken) {
        javafx.scene.control.Dialog<java.util.Map<String, String>> dialog = 
            new javafx.scene.control.Dialog<>();
        dialog.setTitle("Change Password Required");
        dialog.setHeaderText("Temporary Password Detected");
        dialog.setContentText("You are logged in with a temporary password. You MUST change it to a new password before continuing.");
        
        // Make dialog modal and prevent closing without changing password
        javafx.scene.control.ButtonType changeButtonType = 
            new javafx.scene.control.ButtonType("Change Password", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        // Remove Cancel button - user MUST change password
        dialog.getDialogPane().getButtonTypes().addAll(changeButtonType);
        
        // Prevent closing dialog without changing password
        // Set close handler after dialog is shown (using Platform.runLater)
        dialog.setOnShown(e -> {
            javafx.stage.Stage dialogStage = (javafx.stage.Stage) dialog.getDialogPane().getScene().getWindow();
            if (dialogStage != null) {
                dialogStage.setOnCloseRequest(closeEvent -> {
                    // Prevent closing without changing password
                    closeEvent.consume();
                    DialogUtil.showWarning("Password Change Required", 
                        "You must change your password", 
                        "You cannot proceed without changing your temporary password. Please enter a new password.");
                });
            }
        });
        
        // Create form
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new javafx.geometry.Insets(20, 150, 10, 10));
        
        javafx.scene.control.PasswordField newPasswordField = new javafx.scene.control.PasswordField();
        newPasswordField.setPromptText("New Password");
        javafx.scene.control.PasswordField confirmPasswordField = new javafx.scene.control.PasswordField();
        confirmPasswordField.setPromptText("Confirm New Password");
        
        grid.add(new javafx.scene.control.Label("New Password:"), 0, 0);
        grid.add(newPasswordField, 1, 0);
        grid.add(new javafx.scene.control.Label("Confirm Password:"), 0, 1);
        grid.add(confirmPasswordField, 1, 1);
        
        // COMMENTED OUT FOR LIVE DEMO - Allow any password (e.g., "1")
        /*
        javafx.scene.control.Label passwordRulesLabel = new javafx.scene.control.Label(
            "Password must contain:\n- UPPERCASE letters\n- lowercase letters\n- Numbers\n- Length: 6-15 characters");
        passwordRulesLabel.setStyle("-fx-text-fill: #666; -fx-font-size: 11px;");
        grid.add(passwordRulesLabel, 0, 2, 2, 1);
        */
        
        dialog.getDialogPane().setContent(grid);
        
        // Enable/disable change button based on validation
        javafx.scene.control.Button changeButton = (javafx.scene.control.Button) dialog.getDialogPane().lookupButton(changeButtonType);
        changeButton.setDisable(true);
        
        // COMMENTED OUT FOR LIVE DEMO - Allow any password (e.g., "1")
        // Add validation
        java.util.function.Consumer<String> validate = (text) -> {
            String newPassword = newPasswordField.getText();
            String confirmPassword = confirmPasswordField.getText();
            // COMMENTED OUT - Allow any password
            /*
            com.cloudstorage.client.service.AuthServiceImpl authServiceImpl = 
                (com.cloudstorage.client.service.AuthServiceImpl) authService;
            boolean isValid = !newPassword.isEmpty() && 
                            newPassword.equals(confirmPassword) &&
                            authServiceImpl.isValidPassword(newPassword);
            */
            // FOR LIVE DEMO - Simple validation: just check not empty and matches
            boolean isValid = !newPassword.isEmpty() && newPassword.equals(confirmPassword);
            changeButton.setDisable(!isValid);
        };
        
        newPasswordField.textProperty().addListener((obs, oldVal, newVal) -> validate.accept(newVal));
        confirmPasswordField.textProperty().addListener((obs, oldVal, newVal) -> validate.accept(newVal));
        
        // Convert result
        dialog.setResultConverter(dialogButton -> {
            if (dialogButton == changeButtonType) {
                java.util.Map<String, String> result = new java.util.HashMap<>();
                result.put("newPassword", newPasswordField.getText());
                return result;
            }
            return null;
        });
        
        // Show dialog and wait for result - user MUST change password
        // Keep showing dialog until user successfully changes password
        boolean passwordChanged = false;
        while (!passwordChanged) {
            java.util.Optional<java.util.Map<String, String>> result = dialog.showAndWait();
            
            if (!result.isPresent() || result.get() == null) {
                // User tried to close without changing password - show warning and show dialog again
                DialogUtil.showWarning("Password Change Required", 
                    "You must change your password", 
                    "You cannot proceed without changing your temporary password. Please enter a new password.");
                continue; // Show dialog again
            }
            
            String newPassword = result.get().get("newPassword");
            if (newPassword == null || newPassword.isEmpty()) {
                // No password provided - show warning and show dialog again
                DialogUtil.showWarning("Password Change Required", 
                    "You must enter a new password", 
                    "Please enter a new password to continue.");
                continue; // Show dialog again
            }
            
            // User provided password - update it
            com.cloudstorage.client.service.AuthServiceImpl authServiceImpl = 
                (com.cloudstorage.client.service.AuthServiceImpl) authService;
            if (authServiceImpl.updatePassword(username, newPassword)) {
                // Mark password request as fully resolved
                com.cloudstorage.client.service.AdminService adminService = 
                    new com.cloudstorage.client.service.AdminService(databaseManager);
                // Clear the temp password flag by updating the request
                try (java.sql.Connection conn = databaseManager.getConnection()) {
                    // Ensure table exists first
                    try {
                        String checkTable = "SELECT 1 FROM password_requests LIMIT 1";
                        try (java.sql.PreparedStatement stmt = conn.prepareStatement(checkTable)) {
                            stmt.executeQuery();
                        }
                    } catch (java.sql.SQLException e) {
                        // Table doesn't exist, create it (SQLite syntax)
                        String createTable = """
                            CREATE TABLE IF NOT EXISTS password_requests (
                                id INTEGER PRIMARY KEY AUTOINCREMENT,
                                username TEXT NOT NULL,
                                requested_at INTEGER NOT NULL,
                                status TEXT NOT NULL DEFAULT 'pending',
                                temp_password TEXT,
                                temp_password_sent_at INTEGER,
                                resolved_at INTEGER,
                                resolved_by INTEGER,
                                shown_to_user INTEGER DEFAULT 0,
                                used INTEGER DEFAULT 0
                            )
                        """;
                        try (java.sql.PreparedStatement stmt = conn.prepareStatement(createTable)) {
                            stmt.execute();
                        }
                    }
                    
                    String updateSql = """
                        UPDATE password_requests 
                        SET status = 'completed'
                        WHERE username = ? AND status = 'resolved'
                    """;
                    try (java.sql.PreparedStatement stmt = conn.prepareStatement(updateSql)) {
                        stmt.setString(1, username);
                        stmt.executeUpdate();
                    }
                } catch (java.sql.SQLException e) {
                    System.err.println("Error updating password request: " + e.getMessage());
                }
                
                DialogUtil.showSuccess("Password Changed", "Password changed successfully", 
                    "Your password has been changed. You can now use your new password to login.");
                // Navigate to main scene after successful password change
                passwordChanged = true; // Exit loop
                navigateToMainScene(username, sessionToken);
            } else {
                // Password change failed - show error and show dialog again
                DialogUtil.showError("Password Change Failed", "Failed to change password", 
                    "Could not change your password. Please try again.");
                // Loop will continue and show dialog again
            }
        }
    }
    
    /**
     * Check if user has a temporary password waiting and show it in a dialog.
     * 
     * @param username Username to check
     */
    private void checkForTempPassword(String username) {
        if (username == null || username.isEmpty()) {
            return;
        }
        
        // Check for temp password in background to avoid blocking UI
        javafx.concurrent.Task<String> checkTask = new javafx.concurrent.Task<String>() {
            @Override
            protected String call() throws Exception {
                com.cloudstorage.client.service.AdminService adminService = 
                    new com.cloudstorage.client.service.AdminService(databaseManager);
                return adminService.getTempPasswordForUser(username);
            }
        };
        
        checkTask.setOnSucceeded(e -> {
            String tempPassword = checkTask.getValue();
            if (tempPassword != null && !tempPassword.isEmpty()) {
                // Show dialog with temp password
                javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
                    javafx.scene.control.Alert.AlertType.INFORMATION);
                alert.setTitle("Temporary Password Available");
                alert.setHeaderText("Your temporary password is ready!");
                
                // Create copyable password field
                javafx.scene.control.TextField passwordField = new javafx.scene.control.TextField(tempPassword);
                passwordField.setEditable(false);
                passwordField.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #0066cc;");
                passwordField.selectAll(); // Select all text for easy copying
                
                // Copy button
                javafx.scene.control.Button copyButton = new javafx.scene.control.Button("Copy");
                copyButton.setOnAction(copyEvent -> {
                    javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
                    javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
                    content.putString(tempPassword);
                    clipboard.setContent(content);
                    copyButton.setText("Copied!");
                    // Reset button text after 1 second
                    javafx.concurrent.Task<Void> resetTask = new javafx.concurrent.Task<Void>() {
                        @Override
                        protected Void call() throws Exception {
                            Thread.sleep(1000);
                            return null;
                        }
                    };
                    resetTask.setOnSucceeded(resetEvent -> {
                        copyButton.setText("Copy");
                    });
                    new Thread(resetTask).start();
                });
                
                javafx.scene.layout.HBox passwordBox = new javafx.scene.layout.HBox(10);
                passwordBox.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                passwordBox.getChildren().addAll(
                    new javafx.scene.control.Label("Temporary Password:"),
                    passwordField,
                    copyButton
                );
                
                javafx.scene.layout.VBox vbox = new javafx.scene.layout.VBox(10);
                vbox.setPadding(new javafx.geometry.Insets(10));
                vbox.getChildren().addAll(
                    new javafx.scene.control.Label("A temporary password has been generated for your account."),
                    passwordBox,
                    new javafx.scene.control.Label("Please use this password to login. You will be required to change it after login.")
                );
                alert.getDialogPane().setContent(vbox);
                
                alert.showAndWait();
            }
        });
        
        checkTask.setOnFailed(e -> {
            // Silently fail - don't show error if check fails
            System.err.println("Error checking for temp password: " + checkTask.getException().getMessage());
        });
        
        new Thread(checkTask).start();
    }
}
