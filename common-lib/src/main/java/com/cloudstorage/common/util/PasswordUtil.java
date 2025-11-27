package com.cloudstorage.common.util;

import de.mkammerer.argon2.Argon2;
import de.mkammerer.argon2.Argon2Factory;

/**
 * Password utility using Argon2 for hashing.
 * 
 * Why Argon2 over BCrypt:
 * - Won Password Hashing Competition 2015
 * - Resistant to GPU/ASIC cracking attacks
 * - Configurable memory hardness (prevents parallel attacks)
 * - Better protection against side-channel attacks
 * - Recommended by OWASP and security experts
 * 
 * Password utility features:
 * - Argon2id password hashing (hybrid of Argon2i and Argon2d)
 * - Password verification
 * - Comprehensive password strength validation
 * 
 * Argon2 Parameters:
 * - Iterations: 2 (time cost)
 * - Memory: 65536 KB (64 MB - memory cost)
 * - Parallelism: 1 (threads)
 * - Type: Argon2id (resistant to both side-channel and time-memory trade-off attacks)
 */
public class PasswordUtil {
    
    // Argon2 parameters - balanced for security and performance
    private static final int ITERATIONS = 3;        // Time cost
    private static final int MEMORY = 65536;        // Memory cost in KB (64 MB)
    private static final int PARALLELISM = 1;       // Number of threads
    
    // Singleton Argon2 instance
    private static final Argon2 argon2 = Argon2Factory.create(
        Argon2Factory.Argon2Types.ARGON2id,  // Hybrid mode: best of both worlds
        32,  // Salt length
        64   // Hash length
    );
    
    /**
     * Hash a plaintext password using Argon2id.
     * 
     * Argon2id is the recommended variant:
     * - Argon2i: Optimized against side-channel attacks
     * - Argon2d: Optimized against GPU cracking
     * - Argon2id: Hybrid approach with benefits of both
     * 
     * @param plaintextPassword The plaintext password
     * @return Argon2 hash (includes algorithm, parameters, salt, and hash)
     */
    public static String hashPassword(String plaintextPassword) {
        if (plaintextPassword == null || plaintextPassword.isEmpty()) {
            throw new IllegalArgumentException("Password cannot be null or empty");
        }
        
        try {
            // Hash the password
            // The hash includes: $argon2id$v=19$m=65536,t=2,p=1$<salt>$<hash>
            return argon2.hash(ITERATIONS, MEMORY, PARALLELISM, plaintextPassword.toCharArray());
        } catch (Exception e) {
            throw new RuntimeException("Failed to hash password: " + e.getMessage(), e);
        }
    }
    
    /**
     * Verify a plaintext password against an Argon2 hash.
     * 
     * This method is timing-attack safe and automatically extracts
     * the parameters from the hash string.
     * 
     * @param plaintextPassword The plaintext password to verify
     * @param hashedPassword The Argon2 hash to verify against
     * @return true if password matches, false otherwise
     */
    public static boolean verifyPassword(String plaintextPassword, String hashedPassword) {
        if (plaintextPassword == null || hashedPassword == null) {
            return false;
        }
        
        try {
            // Verify password (automatically parses parameters from hash)
            boolean result = argon2.verify(hashedPassword, plaintextPassword.toCharArray());
            
            // Clear sensitive data from memory (security best practice)
            // Note: Argon2 library handles this internally for char arrays
            
            return result;
        } catch (Exception e) {
            // Invalid hash format or other error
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
        
        // Check for complexity requirements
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
        
        // Require at least 3 out of 4 complexity requirements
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