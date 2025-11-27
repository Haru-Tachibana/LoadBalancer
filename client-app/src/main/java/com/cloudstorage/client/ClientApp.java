package com.cloudstorage.client;

import com.cloudstorage.client.controller.LoginController;
import com.cloudstorage.client.database.DatabaseManager;
import com.cloudstorage.client.util.AdminAccountFixer;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * JavaFX client application for cloud storage system.
 * 
 * Client features implemented:
 * 1. Complete file explorer UI with file tree
 * 2. File upload with progress bar
 * 3. File download functionality
 * 4. File open/preview
 * 5. Admin panel for user management
 * 6. File deletion
 * 7. File list refresh
 * 
 * Future enhancements:
 * - File sharing and permissions UI
 * - Search functionality
 * - File versioning UI
 * - Settings and preferences
 * - Offline mode support
 * - Sync status indicators
 */
public class ClientApp extends Application {
    
    private DatabaseManager databaseManager;
    
    @Override
    public void start(Stage primaryStage) {
        // Initialize database
        databaseManager = new DatabaseManager();
        databaseManager.initialize();
        
        // Ensure admin account exists and is correct (fix any issues)
        AdminAccountFixer adminFixer = new AdminAccountFixer(databaseManager);
        boolean adminFixed = adminFixer.ensureAdminAccount();
        if (adminFixed) {
            System.out.println("Admin account verified. Username: admin, Password: admin");
            // Verify it works
            adminFixer.verifyAdminAccount();
        } else {
            System.err.println("Failed to create/fix admin account!");
        }
        
        // Create login scene
        LoginController loginController = new LoginController(databaseManager);
        loginController.setPrimaryStage(primaryStage);
        Scene loginScene = loginController.createScene();
        
        primaryStage.setTitle("Cloud Storage Client - Login");
        primaryStage.setScene(loginScene);
        primaryStage.setWidth(450);
        primaryStage.setHeight(450);
        primaryStage.setMinWidth(400);
        primaryStage.setMinHeight(400);
        primaryStage.setResizable(true);
        primaryStage.centerOnScreen();
        primaryStage.show();
        
        // Scene navigation is handled by LoginController after successful login
    }
    
    @Override
    public void stop() {
        // Cleanup resources
        if (databaseManager != null) {
            databaseManager.close();
        }
    }
    
    public static void main(String[] args) {
        launch(args);
    }
}
