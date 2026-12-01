package com.xiye.infinitefusion.generation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "if_generation_task")
public class GenerationTaskEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, length = 36)
    private String publicId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 800)
    private String prompt;

    @Column(name = "concept_key", nullable = false, length = 80)
    private String conceptKey;

    @Column(name = "concept_content_type", nullable = false, length = 32)
    private String conceptContentType;

    @Column(name = "model_key", length = 80)
    private String modelKey;

    @Column(name = "model_size_bytes")
    private Long modelSizeBytes;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "error_message", length = 512)
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getPublicId() {
        return publicId;
    }

    public void setPublicId(String publicId) {
        this.publicId = publicId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getPrompt() {
        return prompt;
    }

    public void setPrompt(String prompt) {
        this.prompt = prompt;
    }

    public String getConceptKey() {
        return conceptKey;
    }

    public void setConceptKey(String conceptKey) {
        this.conceptKey = conceptKey;
    }

    public String getConceptContentType() {
        return conceptContentType;
    }

    public void setConceptContentType(String conceptContentType) {
        this.conceptContentType = conceptContentType;
    }

    public String getModelKey() {
        return modelKey;
    }

    public void setModelKey(String modelKey) {
        this.modelKey = modelKey;
    }

    public Long getModelSizeBytes() {
        return modelSizeBytes;
    }

    public void setModelSizeBytes(Long modelSizeBytes) {
        this.modelSizeBytes = modelSizeBytes;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
