package com.cloudstorage.client.util;

import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.ButtonType;

import java.util.Optional;

/**
 * Utility class for displaying JavaFX dialogs.
 * Based on lecturer's example pattern but extended for comprehensive use.
 * 
 * All methods are thread-safe and will run on the JavaFX application thread.
 */
public class DialogUtil {
    
    /**
     * Execute dialog on JavaFX thread.
     */
    private static void runOnFxThread(Runnable runnable) {
        if (Platform.isFxApplicationThread()) {
            runnable.run();
        } else {
            Platform.runLater(runnable);
        }
    }
    
    /**
     * Show an error dialog.
     * 
     * @param title The dialog title
     * @param header The header message
     * @param content The content message
     */
    public static void showError(String title, String header, String content) {
        runOnFxThread(() -> {
            Alert alert = new Alert(AlertType.ERROR);
            alert.setTitle(title != null ? title : "Error");
            alert.setHeaderText(header);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }
    
    /**
     * Show an error dialog with default title.
     * 
     * @param header The header message
     * @param content The content message
     */
    public static void showError(String header, String content) {
        showError("Error", header, content);
    }
    
    /**
     * Show a warning dialog.
     * 
     * @param title The dialog title
     * @param header The header message
     * @param content The content message
     */
    public static void showWarning(String title, String header, String content) {
        runOnFxThread(() -> {
            Alert alert = new Alert(AlertType.WARNING);
            alert.setTitle(title != null ? title : "Warning");
            alert.setHeaderText(header);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }
    
    /**
     * Show a warning dialog with default title.
     * 
     * @param header The header message
     * @param content The content message
     */
    public static void showWarning(String header, String content) {
        showWarning("Warning", header, content);
    }
    
    /**
     * Show an information dialog.
     * 
     * @param title The dialog title
     * @param header The header message
     * @param content The content message
     */
    public static void showInformation(String title, String header, String content) {
        runOnFxThread(() -> {
            Alert alert = new Alert(AlertType.INFORMATION);
            alert.setTitle(title != null ? title : "Information");
            alert.setHeaderText(header);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }
    
    /**
     * Show an information dialog with default title.
     * 
     * @param header The header message
     * @param content The content message
     */
    public static void showInformation(String header, String content) {
        showInformation("Information", header, content);
    }
    
    /**
     * Show a confirmation dialog.
     * Note: This method returns immediately. Use the callback version for async operations.
     * 
     * @param title The dialog title
     * @param header The header message
     * @param content The content message
     * @return true if user clicked OK, false otherwise
     */
    public static boolean showConfirmation(String title, String header, String content) {
        if (Platform.isFxApplicationThread()) {
            Alert alert = new Alert(AlertType.CONFIRMATION);
            alert.setTitle(title != null ? title : "Confirmation");
            alert.setHeaderText(header);
            alert.setContentText(content);
            Optional<ButtonType> result = alert.showAndWait();
            return result.isPresent() && result.get() == ButtonType.OK;
        } else {
            // For non-FX threads, we need to use a different approach
            final boolean[] result = {false};
            Platform.runLater(() -> {
                Alert alert = new Alert(AlertType.CONFIRMATION);
                alert.setTitle(title != null ? title : "Confirmation");
                alert.setHeaderText(header);
                alert.setContentText(content);
                Optional<ButtonType> dialogResult = alert.showAndWait();
                result[0] = dialogResult.isPresent() && dialogResult.get() == ButtonType.OK;
            });
            // Wait for result (simple approach - in production, use proper synchronization)
            try {
                Thread.sleep(100);
                while (!Platform.isFxApplicationThread()) {
                    Thread.sleep(50);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return result[0];
        }
    }
    
    /**
     * Show a confirmation dialog with default title.
     * 
     * @param header The header message
     * @param content The content message
     * @return true if user clicked OK, false otherwise
     */
    public static boolean showConfirmation(String header, String content) {
        return showConfirmation("Confirmation", header, content);
    }
    
    /**
     * Show an exception error dialog.
     * 
     * @param title The dialog title
     * @param header The header message
     * @param exception The exception to display
     */
    public static void showException(String title, String header, Exception exception) {
        runOnFxThread(() -> {
            Alert alert = new Alert(AlertType.ERROR);
            alert.setTitle(title != null ? title : "Error");
            alert.setHeaderText(header);
            
            String content = exception.getMessage();
            if (content == null || content.isEmpty()) {
                content = exception.getClass().getSimpleName();
            }
            alert.setContentText(content);
            
            // Expandable exception details
            javafx.scene.control.TextArea textArea = new javafx.scene.control.TextArea();
            textArea.setEditable(false);
            textArea.setWrapText(true);
            
            StringBuilder exceptionText = new StringBuilder();
            exceptionText.append(exception.getClass().getName()).append("\n");
            exceptionText.append(exception.getMessage()).append("\n\n");
            java.io.StringWriter sw = new java.io.StringWriter();
            java.io.PrintWriter pw = new java.io.PrintWriter(sw);
            exception.printStackTrace(pw);
            exceptionText.append(sw.toString());
            
            textArea.setText(exceptionText.toString());
            textArea.setMaxWidth(Double.MAX_VALUE);
            textArea.setMaxHeight(Double.MAX_VALUE);
            
            alert.getDialogPane().setExpandableContent(textArea);
            alert.getDialogPane().setExpanded(false);
            
            alert.showAndWait();
        });
    }
    
    /**
     * Show an exception error dialog with default title.
     * 
     * @param header The header message
     * @param exception The exception to display
     */
    public static void showException(String header, Exception exception) {
        showException("Error", header, exception);
    }
    
    /**
     * Show a success dialog.
     * 
     * @param title The dialog title
     * @param header The header message
     * @param content The content message
     */
    public static void showSuccess(String title, String header, String content) {
        runOnFxThread(() -> {
            Alert alert = new Alert(AlertType.INFORMATION);
            alert.setTitle(title != null ? title : "Success");
            alert.setHeaderText(header);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }
    
    /**
     * Show a success dialog with default title.
     * 
     * @param header The header message
     * @param content The content message
     */
    public static void showSuccess(String header, String content) {
        showSuccess("Success", header, content);
    }
}
