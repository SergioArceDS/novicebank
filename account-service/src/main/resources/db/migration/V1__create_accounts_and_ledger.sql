CREATE TABLE account (
    id            UUID           PRIMARY KEY,
    type          VARCHAR(10)    NOT NULL,
    number        VARCHAR(12),
    system_code   VARCHAR(30),
    owner_id      VARCHAR(255),
    currency      VARCHAR(3)     NOT NULL,
    status        VARCHAR(10)    NOT NULL,
    balance       NUMERIC(19, 4) NOT NULL DEFAULT 0,
    held_balance  NUMERIC(19, 4) NOT NULL DEFAULT 0,
    last_sequence BIGINT         NOT NULL DEFAULT 0,
    opened_at     TIMESTAMPTZ    NOT NULL,
    CONSTRAINT account_number_uk UNIQUE (number),
    CONSTRAINT account_system_code_uk UNIQUE (system_code),
    CONSTRAINT account_type_ck CHECK (type IN ('CUSTOMER', 'SYSTEM')),
    CONSTRAINT account_status_ck CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    CONSTRAINT account_identity_ck CHECK (
        (type = 'CUSTOMER' AND number IS NOT NULL AND owner_id IS NOT NULL AND system_code IS NULL)
        OR (type = 'SYSTEM' AND system_code IS NOT NULL AND number IS NULL AND owner_id IS NULL)),
    CONSTRAINT account_number_format_ck CHECK (number ~ '^[0-9]{12}$'),
    CONSTRAINT account_held_balance_ck CHECK (held_balance >= 0),
    CONSTRAINT account_available_balance_ck CHECK (type = 'SYSTEM' OR balance - held_balance >= 0),
    CONSTRAINT account_last_sequence_ck CHECK (last_sequence >= 0)
);

CREATE INDEX account_owner_idx ON account (owner_id, opened_at);

CREATE TABLE ledger_transaction (
    id          UUID         PRIMARY KEY,
    type        VARCHAR(30)  NOT NULL,
    description VARCHAR(140) NOT NULL,
    transfer_id UUID,
    posted_at   TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ledger_transaction_type_ck CHECK (type IN ('DEMO_DEPOSIT'))
);

CREATE UNIQUE INDEX ledger_transaction_transfer_uk ON ledger_transaction (transfer_id, type)
    WHERE transfer_id IS NOT NULL;

CREATE TABLE ledger_entry (
    id                          UUID           PRIMARY KEY,
    transaction_id              UUID           NOT NULL REFERENCES ledger_transaction (id),
    account_id                  UUID           NOT NULL REFERENCES account (id),
    type                        VARCHAR(30)    NOT NULL,
    direction                   VARCHAR(6)     NOT NULL,
    amount                      NUMERIC(19, 4) NOT NULL,
    currency                    VARCHAR(3)     NOT NULL,
    sequence                    BIGINT,
    balance_after               NUMERIC(19, 4),
    counterparty_account_number VARCHAR(12),
    posted_at                   TIMESTAMPTZ    NOT NULL,
    CONSTRAINT ledger_entry_account_sequence_uk UNIQUE (account_id, sequence),
    CONSTRAINT ledger_entry_type_ck CHECK (type IN ('DEMO_DEPOSIT')),
    CONSTRAINT ledger_entry_direction_ck CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ledger_entry_amount_ck CHECK (amount > 0),
    CONSTRAINT ledger_entry_sequence_ck CHECK ((sequence IS NULL) = (balance_after IS NULL))
);

CREATE INDEX ledger_entry_transaction_idx ON ledger_entry (transaction_id);
