/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Authentication response DTO.
 * 
 * Future enhancements: refresh token support, session expiration time,
 * user permissions/roles, and security token details.
 */
public class AuthResponse {
    @JsonProperty("success")
    private Boolean success;
    
    @JsonProperty("token")
    private String token; 
    
    @JsonProperty("userId")
    private Long userId;
    
    @JsonProperty("username")
    private String username;
    
    @JsonProperty("message")
    private String message; 
    
    @JsonProperty("expiresIn")
    private Long expiresIn; 
    
    // Future enhancements: refreshToken, permissions, roles, etc.

    public AuthResponse() {
    }

    public AuthResponse(Boolean success, String message) {
        this.success = success;
        this.message = message;
    }

    public static AuthResponse success(String token, Long userId, String username) {
        AuthResponse response = new AuthResponse();
        response.success = true;
        response.token = token;
        response.userId = userId;
        response.username = username;
        response.expiresIn = 3600L; // 1 hour
        return response;
    }

    public static AuthResponse failure(String message) {
        return new AuthResponse(false, message);
    }

    public Boolean getSuccess() {
        return success;
    }

    public void setSuccess(Boolean success) {
        this.success = success;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public Long getExpiresIn() {
        return expiresIn;
    }

    public void setExpiresIn(Long expiresIn) {
        this.expiresIn = expiresIn;
    }
}
