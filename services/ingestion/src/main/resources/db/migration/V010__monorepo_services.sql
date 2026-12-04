-- The monorepo services of each tenant (plan 040). Each row names one folder of a repository as one service.
-- An admin replaces the whole list: the old rows get deleted_at, then the new rows are inserted.
CREATE TABLE monorepo_services (
    id           UUID        NOT NULL PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id    UUID        NOT NULL,
    repository   TEXT        NOT NULL,
    folder       TEXT        NOT NULL,
    service_name TEXT        NOT NULL,
    spec_path    TEXT,
    position     INT         NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at   TIMESTAMPTZ
);

CREATE INDEX idx_monorepo_services_tenant ON monorepo_services (tenant_id) WHERE deleted_at IS NULL;

ALTER TABLE monorepo_services ENABLE ROW LEVEL SECURITY;
ALTER TABLE monorepo_services FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON monorepo_services USING (
    tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid
    OR current_setting('app.rls_bypass', true) = 'on');

GRANT SELECT, INSERT, UPDATE, DELETE ON monorepo_services TO cartogra_app;
