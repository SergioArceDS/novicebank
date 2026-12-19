ALTER TABLE transfer
    ADD COLUMN destination_bank_code VARCHAR(8),
    ADD COLUMN status_changed_at     TIMESTAMPTZ;

UPDATE transfer SET status_changed_at = COALESCE(completed_at, created_at);

ALTER TABLE transfer
    DROP CONSTRAINT transfer_type_ck,
    DROP CONSTRAINT transfer_status_ck,
    DROP CONSTRAINT transfer_destination_masked_ck,
    DROP CONSTRAINT transfer_completed_at_ck,
    DROP CONSTRAINT transfer_rejection_reason_ck;

ALTER TABLE transfer
    ALTER COLUMN status_changed_at SET NOT NULL,
    ALTER COLUMN destination_account_number_masked TYPE VARCHAR(20);

ALTER TABLE transfer
    ADD CONSTRAINT transfer_type_ck CHECK (type IN ('INTERNAL', 'INTERBANK')),
    ADD CONSTRAINT transfer_status_ck CHECK (status IN ('PENDING', 'FUNDS_RESERVED', 'CAPTURING', 'RELEASING',
                                                       'CONFIRMATION_UNKNOWN', 'MANUAL_REVIEW', 'COMPLETED',
                                                       'REJECTED')),
    ADD CONSTRAINT transfer_internal_status_ck CHECK (type = 'INTERBANK'
                                                      OR status IN ('PENDING', 'COMPLETED', 'REJECTED')),
    ADD CONSTRAINT transfer_destination_ck CHECK (
        (type = 'INTERNAL'
            AND destination_bank_code IS NULL
            AND destination_account_number_masked ~ '^\*{8}[0-9]{4}$')
        OR (type = 'INTERBANK'
            AND destination_bank_code ~ '^[A-Z]{6}[A-Z0-9]{2}$'
            AND destination_bank_code <> 'NOVBNK01'
            AND destination_account_number_masked ~ '^\*{2,16}[0-9]{4}$')),
    ADD CONSTRAINT transfer_completed_at_ck CHECK ((status IN ('COMPLETED', 'REJECTED')) = (completed_at IS NOT NULL)),
    ADD CONSTRAINT transfer_rejection_reason_ck CHECK ((status IN ('RELEASING', 'REJECTED'))
                                                       = (rejection_reason IS NOT NULL));

DROP INDEX transfer_pending_created_idx;

CREATE INDEX transfer_in_progress_idx ON transfer (status, status_changed_at)
    WHERE status IN ('PENDING', 'FUNDS_RESERVED', 'CAPTURING', 'RELEASING');

CREATE TABLE payment_instruction (
    transfer_id                UUID        PRIMARY KEY REFERENCES transfer (id),
    beneficiary_account_number VARCHAR(20) NOT NULL,
    created_at                 TIMESTAMPTZ NOT NULL,
    CONSTRAINT payment_instruction_account_number_ck CHECK (beneficiary_account_number ~ '^[0-9]{6,20}$')
);
