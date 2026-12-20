CREATE TABLE inbox_message (
    message_id  UUID        PRIMARY KEY,
    type        VARCHAR(60) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX inbox_message_received_at_idx ON inbox_message (received_at);

CREATE TABLE notice (
    id                         UUID           PRIMARY KEY,
    message_id                 UUID           NOT NULL,
    transfer_id                UUID           NOT NULL,
    type                       VARCHAR(30)    NOT NULL,
    recipient_id               VARCHAR(255)   NOT NULL,
    status                     VARCHAR(10)    NOT NULL,
    transfer_type              VARCHAR(10)    NOT NULL,
    amount                     NUMERIC(19, 2) NOT NULL,
    currency                   CHAR(3)        NOT NULL,
    destination_account_masked VARCHAR(20)    NOT NULL,
    destination_bank_code      CHAR(8),
    rejection_reason           VARCHAR(60),
    occurred_at                TIMESTAMPTZ    NOT NULL,
    attempts                   INTEGER        NOT NULL,
    next_attempt_at            TIMESTAMPTZ    NOT NULL,
    created_at                 TIMESTAMPTZ    NOT NULL,
    finished_at                TIMESTAMPTZ,
    CONSTRAINT notice_type_ck CHECK (type IN ('TRANSFER_SENT', 'TRANSFER_RECEIVED', 'TRANSFER_REJECTED',
                                              'TRANSFER_UNDER_REVIEW')),
    CONSTRAINT notice_status_ck CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'SKIPPED')),
    CONSTRAINT notice_transfer_type_ck CHECK (transfer_type IN ('INTERNAL', 'INTERBANK')),
    CONSTRAINT notice_amount_ck CHECK (amount > 0),
    CONSTRAINT notice_attempts_ck CHECK (attempts >= 0),
    CONSTRAINT notice_bank_code_ck CHECK ((transfer_type = 'INTERBANK') = (destination_bank_code IS NOT NULL)),
    CONSTRAINT notice_reason_ck CHECK ((type = 'TRANSFER_REJECTED') = (rejection_reason IS NOT NULL)),
    CONSTRAINT notice_finished_ck CHECK ((status = 'PENDING') = (finished_at IS NULL)),
    CONSTRAINT notice_transfer_recipient_type_uk UNIQUE (transfer_id, recipient_id, type)
);

CREATE INDEX notice_pending_idx ON notice (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX notice_finished_at_idx ON notice (finished_at) WHERE status <> 'PENDING';
