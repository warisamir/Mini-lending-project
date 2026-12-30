-- Default privileges (infra/postgres/bootstrap.sql) give b2b_lending_app SELECT and INSERT on new tables.
-- Only loan_application gets UPDATE, and only on the columns that may change. Nothing gets DELETE.

REVOKE ALL ON flyway_schema_history FROM b2b_lending_app;

CREATE TABLE loan_application (
    id               UUID          PRIMARY KEY,
    applicant_id     VARCHAR(255)  NOT NULL,
    business_name    VARCHAR(200)  NOT NULL,
    business_type    VARCHAR(30)   NOT NULL,
    requested_amount NUMERIC(19,4) NOT NULL,
    currency         CHAR(3)       NOT NULL DEFAULT 'INR',
    tenor_months     INTEGER       NOT NULL,
    purpose          VARCHAR(500)  NOT NULL,
    status           VARCHAR(30)   NOT NULL,
    version          BIGINT        NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL,
    updated_at       TIMESTAMPTZ   NOT NULL,

    CONSTRAINT chk_loan_application_type CHECK (business_type IN
        ('SOLE_PROPRIETORSHIP', 'PARTNERSHIP', 'LLP', 'PRIVATE_LIMITED', 'PUBLIC_LIMITED')),
    CONSTRAINT chk_loan_application_amount CHECK (requested_amount > 0),
    CONSTRAINT chk_loan_application_currency CHECK (currency = 'INR'),
    CONSTRAINT chk_loan_application_tenor CHECK (tenor_months BETWEEN 1 AND 60),
    CONSTRAINT chk_loan_application_status CHECK (status IN
        ('DRAFT', 'SUBMITTED', 'IN_REVIEW', 'DECISION_PROPOSED', 'APPROVED', 'REJECTED', 'WITHDRAWN'))
);
CREATE INDEX idx_loan_application_applicant ON loan_application (applicant_id, created_at DESC);
CREATE INDEX idx_loan_application_status ON loan_application (status, created_at DESC);

GRANT UPDATE (business_name, business_type, requested_amount, tenor_months, purpose, status, version, updated_at)
    ON loan_application TO b2b_lending_app;

-- Append-only. The newest row for a purpose is the current state.
CREATE TABLE consent_event (
    id             BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    application_id UUID         NOT NULL REFERENCES loan_application (id),
    subject_id     VARCHAR(255) NOT NULL,
    purpose        VARCHAR(40)  NOT NULL,
    action         VARCHAR(10)  NOT NULL,
    notice_version VARCHAR(40)  NOT NULL,
    recorded_at    TIMESTAMPTZ  NOT NULL,

    CONSTRAINT chk_consent_purpose CHECK (purpose IN
        ('APPLICATION_PROCESSING', 'CREDIT_BUREAU_CHECK', 'AI_DOCUMENT_ANALYSIS')),
    CONSTRAINT chk_consent_action CHECK (action IN ('GRANTED', 'REVOKED'))
);
CREATE INDEX idx_consent_event_application ON consent_event (application_id, purpose, id DESC);

-- Append-only.
CREATE TABLE decision_proposal (
    id             BIGINT        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    application_id UUID          NOT NULL REFERENCES loan_application (id),
    outcome        VARCHAR(10)   NOT NULL,
    reason         VARCHAR(2000) NOT NULL,
    proposed_by    VARCHAR(255)  NOT NULL,
    proposed_at    TIMESTAMPTZ   NOT NULL,

    CONSTRAINT chk_decision_proposal_outcome CHECK (outcome IN ('APPROVE', 'REJECT')),
    CONSTRAINT uq_decision_proposal_maker UNIQUE (id, application_id, proposed_by)
);
CREATE INDEX idx_decision_proposal_application ON decision_proposal (application_id, id DESC);

-- Append-only. The foreign key copies the real proposer into this row, so the CHECK enforces that the person who
-- proposed a decision cannot review it, whatever the application code does.
CREATE TABLE decision_review (
    id             BIGINT        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    proposal_id    BIGINT        NOT NULL,
    application_id UUID          NOT NULL,
    proposed_by    VARCHAR(255)  NOT NULL,
    verdict        VARCHAR(10)   NOT NULL,
    reason         VARCHAR(2000) NOT NULL,
    reviewed_by    VARCHAR(255)  NOT NULL,
    reviewed_at    TIMESTAMPTZ   NOT NULL,

    CONSTRAINT fk_decision_review_proposal FOREIGN KEY (proposal_id, application_id, proposed_by)
        REFERENCES decision_proposal (id, application_id, proposed_by),
    CONSTRAINT uq_decision_review_proposal UNIQUE (proposal_id),
    CONSTRAINT chk_decision_review_verdict CHECK (verdict IN ('CONFIRM', 'RETURN')),
    CONSTRAINT chk_decision_review_two_people CHECK (reviewed_by <> proposed_by)
);

-- Append-only.
CREATE TABLE audit_event (
    id             BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    application_id UUID         NOT NULL REFERENCES loan_application (id),
    actor_id       VARCHAR(255) NOT NULL,
    action         VARCHAR(40)  NOT NULL,
    from_status    VARCHAR(30),
    to_status      VARCHAR(30)  NOT NULL,
    correlation_id VARCHAR(64)  NOT NULL,
    occurred_at    TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_audit_event_application ON audit_event (application_id, id);
