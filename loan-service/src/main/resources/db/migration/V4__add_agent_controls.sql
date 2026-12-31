-- Every table here is append-only for the app: history of what an AI agent was, how it scored, who released it and
-- what it did cannot be rewritten.

-- The fingerprint covers the prompt, model and output shape, so any change is a new version.
CREATE TABLE agent_version (
    id            BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    agent         VARCHAR(40) NOT NULL,
    version       VARCHAR(40) NOT NULL,
    model         VARCHAR(120) NOT NULL,
    fingerprint   CHAR(64)    NOT NULL,
    registered_at TIMESTAMPTZ NOT NULL,
    UNIQUE (agent, fingerprint)
);

CREATE TABLE agent_scorecard (
    id               BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    agent_version_id BIGINT      NOT NULL REFERENCES agent_version (id),
    test_set_hash    CHAR(64)    NOT NULL,
    passed           BOOLEAN     NOT NULL,
    pass_rates       TEXT        NOT NULL,
    failures         TEXT        NOT NULL,
    started_by       VARCHAR(255) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    UNIQUE (id, agent_version_id, passed)
);

-- The foreign key makes it impossible to approve a failed scorecard, or a scorecard of another version.
CREATE TABLE agent_approval (
    id               BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    agent_version_id BIGINT       NOT NULL,
    scorecard_id     BIGINT       NOT NULL UNIQUE,
    scorecard_passed BOOLEAN      NOT NULL DEFAULT TRUE CHECK (scorecard_passed),
    approved_by      VARCHAR(255) NOT NULL,
    approved_at      TIMESTAMPTZ  NOT NULL,
    FOREIGN KEY (scorecard_id, agent_version_id, scorecard_passed)
        REFERENCES agent_scorecard (id, agent_version_id, passed)
);

-- The newest row counts. No row means on.
CREATE TABLE agent_switch (
    id         BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    agent      VARCHAR(40)  NOT NULL,
    enabled    BOOLEAN      NOT NULL,
    reason     VARCHAR(500) NOT NULL,
    changed_by VARCHAR(255) NOT NULL,
    changed_at TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_agent_switch_agent ON agent_switch (agent, id DESC);

CREATE TABLE agent_run (
    id               BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    agent            VARCHAR(40) NOT NULL,
    agent_version_id BIGINT      NOT NULL REFERENCES agent_version (id),
    application_id   UUID        REFERENCES loan_application (id),
    purpose          VARCHAR(10) NOT NULL CHECK (purpose IN ('LIVE', 'EVAL')),
    outcome          VARCHAR(20) NOT NULL CHECK (outcome IN ('ACCEPTED', 'INVALID_OUTPUT', 'PROVIDER_ERROR')),
    input_hash       CHAR(64)    NOT NULL,
    output           TEXT,
    problems         TEXT        NOT NULL,
    tokens           INTEGER     NOT NULL CHECK (tokens >= 0),
    latency_ms       BIGINT      NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_agent_run_agent ON agent_run (agent, id DESC);
CREATE INDEX idx_agent_run_created ON agent_run (created_at);
CREATE INDEX idx_agent_run_application ON agent_run (application_id);
