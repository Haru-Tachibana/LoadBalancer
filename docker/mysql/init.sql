-- MySQL initialization script for cloud storage system
-- Production-ready schema with proper indexes and constraints

-- Create database (if not exists)
CREATE DATABASE IF NOT EXISTS cloudstorage;
USE cloudstorage;

-- Create clouduser with access from any host (Docker network)
-- Note: MYSQL_USER env var creates user@localhost, but we need user@% for Docker network
CREATE USER IF NOT EXISTS 'clouduser'@'%' IDENTIFIED BY 'cloudpass';
GRANT ALL PRIVILEGES ON cloudstorage.* TO 'clouduser'@'%';
FLUSH PRIVILEGES;

-- Users table
CREATE TABLE IF NOT EXISTS users (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(255) UNIQUE NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    email VARCHAR(255),
    created_at BIGINT NOT NULL,
    INDEX idx_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- File metadata table
CREATE TABLE IF NOT EXISTS file_metadata (
    file_id VARCHAR(255) PRIMARY KEY,
    filename VARCHAR(255) NOT NULL,
    owner_id BIGINT NOT NULL,
    size BIGINT NOT NULL,
    chunk_count INT NOT NULL,
    checksum BIGINT,
    uploaded_at BIGINT NOT NULL,
    modified_at BIGINT NOT NULL,
    mime_type VARCHAR(100),
    encryption_key TEXT,
    FOREIGN KEY (owner_id) REFERENCES users(id),
    INDEX idx_owner_id (owner_id),
    INDEX idx_filename (filename)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Chunk metadata table
-- Note: Foreign key constraint removed to allow chunks to be uploaded before file metadata is created
CREATE TABLE IF NOT EXISTS chunk_metadata (
    chunk_id VARCHAR(255) PRIMARY KEY,
    file_id VARCHAR(255) NOT NULL,
    sequence_number INT NOT NULL,
    size INT NOT NULL,
    checksum BIGINT,
    server_id VARCHAR(255) NOT NULL,
    created_at BIGINT NOT NULL,
    file_path VARCHAR(500) NOT NULL,
    INDEX idx_file_id (file_id),
    INDEX idx_server_id (server_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Sessions table (for future session management)
CREATE TABLE IF NOT EXISTS sessions (
    session_id VARCHAR(255) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token VARCHAR(512) NOT NULL,
    created_at BIGINT NOT NULL,
    expires_at BIGINT NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id),
    INDEX idx_user_id (user_id),
    INDEX idx_token (token)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Encryption keys table
CREATE TABLE IF NOT EXISTS encryption_keys (
    file_id VARCHAR(255) PRIMARY KEY,
    key_data TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX idx_file_id (file_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Storage quota table
CREATE TABLE IF NOT EXISTS user_quotas (
    user_id BIGINT PRIMARY KEY,
    quota_bytes BIGINT NOT NULL DEFAULT 10737418240,
    usage_bytes BIGINT NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id),
    INDEX idx_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- File permissions table (ACL)
CREATE TABLE IF NOT EXISTS file_permissions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    file_id VARCHAR(255) NOT NULL,
    user_id BIGINT NOT NULL,
    permission_type VARCHAR(50) NOT NULL,
    granted_by BIGINT,
    granted_at BIGINT NOT NULL,
    FOREIGN KEY (file_id) REFERENCES file_metadata(file_id),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (granted_by) REFERENCES users(id),
    UNIQUE KEY unique_file_user_permission (file_id, user_id, permission_type),
    INDEX idx_file_id (file_id),
    INDEX idx_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- System events logging table (for auditing and debugging)
CREATE TABLE IF NOT EXISTS system_logs (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    log_level VARCHAR(10) NOT NULL,
    logger_name VARCHAR(255) NOT NULL,
    message TEXT NOT NULL,
    thread_name VARCHAR(255),
    timestamp BIGINT NOT NULL,
    exception_stack TEXT,
    user_id BIGINT,
    action_type VARCHAR(100),
    resource_id VARCHAR(255),
    INDEX idx_log_level (log_level),
    INDEX idx_timestamp (timestamp),
    INDEX idx_user_id (user_id),
    INDEX idx_action_type (action_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Password requests table (for password reset requests)
CREATE TABLE IF NOT EXISTS password_requests (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(255) NOT NULL,
    requested_at BIGINT NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'pending',
    temp_password VARCHAR(255),
    temp_password_sent_at BIGINT,
    resolved_at BIGINT,
    resolved_by BIGINT,
    INDEX idx_username (username),
    INDEX idx_status (status),
    INDEX idx_requested_at (requested_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Container tracking table (for load balancer to track running containers)
CREATE TABLE IF NOT EXISTS container_status (
    container_name VARCHAR(255) PRIMARY KEY,
    container_type VARCHAR(50) NOT NULL, -- 'file-server', 'aggregator', 'host-manager'
    status VARCHAR(50) NOT NULL, -- 'running', 'stopped', 'starting', 'stopping'
    started_at BIGINT,
    stopped_at BIGINT,
    last_health_check BIGINT,
    health_status VARCHAR(50), -- 'healthy', 'unhealthy', 'unknown'
    endpoint_url VARCHAR(500),
    task_count INT DEFAULT 0, -- Number of active tasks using this container
    INDEX idx_container_type (container_type),
    INDEX idx_status (status),
    INDEX idx_health_status (health_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Future table additions:
-- - file_versions (versioning)
-- Note: login_history is handled by client SQLite database
