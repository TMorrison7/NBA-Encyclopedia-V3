-- Accounts, roles and email verification.
-- Ids are UUIDv7 stored as BINARY(16): created in Java before the insert, time-ordered for index locality.
-- Times are UTC DATETIME(6).

CREATE TABLE user_account (
    id                BINARY(16)   NOT NULL,
    email             VARCHAR(320) NOT NULL,
    password_hash     VARCHAR(255) NOT NULL,
    date_of_birth     DATE         NOT NULL,
    email_verified_at DATETIME(6)  NULL,
    status            VARCHAR(32)  NOT NULL,   -- PENDING_VERIFICATION, ACTIVE, SUSPENDED, PENDING_DELETION, DELETED
    suspended_until   DATETIME(6)  NULL,
    version           BIGINT       NOT NULL,   -- optimistic locking (@Version)
    created_at        DATETIME(6)  NOT NULL,
    updated_at        DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_user_account_email UNIQUE (email)
);

CREATE TABLE user_role (
    user_id    BINARY(16)  NOT NULL,
    role       VARCHAR(32) NOT NULL,           -- READER, AUTHOR, ADMIN, SUPER_ADMIN
    granted_by BINARY(16)  NULL,               -- null when a saga or the system granted it
    granted_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, role),
    CONSTRAINT fk_user_role_user FOREIGN KEY (user_id) REFERENCES user_account (id) ON DELETE CASCADE
);

-- Only a SHA-256 hash of the token is stored, so a database leak cannot verify anyone's email.
CREATE TABLE email_verification_token (
    token_hash CHAR(64)    NOT NULL,
    user_id    BINARY(16)  NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    used_at    DATETIME(6) NULL,
    PRIMARY KEY (token_hash),
    INDEX idx_email_verification_token_user (user_id),
    CONSTRAINT fk_email_verification_token_user FOREIGN KEY (user_id) REFERENCES user_account (id) ON DELETE CASCADE
);
