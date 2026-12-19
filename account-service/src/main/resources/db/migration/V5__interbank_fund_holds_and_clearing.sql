INSERT INTO account (id, type, system_code, currency, status, opened_at)
VALUES (gen_random_uuid(), 'SYSTEM', 'CLEARING_USD', 'USD', 'ACTIVE', now()),
       (gen_random_uuid(), 'SYSTEM', 'CLEARING_EUR', 'EUR', 'ACTIVE', now());

ALTER TABLE ledger_transaction DROP CONSTRAINT ledger_transaction_type_ck;
ALTER TABLE ledger_transaction ADD CONSTRAINT ledger_transaction_type_ck
    CHECK (type IN ('DEMO_DEPOSIT', 'INTERNAL_TRANSFER', 'INTERBANK_TRANSFER'));

ALTER TABLE ledger_entry ALTER COLUMN counterparty_account_number TYPE VARCHAR(20);
ALTER TABLE ledger_entry ADD COLUMN counterparty_bank_code VARCHAR(8);
ALTER TABLE ledger_entry ADD CONSTRAINT ledger_entry_counterparty_ck CHECK (
    (counterparty_bank_code IS NULL
        AND (counterparty_account_number IS NULL OR counterparty_account_number ~ '^[0-9]{12}$'))
    OR (counterparty_bank_code ~ '^[A-Z]{6}[A-Z0-9]{2}$'
        AND counterparty_account_number ~ '^\*{2,16}[0-9]{4}$'));

CREATE TABLE fund_hold (
    id                    UUID           PRIMARY KEY,
    transfer_id           UUID           NOT NULL,
    account_id            UUID           NOT NULL REFERENCES account (id),
    amount                NUMERIC(19, 4) NOT NULL,
    currency              VARCHAR(3)     NOT NULL,
    status                VARCHAR(10)    NOT NULL,
    reserved_at           TIMESTAMPTZ    NOT NULL,
    resolved_at           TIMESTAMPTZ,
    ledger_transaction_id UUID           REFERENCES ledger_transaction (id),
    CONSTRAINT fund_hold_transfer_uk UNIQUE (transfer_id),
    CONSTRAINT fund_hold_status_ck CHECK (status IN ('ACTIVE', 'CAPTURED', 'RELEASED')),
    CONSTRAINT fund_hold_amount_ck CHECK (amount > 0),
    CONSTRAINT fund_hold_resolution_ck CHECK ((status = 'ACTIVE') = (resolved_at IS NULL)),
    CONSTRAINT fund_hold_capture_ck CHECK ((status = 'CAPTURED') = (ledger_transaction_id IS NOT NULL))
);

CREATE INDEX fund_hold_account_idx ON fund_hold (account_id) WHERE status = 'ACTIVE';
