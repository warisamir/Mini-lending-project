-- No loan exists yet, so payout_id can be NOT NULL without a default.
ALTER TABLE loan
    ADD COLUMN payout_id    UUID NOT NULL UNIQUE,
    ADD COLUMN disbursed_at TIMESTAMPTZ,
    DROP CONSTRAINT chk_loan_status,
    ADD CONSTRAINT chk_loan_status CHECK (status IN ('AWAITING_DISBURSEMENT', 'DISBURSEMENT_FAILED', 'ACTIVE', 'CLOSED')),
    ADD CONSTRAINT chk_loan_disbursed CHECK ((status IN ('ACTIVE', 'CLOSED')) = (disbursed_at IS NOT NULL));
GRANT UPDATE (status, version, payout_id, disbursed_at) ON loan TO b2b_lending_app;

ALTER TABLE ledger_entry
    DROP CONSTRAINT chk_ledger_entry_account,
    ADD CONSTRAINT chk_ledger_entry_account CHECK (account IN
        ('LOAN_PRINCIPAL', 'BANK', 'REFUND_PAYABLE', 'FEE_INCOME', 'TAX_PAYABLE', 'INTEREST_INCOME'));

CREATE TABLE outbox_event (
    id         BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    topic      VARCHAR(100) NOT NULL,
    event_key  VARCHAR(64)  NOT NULL,
    payload    TEXT         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    sent_at    TIMESTAMPTZ
);
CREATE INDEX idx_outbox_event_pending ON outbox_event (id) WHERE sent_at IS NULL;
GRANT UPDATE (sent_at) ON outbox_event TO b2b_lending_app;
