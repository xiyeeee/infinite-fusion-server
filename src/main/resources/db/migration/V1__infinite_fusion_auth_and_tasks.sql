CREATE TABLE if_user (
    id BIGINT NOT NULL AUTO_INCREMENT,
    email VARCHAR(254) NOT NULL,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_email (email),
    UNIQUE KEY uk_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE if_generation_task (
    id BIGINT NOT NULL AUTO_INCREMENT,
    public_id CHAR(36) NOT NULL,
    user_id BIGINT NOT NULL,
    prompt VARCHAR(800) NOT NULL,
    concept_key VARCHAR(80) NOT NULL,
    concept_content_type VARCHAR(32) NOT NULL,
    model_key VARCHAR(80) NULL,
    model_size_bytes BIGINT NULL,
    status VARCHAR(16) NOT NULL,
    error_message VARCHAR(512) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_task_public_id (public_id),
    KEY idx_task_user_created (user_id, created_at),
    CONSTRAINT fk_task_user FOREIGN KEY (user_id) REFERENCES if_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
