CREATE TABLE short_links (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(7) NOT NULL,
    original_url VARCHAR(2048) NOT NULL,
    user_id BIGINT NULL,
    status VARCHAR(16) NOT NULL,
    expires_at TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL,
    deleted_at TIMESTAMP(6) NULL,
    CONSTRAINT pk_short_links PRIMARY KEY (id),
    CONSTRAINT uk_short_links_code UNIQUE (code),
    CONSTRAINT ck_short_links_status CHECK (status IN ('ACTIVE', 'DELETED', 'EXPIRED'))
);

CREATE INDEX idx_short_links_status_expires
    ON short_links (status, expires_at);
