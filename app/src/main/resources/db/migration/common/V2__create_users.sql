CREATE TABLE users (
    id BIGINT NOT NULL AUTO_INCREMENT,
    account_id VARCHAR(255) NOT NULL,
    password VARCHAR(255) NOT NULL,
    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT uk_users_account_id UNIQUE (account_id)
);
