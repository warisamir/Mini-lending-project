-- Both tables are append-only for the app.

-- One account for each party of a paid-out loan. The three ids of a loan share their number.
CREATE SEQUENCE loan_account_number;
CREATE TABLE loan_account (
    id         VARCHAR(20) PRIMARY KEY,
    loan_id    UUID        NOT NULL REFERENCES loan (id),
    holder     VARCHAR(20) NOT NULL CHECK (holder IN ('BORROWER', 'LENDER', 'ORIGINATOR')),
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (loan_id, holder)
);

-- What the borrower pays, and what the lender and the originator receive, on each due date.
CREATE TABLE repayment_schedule (
    account_id VARCHAR(20)   NOT NULL REFERENCES loan_account (id),
    number     INTEGER       NOT NULL CHECK (number > 0),
    due_on     DATE          NOT NULL,
    principal  NUMERIC(19,4) NOT NULL CHECK (principal >= 0),
    interest   NUMERIC(19,4) NOT NULL CHECK (interest >= 0),
    PRIMARY KEY (account_id, number)
);

-- Loans paid out before this version get their accounts through the same event.
INSERT INTO outbox_event (topic, event_key, payload, created_at)
SELECT 'lending.loan-disbursed', id::text, json_build_object('loanId', id)::text, now()
FROM loan WHERE disbursed_at IS NOT NULL ORDER BY disbursed_at;
