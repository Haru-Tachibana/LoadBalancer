package com.cloudstorage.common.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for PasswordUtil.
 */
public class PasswordUtilTest {
    
    @Test
    public void testHashPassword() {
        String password = "testPassword123";
        String hash = PasswordUtil.hashPassword(password);
        assertNotNull(hash, "Hash should not be null");
        assertTrue(hash.startsWith("$argon2id$"), "Hash should start with argon2id prefix");
        assertNotEquals(password, hash, "Hash should differ from original password");
    }
    
    @Test
    public void testHashPasswordThrowsExceptionForNull() {
        assertThrows(IllegalArgumentException.class, () -> {
            PasswordUtil.hashPassword(null);
        }, "Should throw exception for null password");
    }
    
    @Test
    public void testHashPasswordThrowsExceptionForEmpty() {
        assertThrows(IllegalArgumentException.class, () -> {
            PasswordUtil.hashPassword("");
        }, "Should throw exception for empty password");
    }
    
    @Test
    public void testVerifyPasswordWithCorrectPassword() {
        String password = "correctPassword123";
        String hash = PasswordUtil.hashPassword(password);
        assertTrue(PasswordUtil.verifyPassword(password, hash), 
            "Verification should pass for correct password");
    }
    
    @Test
    public void testVerifyPasswordWithIncorrectPassword() {
        String password = "correctPassword123";
        String hash = PasswordUtil.hashPassword(password);
        assertFalse(PasswordUtil.verifyPassword("wrongPassword", hash), 
            "Verification should fail for incorrect password");
    }
    
    @Test
    public void testVerifyPasswordWithNullPassword() {
        String hash = PasswordUtil.hashPassword("test");
        assertFalse(PasswordUtil.verifyPassword(null, hash), 
            "Verification should fail for null password");
    }
    
    @Test
    public void testVerifyPasswordWithNullHash() {
        assertFalse(PasswordUtil.verifyPassword("test", null), 
            "Verification should fail for null hash");
    }
    
    @Test
    public void testIsPasswordStrongWithStrongPassword() {
        assertTrue(PasswordUtil.isPasswordStrong("StrongPass123!"), 
            "Should accept strong password with uppercase, lowercase, digit, special char");
    }
    
    @Test
    public void testIsPasswordStrongWithWeakPassword() {
        assertFalse(PasswordUtil.isPasswordStrong("weak"), 
            "Should reject password shorter than 8 characters");
        assertFalse(PasswordUtil.isPasswordStrong("weakpassword"), 
            "Should reject password without complexity");
    }
    
    @Test
    public void testIsPasswordStrongWithNull() {
        assertFalse(PasswordUtil.isPasswordStrong(null), 
            "Should reject null password");
    }
    
    @Test
    public void testPasswordHashUniqueness() {
        String password = "samePassword";
        String hash1 = PasswordUtil.hashPassword(password);
        String hash2 = PasswordUtil.hashPassword(password);
        // Hashes should be different due to salt, but both should verify
        assertNotEquals(hash1, hash2, "Hashes should differ due to different salts");
        assertTrue(PasswordUtil.verifyPassword(password, hash1), "First hash should verify");
        assertTrue(PasswordUtil.verifyPassword(password, hash2), "Second hash should verify");
    }
}

