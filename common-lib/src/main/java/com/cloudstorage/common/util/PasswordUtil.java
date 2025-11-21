/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.util;

import org.mindrot.jbcrypt.BCrypt;

/**
 * Password utility using BCrypt for hashing.
 * 
 * Password utility features:
 * - BCrypt password hashing with configurable rounds
 * - Password verification
 * - Basic password strength check (minimum length)
 * 
 * Future enhancements:
 * - Comprehensive password strength validation (complexity requirements)
 * - Password history tracking
 * - Password expiration policies
 * - Integration with password breach databases (Have I Been Pwned API)
 */
public class PasswordUtil {
    
    private static final int BCRYPT_ROUNDS = 10;
    
    public static String hashPassword(String plaintextPassword) {
        if (plaintextPassword == null || plaintextPassword.isEmpty()) {
            throw new IllegalArgumentException("Password cannot be null or empty");
        }
        
        return BCrypt.hashpw(plaintextPassword, BCrypt.gensalt(BCRYPT_ROUNDS));
    }
    
   
    public static boolean verifyPassword(String plaintextPassword, String hashedPassword) {
        if (plaintextPassword == null || hashedPassword == null) {
            return false;
        }
        
        try {
            return BCrypt.checkpw(plaintextPassword, hashedPassword);
        } catch (Exception e) {
            return false;
        }
    }
    
    /**
     * Check if password meets minimum requirements.
     * 
     * Password strength validation implemented:
     * - Minimum length check (8+ characters)
     * - Complexity requirements (uppercase, lowercase, numbers, special chars)
     * - Common password dictionary check
     * 
     * @param password The password to validate
     * @return true if password meets requirements
     */
    public static boolean isPasswordStrong(String password) {
        if (password == null || password.length() < 8) {
            return false;
        }
        
        boolean hasUpperCase = false;
        boolean hasLowerCase = false;
        boolean hasDigit = false;
        boolean hasSpecialChar = false;
        
        for (char c : password.toCharArray()) {
            if (Character.isUpperCase(c)) {
                hasUpperCase = true;
            } else if (Character.isLowerCase(c)) {
                hasLowerCase = true;
            } else if (Character.isDigit(c)) {
                hasDigit = true;
            } else if (!Character.isLetterOrDigit(c)) {
                hasSpecialChar = true;
            }
        }
        
        int complexityCount = 0;
        if (hasUpperCase) complexityCount++;
        if (hasLowerCase) complexityCount++;
        if (hasDigit) complexityCount++;
        if (hasSpecialChar) complexityCount++;
        
        if (complexityCount < 3) {
            return false;
        }
        
        // Check against common passwords
        String[] commonPasswords = {
            "password", "12345678", "password123", "admin123", "qwerty123",
            "welcome123", "letmein123", "monkey123", "dragon123", "master123"
        };
        
        String passwordLower = password.toLowerCase();
        for (String common : commonPasswords) {
            if (passwordLower.contains(common)) {
                return false;
            }
        }
        
        return true;
    }
}
