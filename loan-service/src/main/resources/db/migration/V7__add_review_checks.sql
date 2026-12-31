-- Both tables are append-only for the app.

-- Keyed hashes that show when the same file, transactions or PAN turn up in applications of different people.
CREATE TABLE document_fingerprint (
    document_id UUID        NOT NULL REFERENCES loan_document (id),
    kind        VARCHAR(20) NOT NULL,
    value       CHAR(64)    NOT NULL,
    PRIMARY KEY (document_id, kind, value)
);
CREATE INDEX idx_document_fingerprint_value ON document_fingerprint (value, kind);

-- What code found about a business, its cash flow and its documents. The newest row of an application counts.
CREATE TABLE review_check (
    id             BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    application_id UUID         NOT NULL REFERENCES loan_application (id),
    findings       TEXT         NOT NULL,
    -- The words of the cash flow agent, or the reason why there are none.
    agent_run_id   BIGINT       REFERENCES agent_run (id),
    analysis       TEXT,
    no_analysis    VARCHAR(500),
    requested_by   VARCHAR(255) NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL,
    CHECK ((analysis IS NULL) = (agent_run_id IS NULL) AND (analysis IS NULL) = (no_analysis IS NOT NULL))
);
CREATE INDEX idx_review_check_application ON review_check (application_id, id DESC);
