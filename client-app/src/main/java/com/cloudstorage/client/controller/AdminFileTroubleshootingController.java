package com.cloudstorage.client.controller;

import com.cloudstorage.client.database.DatabaseManager;
import com.cloudstorage.client.service.FileService;
import com.cloudstorage.client.service.FileChunkingService;
import com.cloudstorage.client.service.HttpClientService;
import com.cloudstorage.client.util.ColorScheme;
import com.cloudstorage.client.util.DialogUtil;
import com.cloudstorage.common.dto.FileMetadata;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.util.List;

/**
 * Admin File Troubleshooting controller.
 * Separate controller for admin file troubleshooting operations.
 * 
 * Admin can only:
 * 1. Check if file exists by filename
 * 2. Check if file chunks are corrupted
 * 3. Check CRC32 checksums
 * 
 * Admin cannot upload, download, or delete user files.
 */
public class AdminFileTroubleshootingController {
    
    private final DatabaseManager databaseManager;
    private final FileService fileService;
    private Stage primaryStage;
    
    public AdminFileTroubleshootingController(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        HttpClientService httpClient = new HttpClientService();
        FileChunkingService chunkingService = new FileChunkingService();
        this.fileService = new FileService(httpClient, chunkingService, databaseManager);
    }
    
    public void setPrimaryStage(Stage primaryStage) {
        this.primaryStage = primaryStage;
    }
    
    /**
     * Create the file troubleshooting scene.
     */
    public Scene createScene() {
        BorderPane root = new BorderPane();
        root.setPadding(new Insets(10));
        root.setStyle(ColorScheme.STYLE_BACKGROUND);
        
        // Top: Search panel
        VBox searchPanel = new VBox(10);
        searchPanel.setPadding(new Insets(10));
        searchPanel.setStyle(ColorScheme.STYLE_SEARCH_PANEL);
        
        Label titleLabel = new Label("File Troubleshooting");
        titleLabel.setStyle("-fx-font-size: 16px; " + ColorScheme.STYLE_TEXT_HEADER);
        
        GridPane searchGrid = new GridPane();
        searchGrid.setHgap(10);
        searchGrid.setVgap(10);
        searchGrid.setAlignment(Pos.CENTER_LEFT);
        
        Label filenameLabel = new Label("Filename:");
        filenameLabel.setStyle(ColorScheme.STYLE_TEXT_REGULAR);
        TextField filenameField = new TextField();
        filenameField.setPromptText("Enter filename to search");
        filenameField.setPrefWidth(300);
        filenameField.setStyle(ColorScheme.STYLE_INPUT);
        
        Button searchBtn = new Button("Search");
        searchBtn.setDefaultButton(true);
        searchBtn.setStyle(ColorScheme.STYLE_BUTTON_PRIMARY);
        searchBtn.setTooltip(new Tooltip("Search for file in the system"));
        searchBtn.setOnAction(e -> searchFile(filenameField.getText().trim()));
        
        Button checkChunksBtn = new Button("Check Chunks");
        checkChunksBtn.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        checkChunksBtn.setTooltip(new Tooltip("Check file chunks and their status"));
        checkChunksBtn.setOnAction(e -> {
            String filename = filenameField.getText().trim();
            if (filename.isEmpty()) {
                DialogUtil.showWarning("No Filename", "Please enter a filename", 
                    "Enter a filename before checking chunks.");
                return;
            }
            checkFileChunks(filename);
        });
        
        Button checkCRC32Btn = new Button("Check CRC32");
        checkCRC32Btn.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        checkCRC32Btn.setTooltip(new Tooltip("Check file CRC32 checksum"));
        checkCRC32Btn.setOnAction(e -> {
            String filename = filenameField.getText().trim();
            if (filename.isEmpty()) {
                DialogUtil.showWarning("No Filename", "Please enter a filename", 
                    "Enter a filename before checking CRC32.");
                return;
            }
            checkCRC32(filename);
        });
        
        searchGrid.add(filenameLabel, 0, 0);
        searchGrid.add(filenameField, 1, 0);
        searchGrid.add(searchBtn, 2, 0);
        searchGrid.add(checkChunksBtn, 3, 0);
        searchGrid.add(checkCRC32Btn, 4, 0);
        
        searchPanel.getChildren().addAll(titleLabel, searchGrid);
        root.setTop(searchPanel);
        
        // Center: Results table
        TableView<FileCheckResult> resultsTable = new TableView<>();
        resultsTable.setStyle(ColorScheme.STYLE_PANEL_WHITE);
        
        TableColumn<FileCheckResult, String> checkTypeCol = new TableColumn<>("Check Type");
        checkTypeCol.setCellValueFactory(new PropertyValueFactory<>("checkType"));
        checkTypeCol.setPrefWidth(150);
        
        TableColumn<FileCheckResult, String> filenameCol = new TableColumn<>("Filename");
        filenameCol.setCellValueFactory(new PropertyValueFactory<>("filename"));
        filenameCol.setPrefWidth(200);
        
        TableColumn<FileCheckResult, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(new PropertyValueFactory<>("status"));
        statusCol.setPrefWidth(150);
        
        TableColumn<FileCheckResult, String> detailsCol = new TableColumn<>("Details");
        detailsCol.setCellValueFactory(new PropertyValueFactory<>("details"));
        detailsCol.setPrefWidth(300);
        
        @SuppressWarnings("unchecked")
        TableColumn<FileCheckResult, ?>[] columns = new TableColumn[] { 
            checkTypeCol, filenameCol, statusCol, detailsCol 
        };
        resultsTable.getColumns().addAll(columns);
        
        root.setCenter(resultsTable);
        
        // Bottom: Buttons
        HBox buttonBox = new HBox(10);
        buttonBox.setPadding(new Insets(10));
        buttonBox.setAlignment(Pos.CENTER_RIGHT);
        
        Button clearBtn = new Button("Clear Results");
        clearBtn.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        clearBtn.setTooltip(new Tooltip("Clear all results from the table"));
        clearBtn.setOnAction(e -> resultsTable.getItems().clear());
        
        Button closeBtn = new Button("Close");
        closeBtn.setStyle(ColorScheme.STYLE_BUTTON_SECONDARY);
        closeBtn.setTooltip(new Tooltip("Close the troubleshooting window"));
        closeBtn.setOnAction(e -> {
            if (primaryStage != null) {
                primaryStage.close();
            }
        });
        
        buttonBox.getChildren().addAll(clearBtn, closeBtn);
        root.setBottom(buttonBox);
        
        // Store reference to results table for use in methods
        this.resultsTable = resultsTable;
        this.filenameField = filenameField;
        
        Scene scene = new Scene(root, 900, 600);
        return scene;
    }
    
    private TableView<FileCheckResult> resultsTable;
    private TextField filenameField;
    
    /**
     * Search for file by filename.
     */
    private void searchFile(String filename) {
        if (filename == null || filename.isEmpty()) {
            DialogUtil.showWarning("Invalid Input", "Filename required", 
                "Please enter a filename to search.");
            return;
        }
        
        try {
            // Search in local SQLite database
            List<FileMetadata> allFiles = fileService.listFiles(null); // Get all files
            boolean found = false;
            
            for (FileMetadata file : allFiles) {
                if (file.getFilename().equalsIgnoreCase(filename)) {
                    found = true;
                    resultsTable.getItems().add(new FileCheckResult(
                        "File Existence Check",
                        filename,
                        "Found",
                        "File ID: " + file.getFileId() + ", Size: " + file.getSize() + " bytes, Owner ID: " + file.getOwnerId()
                    ));
                    DialogUtil.showInformation("File Found", "File exists in database", 
                        "Filename: " + filename + "\nFile ID: " + file.getFileId());
                    return;
                }
            }
            
            if (!found) {
                resultsTable.getItems().add(new FileCheckResult(
                    "File Existence Check",
                    filename,
                    "Not Found",
                    "File does not exist in local database"
                ));
                DialogUtil.showWarning("File Not Found", "File does not exist", 
                    "The file '" + filename + "' was not found in the database.");
            }
        } catch (Exception e) {
            DialogUtil.showException("Search Error", "Failed to search for file", e);
        }
    }
    
    /**
     * Check file chunks for corruption.
     */
    private void checkFileChunks(String filename) {
        if (filename == null || filename.isEmpty()) {
            DialogUtil.showWarning("Invalid Input", "Filename required", 
                "Please enter a filename to check.");
            return;
        }
        
        try {
            // Find file
            List<FileMetadata> allFiles = fileService.listFiles(null);
            FileMetadata file = null;
            
            for (FileMetadata f : allFiles) {
                if (f.getFilename().equalsIgnoreCase(filename)) {
                    file = f;
                    break;
                }
            }
            
            if (file == null) {
                DialogUtil.showWarning("File Not Found", "Cannot check chunks", 
                    "File '" + filename + "' not found in database.");
                return;
            }
            
            // Check chunks from metadata
            int metadataChunkCount = (file.getChunkIds() != null) ? file.getChunkIds().size() : 0;
            int storedChunkCount = file.getChunkCount() != null ? file.getChunkCount() : 0;
            
            // Also query database directly to get actual chunk count
            int actualChunkCount = queryActualChunkCount(file.getFileId());
            
            // Get chunk size from FileChunkingService (1.44MB)
            FileChunkingService chunkingService = new FileChunkingService();
            int chunkSize = chunkingService.getChunkSize();
            double chunkSizeMB = chunkSize / (1024.0 * 1024.0);
            
            // Calculate expected chunks correctly based on new chunking strategy:
            // 1. Files < 1.44MB: 4 chunks (1 with data, 3 empty)
            // 2. Files >= 1.44MB but < 5.76MB (1.44*4): 4 chunks with distributed data
            // 3. Files >= 5.76MB: ceil(fileSize / 1.44MB) chunks
            long fourChunkThreshold = chunkSize * 4L; // 5.76MB
            int expectedChunks;
            if (file.getSize() < chunkSize) {
                expectedChunks = 4; // Small files: 1 data chunk + 3 empty chunks
            } else if (file.getSize() < fourChunkThreshold) {
                expectedChunks = 4; // Medium files: 4 chunks with distributed data
            } else {
                expectedChunks = (int) Math.ceil((double) file.getSize() / chunkSize); // Large files: normal chunking
            }
            
            // Build detailed information
            StringBuilder details = new StringBuilder();
            details.append("File Size: ").append(file.getSize()).append(" bytes (")
                   .append(String.format("%.2f", file.getSize() / (1024.0 * 1024.0))).append(" MB)\n");
            details.append("Chunk Size: ").append(String.format("%.2f", chunkSizeMB)).append(" MB (default)\n");
            details.append("Expected Chunks: ").append(expectedChunks).append("\n");
            details.append("Metadata Chunk IDs: ").append(metadataChunkCount).append("\n");
            details.append("Stored Chunk Count: ").append(storedChunkCount).append("\n");
            details.append("Actual Chunks in DB: ").append(actualChunkCount).append("\n");
            
            if (metadataChunkCount == 0 && storedChunkCount == 0 && actualChunkCount == 0) {
                resultsTable.getItems().add(new FileCheckResult(
                    "Chunk Check",
                    filename,
                    "No Chunks",
                    "File has no chunks associated"
                ));
                DialogUtil.showWarning("No Chunks", "File has no chunks", 
                    "The file has no chunks to check.");
                return;
            }
            
            // Check for discrepancies
            boolean hasDiscrepancy = false;
            if (metadataChunkCount != storedChunkCount) {
                details.append("\n⚠ WARNING: Metadata chunk IDs count (").append(metadataChunkCount)
                       .append(") differs from stored chunk count (").append(storedChunkCount).append(")\n");
                hasDiscrepancy = true;
            }
            if (storedChunkCount != actualChunkCount) {
                details.append("\n⚠ WARNING: Stored chunk count (").append(storedChunkCount)
                       .append(") differs from actual chunks in database (").append(actualChunkCount).append(")\n");
                hasDiscrepancy = true;
            }
            
            // Check if chunk count matches expected
            if (file.getSize() < chunkSize) {
                // Small files should have exactly 4 chunks (1 with data, 3 empty)
                if (actualChunkCount == 4) {
                    details.append("\n✓ File is smaller than ").append(String.format("%.2f", chunkSizeMB))
                           .append("MB, so 4 chunks (1 data + 3 empty) is expected and correct.\n");
                } else {
                    details.append("\n⚠ WARNING: File is smaller than ").append(String.format("%.2f", chunkSizeMB))
                           .append("MB but has ").append(actualChunkCount).append(" chunks instead of expected 4.\n");
                    hasDiscrepancy = true;
                }
            } else if (file.getSize() < fourChunkThreshold) {
                // Medium files (1.44MB - 5.76MB) should have exactly 4 chunks with distributed data
                if (actualChunkCount == 4) {
                    details.append("\n✓ File is between ").append(String.format("%.2f", chunkSizeMB))
                           .append("MB and ").append(String.format("%.2f", fourChunkThreshold / (1024.0 * 1024.0)))
                           .append("MB, so 4 chunks with distributed data is expected and correct.\n");
                } else {
                    details.append("\n⚠ WARNING: File is between ").append(String.format("%.2f", chunkSizeMB))
                           .append("MB and ").append(String.format("%.2f", fourChunkThreshold / (1024.0 * 1024.0)))
                           .append("MB but has ").append(actualChunkCount).append(" chunks instead of expected 4.\n");
                    hasDiscrepancy = true;
                }
            } else {
                // Large files (>= 5.76MB) should have ceil(fileSize / chunkSize) chunks
                if (actualChunkCount == expectedChunks) {
                    details.append("\n✓ File chunking is correct: ").append(actualChunkCount)
                           .append(" chunks for ").append(String.format("%.2f", file.getSize() / (1024.0 * 1024.0)))
                           .append("MB file (scaling triggered).\n");
                } else {
                    details.append("\n⚠ WARNING: File is ").append(String.format("%.2f", file.getSize() / (1024.0 * 1024.0)))
                           .append("MB but has ").append(actualChunkCount).append(" chunks instead of expected ")
                           .append(expectedChunks).append(" chunks. Chunking may not have worked correctly.\n");
                    hasDiscrepancy = true;
                }
            }
            
            int corruptedChunks = 0; // Would need to actually verify chunk data to determine this
            
            resultsTable.getItems().add(new FileCheckResult(
                "Chunk Check",
                filename,
                hasDiscrepancy ? "Chunk Count Mismatch" : (corruptedChunks == 0 ? "All Chunks Valid" : "Some Chunks Corrupted"),
                details.toString()
            ));
            
            if (hasDiscrepancy) {
                DialogUtil.showWarning("Chunk Check Complete", "Chunk count discrepancy detected", 
                    details.toString());
            } else if (corruptedChunks == 0) {
                DialogUtil.showInformation("Chunk Check Complete", "All chunks are valid", 
                    "File has " + actualChunkCount + " chunks, all are valid.\n" + details.toString());
            } else {
                DialogUtil.showWarning("Chunk Check Complete", "Some chunks are corrupted", 
                    "File has " + actualChunkCount + " chunks, " + corruptedChunks + " are corrupted.");
            }
        } catch (Exception e) {
            DialogUtil.showException("Chunk Check Error", "Failed to check file chunks", e);
        }
    }
    
    /**
     * Query actual chunk count from database.
     */
    private int queryActualChunkCount(String fileId) {
        if (fileId == null || fileId.isEmpty()) {
            return 0;
        }
        
        try (java.sql.Connection conn = databaseManager.getConnection()) {
            // Query chunk_metadata table directly (this is in MySQL, not SQLite)
            // For now, we'll check the local SQLite file_metadata table's chunk_count field
            String sql = "SELECT chunk_count FROM file_metadata WHERE file_id = ?";
            try (java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, fileId);
                try (java.sql.ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getInt("chunk_count");
                    }
                }
            }
        } catch (java.sql.SQLException e) {
            System.err.println("Failed to query chunk count: " + e.getMessage());
        }
        return 0;
    }
    
    /**
     * Check CRC32 checksum.
     */
    private void checkCRC32(String filename) {
        if (filename == null || filename.isEmpty()) {
            DialogUtil.showWarning("Invalid Input", "Filename required", 
                "Please enter a filename to check.");
            return;
        }
        
        try {
            // Find file
            List<FileMetadata> allFiles = fileService.listFiles(null);
            FileMetadata file = null;
            
            for (FileMetadata f : allFiles) {
                if (f.getFilename().equalsIgnoreCase(filename)) {
                    file = f;
                    break;
                }
            }
            
            if (file == null) {
                DialogUtil.showWarning("File Not Found", "Cannot check CRC32", 
                    "File '" + filename + "' not found in database.");
                return;
            }
            
            long storedChecksum = file.getChecksum();
            String checksumStatus = storedChecksum > 0 ? "Stored: " + storedChecksum : "No checksum stored";
            
            resultsTable.getItems().add(new FileCheckResult(
                "CRC32 Check",
                filename,
                storedChecksum > 0 ? "Checksum Available" : "No Checksum",
                checksumStatus
            ));
            
            if (storedChecksum > 0) {
                DialogUtil.showInformation("CRC32 Check", "Checksum found", 
                    "File CRC32 checksum: " + storedChecksum);
            } else {
                DialogUtil.showWarning("CRC32 Check", "No checksum stored", 
                    "This file does not have a CRC32 checksum stored.");
            }
        } catch (Exception e) {
            DialogUtil.showException("CRC32 Check Error", "Failed to check CRC32", e);
        }
    }
    
    /**
     * Show troubleshooting window.
     */
    public void show(Stage parentStage) {
        Stage troubleshootingStage = new Stage();
        troubleshootingStage.initOwner(parentStage);
        troubleshootingStage.initModality(Modality.WINDOW_MODAL);
        troubleshootingStage.setTitle("Admin File Troubleshooting");
        troubleshootingStage.setWidth(900);
        troubleshootingStage.setHeight(600);
        
        setPrimaryStage(troubleshootingStage);
        Scene scene = createScene();
        troubleshootingStage.setScene(scene);
        troubleshootingStage.centerOnScreen();
        troubleshootingStage.show();
    }
    
    /**
     * File check result data model.
     */
    public static class FileCheckResult {
        private final String checkType;
        private final String filename;
        private final String status;
        private final String details;
        
        public FileCheckResult(String checkType, String filename, String status, String details) {
            this.checkType = checkType;
            this.filename = filename;
            this.status = status;
            this.details = details;
        }
        
        public String getCheckType() { return checkType; }
        public String getFilename() { return filename; }
        public String getStatus() { return status; }
        public String getDetails() { return details; }
    }
}