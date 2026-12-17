-- A record is the stable identity ("LeBron James"); each edit is a new record_version.
-- The public page shows live_version_id. author_id is a plain id from identity-service:
-- no foreign key, because that table lives in another service's database.

CREATE TABLE record (
    id              BINARY(16)  NOT NULL,
    type            VARCHAR(16) NOT NULL,   -- PLAYER, TEAM, SEASON, GAME, COACH, EXECUTIVE, AWARD, PLAYOFFS
    author_id       BINARY(16)  NULL,       -- null when ORPHANED
    ownership       VARCHAR(16) NOT NULL,   -- OWNED, ORPHANED
    live_version_id BINARY(16)  NULL,       -- null until the first version is accepted
    lifecycle       VARCHAR(16) NOT NULL,   -- ACTIVE, DELETED
    resubmit_after  DATETIME(6) NULL,
    version         BIGINT      NOT NULL,   -- optimistic locking
    created_at      DATETIME(6) NOT NULL,
    updated_at      DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_record_author (author_id)
);

CREATE TABLE record_version (
    id                    BINARY(16)   NOT NULL,
    record_id             BINARY(16)   NOT NULL,
    number                INT          NOT NULL,   -- 1, 2, 3... per record
    title                 VARCHAR(200) NOT NULL,
    summary               VARCHAR(1000) NULL,
    body_json             JSON         NOT NULL,   -- type-specific content until the content model is designed
    status                VARCHAR(16)  NOT NULL,   -- DRAFT, PENDING, IN_REVIEW, ACCEPTED, UNACCEPTED, SUPERSEDED, WITHDRAWN
    keep_previous_visible BOOLEAN      NOT NULL DEFAULT TRUE,
    review_case_id        BINARY(16)   NULL,
    submitted_at          DATETIME(6)  NULL,
    decided_at            DATETIME(6)  NULL,
    created_at            DATETIME(6)  NOT NULL,
    updated_at            DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_record_version_number UNIQUE (record_id, number),
    CONSTRAINT fk_record_version_record FOREIGN KEY (record_id) REFERENCES record (id)
);
