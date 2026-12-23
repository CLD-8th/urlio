
package com.example.urlio.link;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(
        name = "short_links",
        indexes = @Index(
                name = "idx_short_links_status_expires",
                columnList = "status, expires_at"
        )
)
public class ShortLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 7)
    private String code;

    @Column(name = "original_url", nullable = false, length = 2048)
    private String originalUrl;

    @Column(name = "user_id")
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private LinkStatus status;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected ShortLink() {
    }

    public ShortLink(
            String code,
            String originalUrl,
            Instant createdAt,
            Instant expiresAt,
            Long userId
    ) {
        this(code, originalUrl, createdAt, expiresAt);
        this.userId = userId;
    }

    public ShortLink(
            String code,
            String originalUrl,
            Instant createdAt,
            Instant expiresAt
    ) {
        this.code = code;
        this.originalUrl = originalUrl;
        this.status = LinkStatus.ACTIVE;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getOriginalUrl() {
        return originalUrl;
    }

    public Long getUserId() {
        return userId;
    }

    public LinkStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void markExpired() {
        this.status = LinkStatus.EXPIRED;
    }

    public void markDeleted(Instant deletedAt) {
        this.status = LinkStatus.DELETED;
        this.deletedAt = deletedAt;
    }
}
