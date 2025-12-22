/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.util;

import java.util.zip.CRC32;

/**
 * Utility class for CRC32 checksum calculation.
 * This is a working implementation for file integrity verification.
 * 
 * CRC32 utility features:
 * - CRC32 checksum calculation for byte arrays
 * - Partial array checksum calculation
 * - Checksum verification
 * 
 * Future enhancements:
 * - Streaming CRC32 calculation for large files
 * - Parallel CRC32 calculation for multiple chunks
 */

public class CRC32Util {
    
    // Calculate CRC32 checksum for byte array.
    public static long calculate(byte[] data) {
        if (data == null) {
            return 0L;
        }
        
        CRC32 crc32 = new CRC32();
        crc32.update(data);
        return crc32.getValue();
    }
    
    // Calculate CRC32 checksum for a portion of byte array.
    public static long calculate(byte[] data, int offset, int length) {
        if (data == null || offset < 0 || length < 0 || offset + length > data.length) {
            throw new IllegalArgumentException("Invalid parameters for CRC32 calculation");
        }
        
        CRC32 crc32 = new CRC32();
        crc32.update(data, offset, length);
        return crc32.getValue();
    }

    public static boolean verify(byte[] data, long expectedChecksum) {
        return calculate(data) == expectedChecksum;
    }
}
