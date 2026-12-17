-- One engine for every admin vote (design 11.0). Only record cases are wired up so far;
-- the other case types reuse these tables when their services are built.

-- The rules per case type. Copied onto each case when it opens, so changing a rule
-- never changes a case that is already running.
CREATE TABLE review_policy (
    case_type          VARCHAR(32) NOT NULL,
    required_votes     INT         NOT NULL,
    review_window      VARCHAR(32) NOT NULL,   -- ISO-8601 duration, e.g. P7D
    in_review_capacity INT         NOT NULL,   -- how many cases of this type are IN_REVIEW at once
    PRIMARY KEY (case_type)
);

-- DECIDED: 5 approvals within 1 week. PROPOSAL: 20 in review at once (open question 7).
INSERT INTO review_policy VALUES ('RECORD_NEW',  5, 'P7D', 20);
INSERT INTO review_policy VALUES ('RECORD_EDIT', 5, 'P7D', 20);

CREATE TABLE review_case (
    id                BINARY(16)   NOT NULL,
    case_type         VARCHAR(32)  NOT NULL,
    subject_id        BINARY(16)   NOT NULL,   -- e.g. the recordId; also the Kafka key of every event about it
    subject_owner_id  BINARY(16)   NULL,       -- e.g. the record's author
    state             VARCHAR(16)  NOT NULL,   -- PENDING, IN_REVIEW, SUCCEEDED, TIMED_OUT, OVERRIDDEN, CANCELLED
    outcome           VARCHAR(16)  NULL,       -- ACCEPTED, UNACCEPTED (more for other case types)
    required_votes    INT          NOT NULL,
    review_window     VARCHAR(32)  NOT NULL,
    approvals         INT          NOT NULL DEFAULT 0,
    queued_at         DATETIME(6)  NOT NULL,
    review_started_at DATETIME(6)  NULL,
    deadline_at       DATETIME(6)  NULL,
    decided_at        DATETIME(6)  NULL,
    decided_by        VARCHAR(16)  NULL,       -- QUORUM, TIMEOUT, OVERRIDE
    override_by       BINARY(16)   NULL,
    override_reason   VARCHAR(1000) NULL,
    payload_json      JSON         NOT NULL,   -- case-specific context, e.g. versionId and title
    version           BIGINT       NOT NULL,   -- optimistic locking: every vote bumps it
    PRIMARY KEY (id),
    INDEX idx_case_queue (case_type, state, queued_at),
    INDEX idx_case_deadline (state, deadline_at)
);

CREATE TABLE review_vote (
    id              BINARY(16)    NOT NULL,
    case_id         BINARY(16)    NOT NULL,
    admin_id        BINARY(16)    NOT NULL,
    choice          VARCHAR(16)   NOT NULL,   -- APPROVE (records are approve-only: open question 8)
    comment         VARCHAR(1000) NULL,
    idempotency_key VARCHAR(64)   NULL,
    cast_at         DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_review_vote_admin UNIQUE (case_id, admin_id),   -- one vote per admin per case
    CONSTRAINT fk_review_vote_case FOREIGN KEY (case_id) REFERENCES review_case (id)
);

-- Who may vote, kept up to date from RoleGranted / RoleRevoked (ADMIN).
CREATE TABLE admin_member (
    admin_id   BINARY(16)  NOT NULL,
    active     BOOLEAN     NOT NULL,
    since      DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (admin_id)
);
