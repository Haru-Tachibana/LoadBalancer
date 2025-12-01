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
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

/**
 * Registration controller for user registration window.
 * Separate controller following lecturer's pattern - one controller per window.
 */
public class RegistrationController {
    
    private final DatabaseManager databaseManager;
    private final AuthService authService;
    private Stage primaryStage;
    private Runnable onRegistrationSuccess;
    private String registeredUsername;
    
    public RegistrationController(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.authService = new AuthServiceImpl(databaseManager);
    }
    
    public void setPrimaryStage(Stage primaryStage) {
        this.primaryStage = primaryStage;
    }
    
    public void setOnRegistrationSuccess(Runnable callback) {
        this.onRegistrationSuccess = callback;
    }
    
    /**
     * Create the registration scene.
     */
    public Scene createScene() {
        GridPane grid = new GridPane();
        grid.setPadding(new Insets(20));
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setAlignment(Pos.CENTER);
        grid.setStyle(ColorScheme.STYLE_BACKGROUND);
        
        Label titleLabel = new Label("Register New Account");
        titleLabel.setStyle("-fx-font-size: 18px; " + ColorScheme.STYLE_TEXT_HEADER);
        GridPane.setColumnSpan(titleLabel, 2);
        grid.add(titleLabel, 0, 0);
        
        // Username
        Label usernameLabel = new Label("Username:");
        usernameLabel.setStyle(ColorScheme.STYLE_TEXT_REGULAR);
        TextField usernameField = new TextField();
        usernameField.setPromptText("Enter username");
        usernameField.setPrefWidth(250);
        usernameField.setStyle(ColorScheme.STYLE_INPUT);
        grid.add(usernameLabel, 0, 1);
        grid.add(usernameField, 1, 1);
        
        // Password
        Label passwordLabel = new Label("Password:");
        passwordLabel.setStyle(ColorScheme.STYLE_TEXT_REGULAR);
        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("Enter password");
        passwordField.setPrefWidth(250);
        passwordField.setStyle(ColorScheme.STYLE_INPUT);
        grid.add(passwordLabel, 0, 2);
        grid.add(passwordField, 1, 2);
        
        // Confirm Password
        Label confirmPasswordLabel = new Label("Confirm:");
        confirmPasswordLabel.setStyle(ColorScheme.STYLE_TEXT_REGULAR);
        PasswordField confirmPasswordField = new PasswordField();
        confirmPasswordField.setPromptText("Confirm password");
        confirmPasswordField.setPrefWidth(250);
        confirmPasswordField.setStyle(ColorScheme.STYLE_INPUT);
        grid.add(confirmPasswordLabel, 0, 3);
        grid.add(confirmPasswordField, 1, 3);
        
        // Email (optional)
        Label emailLabel = new Label("Email:");
        emailLabel.setStyle(ColorScheme.STYLE_TEXT_REGULAR);
        TextField emailField = new TextField();
        emailField.setPromptText("Optional");
        emailField.setPrefWidth(250);
        emailField.setStyle(ColorScheme.STYLE_INPUT);
        grid.add(emailLabel, 0, 4);
        grid.add(emailField, 1, 4);
        
        // Password rules label
        // COMMENTED OUT FOR LIVE DEMO - Allow any password (e.g., "1")
        /*
        Label passwordRulesLabel = new Label(
            "Password must contain:\n• UPPER CASE letters\n• lowercase letters\n• Numbers\n• Length: 6-15 characters");
        passwordRulesLabel.setStyle(ColorScheme.STYLE_TEXT_MUTED + " -fx-font-size: 11px;");
        passwordRulesLabel.setWrapText(true);
        GridPane.setColumnSpan(passwordRulesLabel, 2);
        grid.add(passwordRulesLabel, 0, 5);
        */
        
        // Error label
        Label errorLabel = new Label();
        errorLabel.setStyle(ColorScheme.STYLE_ERROR);
        errorLabel.setVisible(false);
        GridPane.setColumnSpan(errorLabel, 2);
        grid.add(errorLabel, 0, 6);
        
        // Buttons
        HBox buttonBox = new HBox(10);
        buttonBox.setAlignment(Pos.CENTER);
        buttonBox.setPadding(new Insets(10, 0, 0, 0));
        
        Button registerBtn = new Button("Register");
        registerBtn.setDefaultButton(true);
        registerBtn.setStyle(ColorScheme.STYLE_BUTTON_PRIMARY);
        registerBtn.setPrefWidth(120);
        registerBtn.setTooltip(new Tooltip("Create a new account"));
        
        Button cancelBtn = new Button("Cancel");
        cancelBtn.setPrefWidth(120);
        cancelBtn.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        cancelBtn.setTooltip(new Tooltip("Cancel registration and return to login"));
        cancelBtn.setOnAction(e -> {
            if (primaryStage != null) {
                primaryStage.close();
            }
        });
        
        buttonBox.getChildren().addAll(registerBtn, cancelBtn);
        GridPane.setColumnSpan(buttonBox, 2);
        grid.add(buttonBox, 0, 7);
        
        // Register button handler
        registerBtn.setOnAction(e -> {
            String username = usernameField.getText().trim();
            String password = passwordField.getText();
            String confirmPassword = confirmPasswordField.getText();
            String email = emailField.getText().trim();
            
            errorLabel.setVisible(false);
            
            // Validation
            if (username.isEmpty() || password.isEmpty()) {
                errorLabel.setText("Username and password are required");
                errorLabel.setVisible(true);
                return;
            }
            
            // Validate username (minimum 1 character for testing)
            if (username.isEmpty()) {
                errorLabel.setText("Username cannot be empty");
                errorLabel.setVisible(true);
                return;
            }
            
            // COMMENTED OUT FOR LIVE DEMO - Allow any password (e.g., "1")
            // Validate password rules: UPPER CASE, LOWERCASE, NUMBERS, length 6-15
            /*
            if (password.isEmpty()) {
                errorLabel.setText("Password cannot be empty");
                errorLabel.setVisible(true);
                return;
            }
            
            if (password.length() < 6 || password.length() > 15) {
                errorLabel.setText("Password must be between 6 and 15 characters");
                errorLabel.setVisible(true);
                return;
            }
            
            boolean hasUpperCase = false;
            boolean hasLowerCase = false;
            boolean hasNumber = false;
            
            for (char c : password.toCharArray()) {
                if (Character.isUpperCase(c)) {
                    hasUpperCase = true;
                } else if (Character.isLowerCase(c)) {
                    hasLowerCase = true;
                } else if (Character.isDigit(c)) {
                    hasNumber = true;
                }
            }
            
            if (!hasUpperCase) {
                errorLabel.setText("Password must contain at least one UPPER CASE letter");
                errorLabel.setVisible(true);
                return;
            }
            
            if (!hasLowerCase) {
                errorLabel.setText("Password must contain at least one lowercase letter");
                errorLabel.setVisible(true);
                return;
            }
            
            if (!hasNumber) {
                errorLabel.setText("Password must contain at least one number");
                errorLabel.setVisible(true);
                return;
            }
            */
            
            // Minimal validation: only check if password is not empty
            if (password.isEmpty()) {
                errorLabel.setText("Password cannot be empty");
                errorLabel.setVisible(true);
                return;
            }
            
            if (!password.equals(confirmPassword)) {
                errorLabel.setText("Passwords do not match");
                errorLabel.setVisible(true);
                return;
            }
            
            // Register user
            boolean success = authService.register(username, password, email.isEmpty() ? null : email);
            
            if (success) {
                registeredUsername = username;
                DialogUtil.showSuccess("Registration Successful", "Account created", 
                    "You can now login with your credentials.");
                if (onRegistrationSuccess != null) {
                    onRegistrationSuccess.run();
                }
                if (primaryStage != null) {
                    primaryStage.close();
                }
            } else {
                errorLabel.setText("Username already exists or registration failed");
                errorLabel.setVisible(true);
            }
        });
        
        Scene scene = new Scene(grid, 400, 380);
        return scene;
    }
    
    /**
     * Show registration window as modal dialog.
     */
    public void show(Stage parentStage) {
        Stage registerStage = new Stage();
        registerStage.initOwner(parentStage);
        registerStage.initModality(Modality.WINDOW_MODAL);
        registerStage.setTitle("Register New Account");
        registerStage.setResizable(false);
        
        setPrimaryStage(registerStage);
        Scene scene = createScene();
        registerStage.setScene(scene);
        registerStage.centerOnScreen();
        registerStage.show();
    }
    
    /**
     * Get the username of the registered user.
     */
    public String getRegisteredUsername() {
        return registeredUsername;
    }
}
