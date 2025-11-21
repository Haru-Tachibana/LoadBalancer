/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.cloudstorage.common.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Authentication request DTO.
 * 
 * Future enhancements: 2FA support, device fingerprinting, CAPTCHA validation,
 * OAuth2 integration, and session management tokens.
 */
public class AuthRequest {
    @JsonProperty("username")
    private String username;
    
    @JsonProperty("password")
    private String password; // will be hashed server-side
    
    @JsonProperty("rememberMe")
    private Boolean rememberMe;
    
    //TODO: enhancements: deviceId, ipAddress, twoFactorCode, etc.

    public AuthRequest() {
    }

    public AuthRequest(String username, String password) {
        this.username = username;
        this.password = password;
        this.rememberMe = false;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public Boolean getRememberMe() {
        return rememberMe;
    }

    public void setRememberMe(Boolean rememberMe) {
        this.rememberMe = rememberMe;
    }
}