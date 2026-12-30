-- No application exists yet, so the new columns can be NOT NULL without a default.
ALTER TABLE loan_application
    ADD COLUMN operating_since DATE          NOT NULL,
    ADD COLUMN annual_turnover NUMERIC(19,4) NOT NULL CONSTRAINT chk_loan_application_turnover CHECK (annual_turnover >= 0);
GRANT UPDATE (operating_since, annual_turnover) ON loan_application TO b2b_lending_app;

-- Append-only, like every table below except loan.
CREATE TABLE eligibility_check (
    id             BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    application_id UUID         NOT NULL REFERENCES loan_application (id),
    policy_version VARCHAR(40)  NOT NULL,
    eligible       BOOLEAN      NOT NULL,
    failed_rules   VARCHAR(500) NOT NULL,
    checked_at     TIMESTAMPTZ  NOT NULL,

    CONSTRAINT chk_eligibility_reasons CHECK (eligible = (failed_rules = ''))
);
CREATE INDEX idx_eligibility_check_application ON eligibility_check (application_id, id DESC);

-- The figures shown to the borrower. Stored, not recalculated, so a later policy change cannot alter them.
CREATE TABLE loan_offer (
    id               BIGINT        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    application_id   UUID          NOT NULL UNIQUE REFERENCES loan_application (id),
    policy_version   VARCHAR(40)   NOT NULL,
    principal        NUMERIC(19,4) NOT NULL CHECK (principal > 0),
    annual_rate      NUMERIC(7,4)  NOT NULL CHECK (annual_rate > 0),
    tenor_months     INTEGER       NOT NULL CHECK (tenor_months > 0),
    processing_fee   NUMERIC(19,4) NOT NULL CHECK (processing_fee >= 0),
    fee_tax          NUMERIC(19,4) NOT NULL CHECK (fee_tax >= 0),
    net_disbursed    NUMERIC(19,4) NOT NULL,
    instalment       NUMERIC(19,4) NOT NULL CHECK (instalment > 0),
    total_interest   NUMERIC(19,4) NOT NULL CHECK (total_interest >= 0),
    apr              NUMERIC(7,4)  NOT NULL,
    cooling_off_days INTEGER       NOT NULL CHECK (cooling_off_days >= 1),
    created_at       TIMESTAMPTZ   NOT NULL,
    expires_at       TIMESTAMPTZ   NOT NULL,

    CONSTRAINT chk_loan_offer_net CHECK (net_disbursed = principal - processing_fee - fee_tax AND net_disbursed > 0),
    CONSTRAINT chk_loan_offer_apr CHECK (apr >= annual_rate - 0.01)
);

CREATE TABLE loan (
    id             UUID         PRIMARY KEY,
    application_id UUID         NOT NULL UNIQUE REFERENCES loan_application (id),
    offer_id       BIGINT       NOT NULL UNIQUE REFERENCES loan_offer (id),
    borrower_id    VARCHAR(255) NOT NULL,
    status         VARCHAR(30)  NOT NULL,
    version        BIGINT       NOT NULL,
    accepted_at    TIMESTAMPTZ  NOT NULL,

    CONSTRAINT chk_loan_status CHECK (status IN ('AWAITING_DISBURSEMENT', 'ACTIVE', 'CLOSED', 'CANCELLED'))
);

CREATE TABLE ledger_transaction (
    id        BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    loan_id   UUID         NOT NULL REFERENCES loan (id),
    kind      VARCHAR(30)  NOT NULL,
    -- Identifies the real-world event, so the same event cannot be booked twice.
    reference VARCHAR(100) NOT NULL UNIQUE,
    booked_at TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_ledger_transaction_loan ON ledger_transaction (loan_id, id);

CREATE TABLE ledger_entry (
    id             BIGINT        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transaction_id BIGINT        NOT NULL REFERENCES ledger_transaction (id),
    account        VARCHAR(30)   NOT NULL,
    debit          NUMERIC(19,4) NOT NULL DEFAULT 0 CHECK (debit >= 0),
    credit         NUMERIC(19,4) NOT NULL DEFAULT 0 CHECK (credit >= 0),

    CONSTRAINT chk_ledger_entry_one_side CHECK ((debit = 0) <> (credit = 0)),
    CONSTRAINT chk_ledger_entry_account CHECK (account IN
        ('LOAN_PRINCIPAL', 'INTEREST_RECEIVABLE', 'BANK', 'FEE_INCOME', 'TAX_PAYABLE', 'INTEREST_INCOME'))
);
CREATE INDEX idx_ledger_entry_transaction ON ledger_entry (transaction_id);

-- Runs at commit, when all entries of a transaction are present. A transaction must balance and cannot be empty.
CREATE FUNCTION check_ledger_transaction_balances() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    checked_id BIGINT;
    debits     NUMERIC;
    credits    NUMERIC;
BEGIN
    IF TG_TABLE_NAME = 'ledger_entry' THEN
        checked_id := NEW.transaction_id;
    ELSE
        checked_id := NEW.id;
    END IF;
    SELECT coalesce(sum(debit), 0), coalesce(sum(credit), 0) INTO debits, credits
    FROM ledger_entry WHERE transaction_id = checked_id;
    IF debits <> credits OR debits = 0 THEN
        RAISE EXCEPTION 'ledger transaction % does not balance', checked_id USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER trg_ledger_transaction_balances AFTER INSERT ON ledger_transaction
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_ledger_transaction_balances();
CREATE CONSTRAINT TRIGGER trg_ledger_entry_balances AFTER INSERT ON ledger_entry
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_ledger_transaction_balances();
