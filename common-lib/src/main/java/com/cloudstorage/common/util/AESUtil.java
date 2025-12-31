/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.util;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.SecureRandom;

/**
 * AES-GCM encryption utility.
 * 
 * Implemented features:
 * - Full AES-GCM encryption/decryption (256-bit keys)
 * - IV/nonce generation and storage
 * - Authenticated encryption with associated data (AEAD)
 * - Authentication tag verification
 * 
 * Future enhancements:
 * - Key derivation from user password (PBKDF2/Argon2)
 * - Secure key storage (key vault integration)
 * - Key rotation policies
 * - Hardware security modules (HSM) integration
 */

public class AESUtil {
    
    private static final String ALGORITHM = "AES";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12; // 96 bits for GCM
    private static final int GCM_TAG_LENGTH = 16; // 128 bits for authentication tag
    private static final int KEY_SIZE = 256; // 256-bit key
    
    public static SecretKey generateKey() {
        try {
            KeyGenerator keyGenerator = KeyGenerator.getInstance(ALGORITHM);
            keyGenerator.init(KEY_SIZE);
            return keyGenerator.generateKey();
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate AES key", e);
        }
    }
    

    // Encrypt data using AES-GCM.
    public static byte[] encrypt(byte[] data, SecretKey key) {
        if (data == null || key == null) {
            throw new IllegalArgumentException("Data and key cannot be null");
        }
        
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            
            byte[] iv = new byte[GCM_IV_LENGTH];
            SecureRandom secureRandom = new SecureRandom();
            secureRandom.nextBytes(iv);
            
            GCMParameterSpec parameterSpec = new GCMParameterSpec(GCM_TAG_LENGTH * 8, iv);
            cipher.init(Cipher.ENCRYPT_MODE, key, parameterSpec);
            
            byte[] encrypted = cipher.doFinal(data);
            
            ByteBuffer byteBuffer = ByteBuffer.allocate(iv.length + encrypted.length);
            byteBuffer.put(iv);
            byteBuffer.put(encrypted);
            
            return byteBuffer.array();
        } catch (Exception e) {
            throw new RuntimeException("Encryption failed: " + e.getMessage(), e);
        }
    }

    // Decrypt data using AES-GCM.
    public static byte[] decrypt(byte[] encryptedData, SecretKey key) {
        if (encryptedData == null || key == null) {
            throw new IllegalArgumentException("Encrypted data and key cannot be null");
        }
        
        if (encryptedData.length < GCM_IV_LENGTH) {
            throw new IllegalArgumentException("Encrypted data too short to contain IV");
        }
        
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            
            ByteBuffer byteBuffer = ByteBuffer.wrap(encryptedData);
            byte[] iv = new byte[GCM_IV_LENGTH];
            byteBuffer.get(iv);
            
            byte[] cipherText = new byte[byteBuffer.remaining()];
            byteBuffer.get(cipherText);
            
            GCMParameterSpec parameterSpec = new GCMParameterSpec(GCM_TAG_LENGTH * 8, iv);
            cipher.init(Cipher.DECRYPT_MODE, key, parameterSpec);

            return cipher.doFinal(cipherText);
        } catch (javax.crypto.AEADBadTagException e) {
            throw new RuntimeException("Decryption failed: Authentication tag verification failed - data may be tampered", e);
        } catch (Exception e) {
            throw new RuntimeException("Decryption failed: " + e.getMessage(), e);
        }
    }

    public static SecretKey keyFromBytes(byte[] keyBytes) {
        return new SecretKeySpec(keyBytes, ALGORITHM);
    }
}
