package com.cloudstorage.client.service;

/**
 * Authentication service interface.
 */
public interface AuthService {
    
    /**
     * Authenticate user with username and password.
     * 
     * @param username Username
     * @param password Plaintext password
     * @return Session token if authentication successful, null otherwise
     */
    String authenticate(String username, String password);
    
    /**
     * Register a new user.
     * 
     * @param username Username
     * @param password Plaintext password
     * @param email Email address (optional)
     * @return true if registration successful, false if username already exists
     */
    boolean register(String username, String password, String email);
    
    /**
     * Validate a session token.
     * 
     * @param token Session token
     * @return User ID if token is valid, null otherwise
     */
    Long validateSession(String token);
    
    /**
     * Logout and invalidate session.
     * 
     * @param token Session token
     * @return true if logout successful
     */
    boolean logout(String token);
    
    /**
     * Check if user is admin.
     * 
     * @param userId User ID
     * @return true if user is admin
     */
    boolean isAdmin(Long userId);
    
    /**
     * Get user role.
     * 
     * @param userId User ID
     * @return User role (admin or user)
     */
    String getUserRole(Long userId);
}
