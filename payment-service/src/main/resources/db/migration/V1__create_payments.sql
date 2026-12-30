-- Whose loan it is, learned from the payout request. Repayments are accepted only from this person.
CREATE TABLE loan_account (
    loan_id     UUID         PRIMARY KEY,
    borrower_id VARCHAR(255) NOT NULL
);

CREATE TABLE payment (
    id              UUID          PRIMARY KEY,
    kind            VARCHAR(20)   NOT NULL,
    loan_id         UUID          NOT NULL REFERENCES loan_account (loan_id),
    borrower_id     VARCHAR(255)  NOT NULL,
    idempotency_key VARCHAR(64)   NOT NULL,
    amount          NUMERIC(19,4) NOT NULL CHECK (amount > 0),
    status          VARCHAR(20)   NOT NULL DEFAULT 'CREATED',
    failure_reason  VARCHAR(255),
    created_at      TIMESTAMPTZ   NOT NULL,
    updated_at      TIMESTAMPTZ   NOT NULL,

    CONSTRAINT chk_payment_kind CHECK (kind IN ('PAYOUT', 'REPAYMENT')),
    CONSTRAINT chk_payment_status CHECK (status IN ('CREATED', 'PROCESSING', 'PENDING', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT uq_payment_idempotency_key UNIQUE (kind, borrower_id, idempotency_key)
);
-- A loan is paid out once. Only a failed payout makes room for another.
CREATE UNIQUE INDEX uq_payment_one_payout ON payment (loan_id) WHERE kind = 'PAYOUT' AND status <> 'FAILED';
CREATE INDEX idx_payment_unfinished ON payment (updated_at) WHERE status IN ('CREATED', 'PROCESSING', 'PENDING');

-- The amount, the people and the loan can never change. Only the progress can.
GRANT UPDATE (status, failure_reason, updated_at) ON payment TO b2b_payment_app;

CREATE FUNCTION keep_final_payment_status() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'payment % is final', OLD.id USING ERRCODE = 'check_violation';
END $$;
CREATE TRIGGER trg_payment_final BEFORE UPDATE ON payment
    FOR EACH ROW WHEN (OLD.status IN ('SUCCEEDED', 'FAILED')) EXECUTE FUNCTION keep_final_payment_status();

CREATE TABLE outbox_event (
    id         BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    topic      VARCHAR(100) NOT NULL,
    event_key  VARCHAR(64)  NOT NULL,
    payload    TEXT         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    sent_at    TIMESTAMPTZ
);
CREATE INDEX idx_outbox_event_pending ON outbox_event (id) WHERE sent_at IS NULL;
GRANT UPDATE (sent_at) ON outbox_event TO b2b_payment_app;
