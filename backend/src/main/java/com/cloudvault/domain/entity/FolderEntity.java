package com.cloudvault.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "folders")
public class FolderEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "storage_connection_id", nullable = false)
    private UUID storageConnectionId;

    @Column(name = "parent_folder_id")
    private UUID parentFolderId;

    @Column(name = "folder_name", nullable = false, length = 255)
    private String folderName;

    @Column(name = "prefix_path", nullable = false, length = 1024)
    private String prefixPath;

    @Column(name = "is_trashed", nullable = false)
    private boolean trashed;

    @Column(name = "trashed_at")
    private Instant trashedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getStorageConnectionId() { return storageConnectionId; }
    public void setStorageConnectionId(UUID storageConnectionId) { this.storageConnectionId = storageConnectionId; }
    public UUID getParentFolderId() { return parentFolderId; }
    public void setParentFolderId(UUID parentFolderId) { this.parentFolderId = parentFolderId; }
    public String getFolderName() { return folderName; }
    public void setFolderName(String folderName) { this.folderName = folderName; }
    public String getPrefixPath() { return prefixPath; }
    public void setPrefixPath(String prefixPath) { this.prefixPath = prefixPath; }
    public boolean isTrashed() { return trashed; }
    public void setTrashed(boolean trashed) { this.trashed = trashed; }
    public Instant getTrashedAt() { return trashedAt; }
    public void setTrashedAt(Instant trashedAt) { this.trashedAt = trashedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
