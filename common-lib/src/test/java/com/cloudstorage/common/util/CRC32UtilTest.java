package com.cloudstorage.common.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for CRC32Util.
 */
public class CRC32UtilTest {
    
    @Test
    public void testCalculateWithValidData() {
        byte[] data = "Hello World".getBytes();
        long checksum = CRC32Util.calculate(data);
        assertTrue(checksum > 0, "Checksum should be positive");
    }
    
    @Test
    public void testCalculateWithNull() {
        long checksum = CRC32Util.calculate(null);
        assertEquals(0L, checksum, "Checksum should be 0 for null data");
    }
    
    @Test
    public void testCalculateWithEmptyArray() {
        byte[] empty = new byte[0];
        long checksum = CRC32Util.calculate(empty);
        assertTrue(checksum >= 0, "Checksum should be valid for empty array");
    }
    
    @Test
    public void testCalculateWithPartialArray() {
        byte[] data = "Hello World".getBytes();
        long fullChecksum = CRC32Util.calculate(data);
        long partialChecksum = CRC32Util.calculate(data, 0, 5); // "Hello"
        assertNotEquals(fullChecksum, partialChecksum, "Partial checksum should differ from full");
    }
    
    @Test
    public void testCalculatePartialArrayThrowsException() {
        byte[] data = "Hello".getBytes();
        assertThrows(IllegalArgumentException.class, () -> {
            CRC32Util.calculate(data, -1, 3);
        }, "Should throw exception for negative offset");
        
        assertThrows(IllegalArgumentException.class, () -> {
            CRC32Util.calculate(data, 0, 10);
        }, "Should throw exception for length exceeding array size");
    }
    
    @Test
    public void testVerifyWithMatchingChecksum() {
        byte[] data = "Test Data".getBytes();
        long checksum = CRC32Util.calculate(data);
        assertTrue(CRC32Util.verify(data, checksum), "Verification should pass for matching checksum");
    }
    
    @Test
    public void testVerifyWithNonMatchingChecksum() {
        byte[] data = "Test Data".getBytes();
        assertFalse(CRC32Util.verify(data, 12345L), "Verification should fail for non-matching checksum");
    }
    
    @Test
    public void testCalculateConsistency() {
        byte[] data = "Consistent Test".getBytes();
        long checksum1 = CRC32Util.calculate(data);
        long checksum2 = CRC32Util.calculate(data);
        assertEquals(checksum1, checksum2, "Checksum should be consistent for same data");
    }
}

