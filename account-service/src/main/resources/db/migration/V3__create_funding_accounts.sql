INSERT INTO account (id, type, system_code, currency, status, opened_at)
VALUES (gen_random_uuid(), 'SYSTEM', 'FUNDING_USD', 'USD', 'ACTIVE', now()),
       (gen_random_uuid(), 'SYSTEM', 'FUNDING_EUR', 'EUR', 'ACTIVE', now());
