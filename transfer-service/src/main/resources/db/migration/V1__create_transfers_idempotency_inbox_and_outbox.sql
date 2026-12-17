CREATE TABLE transfer (
    id                                UUID           PRIMARY KEY,
    type                              VARCHAR(20)    NOT NULL,
    status                            VARCHAR(30)    NOT NULL,
    initiator_id                      VARCHAR(255)   NOT NULL,
    source_account_id                 UUID           NOT NULL,
    destination_account_number_masked VARCHAR(12)    NOT NULL,
    amount                            NUMERIC(19, 2) NOT NULL,
    currency                          VARCHAR(3)     NOT NULL,
    description                       VARCHAR(140),
    rejection_reason                  VARCHAR(60),
    created_at                        TIMESTAMPTZ    NOT NULL,
    completed_at                      TIMESTAMPTZ,
    CONSTRAINT transfer_type_ck CHECK (type IN ('INTERNAL')),
    CONSTRAINT transfer_status_ck CHECK (status IN ('PENDING', 'COMPLETED', 'REJECTED')),
    CONSTRAINT transfer_amount_ck CHECK (amount > 0),
    CONSTRAINT transfer_destination_masked_ck CHECK (destination_account_number_masked ~ '^\*{8}[0-9]{4}$'),
    CONSTRAINT transfer_completed_at_ck CHECK ((status = 'PENDING') = (completed_at IS NULL)),
    CONSTRAINT transfer_rejection_reason_ck CHECK ((status = 'REJECTED') = (rejection_reason IS NOT NULL))
);

CREATE INDEX transfer_initiator_created_idx ON transfer (initiator_id, created_at DESC, id DESC);
CREATE INDEX transfer_pending_created_idx ON transfer (created_at) WHERE status = 'PENDING';

CREATE TABLE idempotency_record (
    owner_id        VARCHAR(255) NOT NULL,
    operation       VARCHAR(50)  NOT NULL,
    idempotency_key UUID         NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    result          JSONB,
    created_at      TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (owner_id, operation, idempotency_key)
);

CREATE INDEX idempotency_record_created_at_idx ON idempotency_record (created_at);

CREATE TABLE inbox_message (
    message_id  UUID        PRIMARY KEY,
    type        VARCHAR(60) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX inbox_message_received_at_idx ON inbox_message (received_at);

CREATE TABLE outbox_message (
    id           UUID         PRIMARY KEY,
    topic        VARCHAR(120) NOT NULL,
    message_key  VARCHAR(120) NOT NULL,
    type         VARCHAR(60)  NOT NULL,
    payload      JSONB        NOT NULL,
    traceparent  VARCHAR(55),
    created_at   TIMESTAMPTZ  NOT NULL,
    published_at TIMESTAMPTZ
);

CREATE INDEX outbox_message_pending_idx ON outbox_message (created_at) WHERE published_at IS NULL;
CREATE INDEX outbox_message_published_at_idx ON outbox_message (published_at) WHERE published_at IS NOT NULL;
