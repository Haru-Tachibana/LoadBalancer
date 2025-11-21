/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.util;

import java.util.regex.Pattern;

/**
 * Filename validation utility using regex.
 * 
 * Validation features implemented:
 * 1. Basic filename pattern validation (alphanumeric, dots, hyphens, underscores)
 * 2. Maximum filename length validation (255 characters)
 * 3. Path separator detection and rejection
 * 4. Null byte detection and rejection
 * 5. Filename sanitisation (removes dangerous characters)
 * 6. Length limiting with extension preservation
 * 
 * Future enhancements:
 * - Platform-specific path validation (Windows vs Unix)
 * - Reserved filename checks (CON, PRN, AUX, NUL, etc. on Windows)
 * - Unicode normalization
 * - Support for different file systems (NTFS, ext4, etc.)
 */
public class FilenameValidator {
    
    private static final Pattern VALID_FILENAME_PATTERN = 
        Pattern.compile("^[a-zA-Z0-9._\\- ]+$");

    private static final int MAX_FILENAME_LENGTH = 255;
    private static final int MIN_FILENAME_LENGTH = 1;
    
    public static boolean isValid(String filename) {
        if (filename == null || filename.trim().isEmpty()) {
            return false;
        }
        
        String trimmed = filename.trim();

        if (trimmed.length() < MIN_FILENAME_LENGTH || trimmed.length() > MAX_FILENAME_LENGTH) {
            return false;
        } 
        if (trimmed.contains("/") || trimmed.contains("\\")) {
            return false;
        }
        if (trimmed.contains("\0")) {
            return false;
        }
        
        return VALID_FILENAME_PATTERN.matcher(trimmed).matches();
    }
    
    
    public static String sanitize(String filename) {
        if (filename == null || filename.isEmpty()) {
            return "unnamed";
        }
        
        String sanitized = filename.replaceAll("[\\\\/:*?\"<>|\\0]", "_");
       
        sanitized = sanitized.replaceAll("^\\.+|\\.+$", "");
        sanitized = sanitized.trim();
        
        if (sanitized.isEmpty()) {
            return "unnamed";
        }
        
        if (sanitized.length() > MAX_FILENAME_LENGTH) {
            String ext = "";
            int lastDot = sanitized.lastIndexOf('.');
            if (lastDot > 0) {
                ext = sanitized.substring(lastDot);
                sanitized = sanitized.substring(0, lastDot);
            }
            sanitized = sanitized.substring(0, Math.min(MAX_FILENAME_LENGTH - ext.length(), sanitized.length())) + ext;
        }
        
        return sanitized;
    }
}
