/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * User DTO for authentication and user management.
 * 
 * Future enhancements: email validation, role-based access control (RBAC), 
 * user preferences, last login timestamp, account status (active/suspended),
 * and profile picture support.
 */

public class User {
    @JsonProperty("id")
    private Long id;
    
    @JsonProperty("username")
    private String username;
    
    @JsonProperty("passwordHash")
    private String passwordHash; // BCrypt hashed
    
    @JsonProperty("email")
    private String email;
    
    @JsonProperty("createdAt")
    private Long createdAt; // Unix timestamp
    
    // TODO enhancements: role, status, lastLogin, preferences, etc.

    public User() {
    }

    public User(String username, String passwordHash, String email) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.email = email;
        this.createdAt = System.currentTimeMillis();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public Long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Long createdAt) {
        this.createdAt = createdAt;
    }
}
