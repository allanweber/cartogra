ALTER TABLE billing_plans
    ADD COLUMN otlp_requests_per_day BIGINT NOT NULL DEFAULT 100 CHECK (otlp_requests_per_day > 0),
    ADD COLUMN otlp_burst            INT    NOT NULL DEFAULT 10  CHECK (otlp_burst > 0);

UPDATE billing_plans SET otlp_requests_per_day = 100,     otlp_burst = 10  WHERE slug = 'free';
UPDATE billing_plans SET otlp_requests_per_day = 4320000, otlp_burst = 100 WHERE slug = 'business';
UPDATE billing_plans SET otlp_requests_per_day = 8640000, otlp_burst = 200 WHERE slug = 'enterprise';

ALTER TABLE billing_plans
    ALTER COLUMN otlp_requests_per_day DROP DEFAULT,
    ALTER COLUMN otlp_burst DROP DEFAULT;

ALTER TABLE tenants
    ADD COLUMN otlp_requests_per_day_override BIGINT CHECK (otlp_requests_per_day_override > 0),
    ADD COLUMN otlp_burst_override            INT    CHECK (otlp_burst_override > 0);
