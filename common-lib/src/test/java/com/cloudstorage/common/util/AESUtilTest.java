package com.cloudstorage.common.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import javax.crypto.SecretKey;

/**
 * Unit tests for AESUtil encryption/decryption.
 */
public class AESUtilTest {
    
    @Test
    public void testGenerateKey() {
        SecretKey key = AESUtil.generateKey();
        assertNotNull(key, "Generated key should not be null");
        assertEquals("AES", key.getAlgorithm(), "Key algorithm should be AES");
        assertEquals(32, key.getEncoded().length, "Key should be 256 bits (32 bytes)");
    }
    
    @Test
    public void testGenerateKeyUniqueness() {
        SecretKey key1 = AESUtil.generateKey();
        SecretKey key2 = AESUtil.generateKey();
        assertNotEquals(key1, key2, "Each generated key should be unique");
        assertFalse(java.util.Arrays.equals(key1.getEncoded(), key2.getEncoded()), 
            "Key bytes should be different");
    }
    
    @Test
    public void testEncryptDecryptRoundTrip() {
        SecretKey key = AESUtil.generateKey();
        byte[] originalData = "Hello, World! This is test data for encryption.".getBytes();
        
        byte[] encrypted = AESUtil.encrypt(originalData, key);
        byte[] decrypted = AESUtil.decrypt(encrypted, key);
        
        assertArrayEquals(originalData, decrypted, "Decrypted data should match original");
    }
    
    @Test
    public void testEncryptDecryptWithEmptyData() {
        SecretKey key = AESUtil.generateKey();
        byte[] emptyData = new byte[0];
        
        byte[] encrypted = AESUtil.encrypt(emptyData, key);
        byte[] decrypted = AESUtil.decrypt(encrypted, key);
        
        assertArrayEquals(emptyData, decrypted, "Empty data should encrypt/decrypt correctly");
    }
    
    @Test
    public void testEncryptDecryptWithLargeData() {
        SecretKey key = AESUtil.generateKey();
        byte[] largeData = new byte[10000];
        java.util.Random random = new java.util.Random();
        random.nextBytes(largeData);
        
        byte[] encrypted = AESUtil.encrypt(largeData, key);
        byte[] decrypted = AESUtil.decrypt(encrypted, key);
        
        assertArrayEquals(largeData, decrypted, "Large data should encrypt/decrypt correctly");
    }
    
    @Test
    public void testEncryptDecryptWithDifferentDataSizes() {
        SecretKey key = AESUtil.generateKey();
        
        // Test various sizes
        int[] sizes = {1, 16, 100, 1024, 4096};
        for (int size : sizes) {
            byte[] data = new byte[size];
            java.util.Random random = new java.util.Random();
            random.nextBytes(data);
            
            byte[] encrypted = AESUtil.encrypt(data, key);
            byte[] decrypted = AESUtil.decrypt(encrypted, key);
            
            assertArrayEquals(data, decrypted, "Data of size " + size + " should encrypt/decrypt correctly");
        }
    }
    
    @Test
    public void testEncryptThrowsExceptionForNullData() {
        SecretKey key = AESUtil.generateKey();
        assertThrows(IllegalArgumentException.class, () -> {
            AESUtil.encrypt(null, key);
        }, "Should throw exception for null data");
    }
    
    @Test
    public void testEncryptThrowsExceptionForNullKey() {
        byte[] data = "test data".getBytes();
        assertThrows(IllegalArgumentException.class, () -> {
            AESUtil.encrypt(data, null);
        }, "Should throw exception for null key");
    }
    
    @Test
    public void testDecryptThrowsExceptionForNullData() {
        SecretKey key = AESUtil.generateKey();
        assertThrows(IllegalArgumentException.class, () -> {
            AESUtil.decrypt(null, key);
        }, "Should throw exception for null encrypted data");
    }
    
    @Test
    public void testDecryptThrowsExceptionForNullKey() {
        SecretKey key = AESUtil.generateKey();
        byte[] encrypted = AESUtil.encrypt("test".getBytes(), key);
        
        assertThrows(IllegalArgumentException.class, () -> {
            AESUtil.decrypt(encrypted, null);
        }, "Should throw exception for null key");
    }
    
    @Test
    public void testDecryptThrowsExceptionForShortData() {
        SecretKey key = AESUtil.generateKey();
        byte[] shortData = new byte[5]; // Too short to contain IV (needs at least 12 bytes)
        
        assertThrows(IllegalArgumentException.class, () -> {
            AESUtil.decrypt(shortData, key);
        }, "Should throw exception for encrypted data too short to contain IV");
    }
    
    @Test
    public void testDecryptThrowsExceptionForWrongKey() {
        SecretKey key1 = AESUtil.generateKey();
        SecretKey key2 = AESUtil.generateKey();
        
        byte[] data = "test data".getBytes();
        byte[] encrypted = AESUtil.encrypt(data, key1);
        
        assertThrows(RuntimeException.class, () -> {
            AESUtil.decrypt(encrypted, key2);
        }, "Should throw exception when decrypting with wrong key");
    }
    
    @Test
    public void testEncryptProducesDifferentOutput() {
        SecretKey key = AESUtil.generateKey();
        byte[] data = "same data".getBytes();
        
        byte[] encrypted1 = AESUtil.encrypt(data, key);
        byte[] encrypted2 = AESUtil.encrypt(data, key);
        
        // Encrypted data should be different due to random IV
        assertFalse(java.util.Arrays.equals(encrypted1, encrypted2), 
            "Encrypted data should differ due to different IVs");
        
        // But both should decrypt to same data
        byte[] decrypted1 = AESUtil.decrypt(encrypted1, key);
        byte[] decrypted2 = AESUtil.decrypt(encrypted2, key);
        assertArrayEquals(data, decrypted1, "First encryption should decrypt correctly");
        assertArrayEquals(data, decrypted2, "Second encryption should decrypt correctly");
    }
    
    @Test
    public void testKeyFromBytes() {
        byte[] keyBytes = new byte[32];
        java.util.Random random = new java.util.Random();
        random.nextBytes(keyBytes);
        
        SecretKey key = AESUtil.keyFromBytes(keyBytes);
        assertNotNull(key, "Key should not be null");
        assertEquals("AES", key.getAlgorithm(), "Key algorithm should be AES");
        assertArrayEquals(keyBytes, key.getEncoded(), "Key bytes should match input");
    }
}

