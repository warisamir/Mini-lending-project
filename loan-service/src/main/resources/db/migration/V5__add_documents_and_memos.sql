-- All tables here are append-only for the app.

-- File and text are encrypted by the application, so a copy of the database does not reveal them.
CREATE TABLE loan_document (
    id             UUID         PRIMARY KEY,
    application_id UUID         NOT NULL REFERENCES loan_application (id),
    kind           VARCHAR(40)  NOT NULL,
    sha256         CHAR(64)     NOT NULL,
    size_bytes     INTEGER      NOT NULL CHECK (size_bytes > 0),
    page_count     INTEGER      NOT NULL CHECK (page_count > 0),
    has_text       BOOLEAN      NOT NULL,
    key_id         CHAR(8)      NOT NULL,
    content        BYTEA        NOT NULL,
    page_text      BYTEA        NOT NULL,
    uploaded_by    VARCHAR(255) NOT NULL,
    uploaded_at    TIMESTAMPTZ  NOT NULL,
    UNIQUE (application_id, sha256)
);

-- What the document agent found, after the checks. The newest row of a document counts.
CREATE TABLE document_reading (
    id           BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    document_id  UUID         NOT NULL REFERENCES loan_document (id),
    agent_run_id BIGINT       NOT NULL REFERENCES agent_run (id),
    fields       TEXT         NOT NULL,
    requested_by VARCHAR(255) NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_document_reading_document ON document_reading (document_id, id DESC);

-- A draft for the analyst, with the facts it was written from.
CREATE TABLE credit_memo (
    id             BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    application_id UUID         NOT NULL REFERENCES loan_application (id),
    agent_run_id   BIGINT       NOT NULL REFERENCES agent_run (id),
    facts          TEXT         NOT NULL,
    memo           TEXT         NOT NULL,
    requested_by   VARCHAR(255) NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_credit_memo_application ON credit_memo (application_id, id DESC);
