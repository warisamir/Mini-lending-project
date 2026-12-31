-- Append-only for the app, like the run history that these reports are about.

CREATE TABLE governance_report (
    id               BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    period_start     TIMESTAMPTZ  NOT NULL,
    period_end       TIMESTAMPTZ  NOT NULL,
    runs             INTEGER      NOT NULL CHECK (runs >= 0),
    unread_answers   INTEGER      NOT NULL CHECK (unread_answers >= 0),
    started_by       VARCHAR(255) NOT NULL,
    CHECK (period_start < period_end)
);

CREATE TABLE governance_finding (
    id        BIGINT        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    report_id BIGINT        NOT NULL REFERENCES governance_report (id),
    kind      VARCHAR(40)   NOT NULL,
    agent     VARCHAR(40)   NOT NULL,
    detail    VARCHAR(1000) NOT NULL
);
CREATE INDEX idx_governance_finding_report ON governance_finding (report_id);
