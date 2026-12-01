-- The last time a batch of spans came in for a tenant. One row for each tenant, updated by the throttled upsert
-- of the repository, so a busy tenant writes this row at most one time each minute.
CREATE TABLE span_intake_stats (
    tenant_id    UUID        PRIMARY KEY,
    last_span_at TIMESTAMPTZ NOT NULL,
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE span_intake_stats ENABLE ROW LEVEL SECURITY;
ALTER TABLE span_intake_stats FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON span_intake_stats USING (
    tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid
    OR current_setting('app.rls_bypass', true) = 'on');

GRANT SELECT, INSERT, UPDATE, DELETE ON span_intake_stats TO cartogra_app;
