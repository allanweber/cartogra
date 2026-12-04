-- Guest demo of cartogra.dev (plan 040, BR-11 to BR-15): the static "Acme Fintech" data, written directly into the
-- schemas registry, topology, and contract. Generated one time from the old seed-data.json; edit this file by hand now.
--
-- Run it as the database owner (the superuser of the postgres pod), because the tables force row-level security:
--   psql -v ON_ERROR_STOP=1 -f infra/k8s/guest-demo.sql
-- The workflow .github/workflows/guest-demo.yml runs it each day (BR-16). The whole commands are in
-- docs/runbooks/deployment.md.
--
-- It is idempotent (BR-14). A second run adds no row. It only sets last_seen_at of the observed edges and of the
-- unresolved stripe-gateway to now, so that the drift sweep (missing-after P7D) shows only the planned drift case:
-- MISSING loyalty-service -> fx-service (BR-13). The declared edges get a created_at 30 days in the past.
-- It writes only rows of the guest tenant. No user is created: guests read the tenant with a guest token.
\set ON_ERROR_STOP on

BEGIN;

-- Stop when the tenant has services that this file did not write, for example the old Acme tenant from discovery.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM registry.services
                WHERE tenant_id = 'a0000000-0000-4000-8000-00000000ac3e' AND deleted_at IS NULL
                  AND id NOT IN ('4211838f-9c3d-52b0-aa63-587c340797e5', '62c099f8-c969-5a32-bfea-9cab1f1f4012', '71ccd847-eeba-550b-85a2-e882e40bedf0', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'c72fdde4-7584-5a38-87d8-8278380baa8a', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', '1f294556-933f-5c9e-a082-cb323883d4ed', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', '029cc39a-7259-514b-85ff-8e445319068e', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'ef59f551-f568-5963-89c9-ee512d0ff73b', 'd4727faa-7fb4-5caa-9fbb-94a9d152dcce', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', 'b396f198-0a23-56c8-b6f2-8511e096d8f1')) THEN
        RAISE EXCEPTION 'guest-demo: the guest tenant has other services. Delete the old rows of the tenant first.';
    END IF;
END $$;

-- The tenant (GUEST_TENANT_ID of the gateway). Public sandbox, so guests can read it (ADR-0019).
INSERT INTO registry.tenants (id, tenant_id, name, slug, plan_id, public_sandbox, created_at, updated_at)
VALUES ('a0000000-0000-4000-8000-00000000ac3e', 'a0000000-0000-4000-8000-00000000ac3e', 'Acme Fintech', 'acme-fintech-a0000000',
        (SELECT id FROM registry.billing_plans WHERE slug = 'business'), true, now(), now())
ON CONFLICT DO NOTHING;

INSERT INTO registry.teams (id, tenant_id, name) VALUES
  ('007c7860-7e69-50af-b959-80feaef52db8', 'a0000000-0000-4000-8000-00000000ac3e', 'Payments'),
  ('8887b841-5acc-5721-8f69-e90e283aa66d', 'a0000000-0000-4000-8000-00000000ac3e', 'Ledger'),
  ('f7e9f834-5162-58b5-ab60-8799d3b15f0a', 'a0000000-0000-4000-8000-00000000ac3e', 'Risk'),
  ('8cb6bf45-ef58-56cc-b2b7-c5a4a9f1b179', 'a0000000-0000-4000-8000-00000000ac3e', 'Platform'),
  ('0bc068d9-d5fe-5b64-b4e7-709440c13729', 'a0000000-0000-4000-8000-00000000ac3e', 'Growth')
ON CONFLICT DO NOTHING;

INSERT INTO registry.services (id, tenant_id, name, description, team_id, tier, health_status) VALUES
  ('4211838f-9c3d-52b0-aa63-587c340797e5', 'a0000000-0000-4000-8000-00000000ac3e', 'api-gateway', 'Public edge: routes customer and partner traffic', '8cb6bf45-ef58-56cc-b2b7-c5a4a9f1b179', 'CRITICAL', 'unknown'),
  ('62c099f8-c969-5a32-bfea-9cab1f1f4012', 'a0000000-0000-4000-8000-00000000ac3e', 'auth-service', 'Authentication and session tokens', '8cb6bf45-ef58-56cc-b2b7-c5a4a9f1b179', 'CRITICAL', 'unknown'),
  ('71ccd847-eeba-550b-85a2-e882e40bedf0', 'a0000000-0000-4000-8000-00000000ac3e', 'notification-service', 'Email, SMS and push delivery', '8cb6bf45-ef58-56cc-b2b7-c5a4a9f1b179', 'STANDARD', 'unknown'),
  ('05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'a0000000-0000-4000-8000-00000000ac3e', 'user-service', 'Customer profiles', '0bc068d9-d5fe-5b64-b4e7-709440c13729', 'STANDARD', 'unknown'),
  ('8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'a0000000-0000-4000-8000-00000000ac3e', 'onboarding-service', 'New customer onboarding flow', '0bc068d9-d5fe-5b64-b4e7-709440c13729', 'STANDARD', 'unknown'),
  ('d4473070-93cf-5b54-b91a-62afde6e6e89', 'a0000000-0000-4000-8000-00000000ac3e', 'loyalty-service', 'Points and rewards balances', '0bc068d9-d5fe-5b64-b4e7-709440c13729', 'EXPERIMENTAL', 'unknown'),
  ('d87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'a0000000-0000-4000-8000-00000000ac3e', 'payments-service', 'Payment orchestration', '007c7860-7e69-50af-b959-80feaef52db8', 'CRITICAL', 'unknown'),
  ('7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', 'a0000000-0000-4000-8000-00000000ac3e', 'card-service', 'Card issuing and authorisation', '007c7860-7e69-50af-b959-80feaef52db8', 'CRITICAL', 'unknown'),
  ('bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'a0000000-0000-4000-8000-00000000ac3e', 'transfer-service', 'Domestic and international transfers', '007c7860-7e69-50af-b959-80feaef52db8', 'CRITICAL', 'unknown'),
  ('c72fdde4-7584-5a38-87d8-8278380baa8a', 'a0000000-0000-4000-8000-00000000ac3e', 'billing-service', 'Invoicing and fees', '007c7860-7e69-50af-b959-80feaef52db8', 'STANDARD', 'unknown'),
  ('5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'a0000000-0000-4000-8000-00000000ac3e', 'ledger-service', 'Double-entry ledger, system of record for balances', '8887b841-5acc-5721-8f69-e90e283aa66d', 'CRITICAL', 'unknown'),
  ('9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', 'a0000000-0000-4000-8000-00000000ac3e', 'reporting-service', 'Regulatory and management reporting', '8887b841-5acc-5721-8f69-e90e283aa66d', 'STANDARD', 'unknown'),
  ('1f294556-933f-5c9e-a082-cb323883d4ed', 'a0000000-0000-4000-8000-00000000ac3e', 'fx-service', 'Foreign exchange rates and conversion', '8887b841-5acc-5721-8f69-e90e283aa66d', 'STANDARD', 'unknown'),
  ('f7da6a6f-f0a3-5c87-9549-398118df0a04', 'a0000000-0000-4000-8000-00000000ac3e', 'statements-service', 'Customer statements', '8887b841-5acc-5721-8f69-e90e283aa66d', 'STANDARD', 'unknown'),
  ('3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'a0000000-0000-4000-8000-00000000ac3e', 'fraud-service', 'Real-time fraud scoring', 'f7e9f834-5162-58b5-ab60-8799d3b15f0a', 'CRITICAL', 'unknown'),
  ('029cc39a-7259-514b-85ff-8e445319068e', 'a0000000-0000-4000-8000-00000000ac3e', 'kyc-service', 'Know-your-customer checks', 'f7e9f834-5162-58b5-ab60-8799d3b15f0a', 'CRITICAL', 'unknown'),
  ('cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'a0000000-0000-4000-8000-00000000ac3e', 'limits-service', 'Spending and transfer limits', 'f7e9f834-5162-58b5-ab60-8799d3b15f0a', 'STANDARD', 'unknown'),
  ('ef59f551-f568-5963-89c9-ee512d0ff73b', 'a0000000-0000-4000-8000-00000000ac3e', 'legacy-batch', 'Nightly batch jobs inherited from the old platform', NULL, 'STANDARD', 'unknown'),
  ('d4727faa-7fb4-5caa-9fbb-94a9d152dcce', 'a0000000-0000-4000-8000-00000000ac3e', 'webhook-relay', 'Relays partner webhooks', NULL, 'STANDARD', 'unknown'),
  ('2e8149e0-1530-5461-9dd0-0ad244ad92a3', 'a0000000-0000-4000-8000-00000000ac3e', 'rewards-calculator', 'Cashback experiment', NULL, 'EXPERIMENTAL', 'unknown'),
  ('b396f198-0a23-56c8-b6f2-8511e096d8f1', 'a0000000-0000-4000-8000-00000000ac3e', 'ledger-db', 'Ledger PostgreSQL database', '8887b841-5acc-5721-8f69-e90e283aa66d', 'CRITICAL', 'unknown')
ON CONFLICT DO NOTHING;

-- The copies of the services that topology and contract keep from the registry events.
INSERT INTO topology.graph_nodes (tenant_id, service_id, name, team_id, tier, health_status) VALUES
  ('a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', 'api-gateway', '8cb6bf45-ef58-56cc-b2b7-c5a4a9f1b179', 'CRITICAL', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '62c099f8-c969-5a32-bfea-9cab1f1f4012', 'auth-service', '8cb6bf45-ef58-56cc-b2b7-c5a4a9f1b179', 'CRITICAL', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'notification-service', '8cb6bf45-ef58-56cc-b2b7-c5a4a9f1b179', 'STANDARD', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'user-service', '0bc068d9-d5fe-5b64-b4e7-709440c13729', 'STANDARD', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'onboarding-service', '0bc068d9-d5fe-5b64-b4e7-709440c13729', 'STANDARD', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'loyalty-service', '0bc068d9-d5fe-5b64-b4e7-709440c13729', 'EXPERIMENTAL', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'payments-service', '007c7860-7e69-50af-b959-80feaef52db8', 'CRITICAL', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', 'card-service', '007c7860-7e69-50af-b959-80feaef52db8', 'CRITICAL', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'transfer-service', '007c7860-7e69-50af-b959-80feaef52db8', 'CRITICAL', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'c72fdde4-7584-5a38-87d8-8278380baa8a', 'billing-service', '007c7860-7e69-50af-b959-80feaef52db8', 'STANDARD', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'ledger-service', '8887b841-5acc-5721-8f69-e90e283aa66d', 'CRITICAL', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', 'reporting-service', '8887b841-5acc-5721-8f69-e90e283aa66d', 'STANDARD', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '1f294556-933f-5c9e-a082-cb323883d4ed', 'fx-service', '8887b841-5acc-5721-8f69-e90e283aa66d', 'STANDARD', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', 'statements-service', '8887b841-5acc-5721-8f69-e90e283aa66d', 'STANDARD', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'fraud-service', 'f7e9f834-5162-58b5-ab60-8799d3b15f0a', 'CRITICAL', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '029cc39a-7259-514b-85ff-8e445319068e', 'kyc-service', 'f7e9f834-5162-58b5-ab60-8799d3b15f0a', 'CRITICAL', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'limits-service', 'f7e9f834-5162-58b5-ab60-8799d3b15f0a', 'STANDARD', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'ef59f551-f568-5963-89c9-ee512d0ff73b', 'legacy-batch', NULL, 'STANDARD', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'd4727faa-7fb4-5caa-9fbb-94a9d152dcce', 'webhook-relay', NULL, 'STANDARD', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', 'rewards-calculator', NULL, 'EXPERIMENTAL', 'unknown'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'b396f198-0a23-56c8-b6f2-8511e096d8f1', 'ledger-db', '8887b841-5acc-5721-8f69-e90e283aa66d', 'CRITICAL', 'unknown')
ON CONFLICT DO NOTHING;

INSERT INTO contract.services (tenant_id, service_id, name) VALUES
  ('a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', 'api-gateway'),
  ('a0000000-0000-4000-8000-00000000ac3e', '62c099f8-c969-5a32-bfea-9cab1f1f4012', 'auth-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'notification-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'user-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'onboarding-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'loyalty-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'payments-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', 'card-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'transfer-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'c72fdde4-7584-5a38-87d8-8278380baa8a', 'billing-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'ledger-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', 'reporting-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', '1f294556-933f-5c9e-a082-cb323883d4ed', 'fx-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', 'statements-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'fraud-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', '029cc39a-7259-514b-85ff-8e445319068e', 'kyc-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'limits-service'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'ef59f551-f568-5963-89c9-ee512d0ff73b', 'legacy-batch'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'd4727faa-7fb4-5caa-9fbb-94a9d152dcce', 'webhook-relay'),
  ('a0000000-0000-4000-8000-00000000ac3e', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', 'rewards-calculator'),
  ('a0000000-0000-4000-8000-00000000ac3e', 'b396f198-0a23-56c8-b6f2-8511e096d8f1', 'ledger-db')
ON CONFLICT DO NOTHING;

-- 43 declared edges, created 30 days ago, so that a declared call with no span shows as missing (BR-13).
INSERT INTO topology.dependencies (id, tenant_id, source_service_id, target_service_id, dependency_type, protocol, created_at, updated_at) VALUES
  ('4c0b50a2-8f49-5c1e-85c8-b31151f50d12', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', '62c099f8-c969-5a32-bfea-9cab1f1f4012', 'declared', 'http', now() - interval '30 days', now()),
  ('0953e05b-4d7f-5630-9a10-f06b499e34f0', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'declared', 'http', now() - interval '30 days', now()),
  ('cf888e08-795a-5662-b832-c43226f1d687', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'declared', 'http', now() - interval '30 days', now()),
  ('2f33fa1c-7631-50f4-a93c-40ca543353af', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', 'declared', 'http', now() - interval '30 days', now()),
  ('48a0f11a-6b6f-5a0d-9ca7-507f721f3852', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'declared', 'http', now() - interval '30 days', now()),
  ('97e9a4d2-9a9c-502f-a629-9ed2b120f1e8', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'declared', 'http', now() - interval '30 days', now()),
  ('11d5f780-0edb-5783-aaaa-36a78da67397', 'a0000000-0000-4000-8000-00000000ac3e', '62c099f8-c969-5a32-bfea-9cab1f1f4012', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'declared', 'http', now() - interval '30 days', now()),
  ('6530316a-51d9-5dfa-ac2a-58804aa58749', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'declared', 'http', now() - interval '30 days', now()),
  ('d092eb1b-f81c-574d-a0b6-f2830c92bb66', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'c72fdde4-7584-5a38-87d8-8278380baa8a', 'declared', 'http', now() - interval '30 days', now()),
  ('a0b3a874-18d6-5629-8e0b-d38a647d786c', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'http', now() - interval '30 days', now()),
  ('14c82682-fc91-583a-84e7-a7473778b6a7', 'a0000000-0000-4000-8000-00000000ac3e', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'declared', 'http', now() - interval '30 days', now()),
  ('ea3cfd85-f808-564e-aaf6-9ae8a5c74ca1', 'a0000000-0000-4000-8000-00000000ac3e', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'declared', 'http', now() - interval '30 days', now()),
  ('75682a78-fb15-5867-996c-81bd3d93b8ac', 'a0000000-0000-4000-8000-00000000ac3e', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'declared', 'http', now() - interval '30 days', now()),
  ('36dc73fb-1f24-55d2-9798-9fe993f4d578', 'a0000000-0000-4000-8000-00000000ac3e', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'declared', 'http', now() - interval '30 days', now()),
  ('98ef33a9-b6d7-5cff-8d75-774d663312e4', 'a0000000-0000-4000-8000-00000000ac3e', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '1f294556-933f-5c9e-a082-cb323883d4ed', 'declared', 'http', now() - interval '30 days', now()),
  ('140b1e7d-2613-5a13-b172-f16f515deb5f', 'a0000000-0000-4000-8000-00000000ac3e', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'http', now() - interval '30 days', now()),
  ('23a8389e-c5b9-55df-a3a5-c89ae4f81496', 'a0000000-0000-4000-8000-00000000ac3e', 'c72fdde4-7584-5a38-87d8-8278380baa8a', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'http', now() - interval '30 days', now()),
  ('46ea88ac-9c43-5d38-a10f-43913510b7d4', 'a0000000-0000-4000-8000-00000000ac3e', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', 'declared', 'http', now() - interval '30 days', now()),
  ('f89cad65-09ca-5749-b050-0c2b5e6977cb', 'a0000000-0000-4000-8000-00000000ac3e', 'd4473070-93cf-5b54-b91a-62afde6e6e89', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'declared', 'http', now() - interval '30 days', now()),
  ('f5f4a10f-5e5f-578d-ab3b-2fc594dba697', 'a0000000-0000-4000-8000-00000000ac3e', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'declared', 'http', now() - interval '30 days', now()),
  ('6ecb7684-95e6-59fb-9527-ffe28043d980', 'a0000000-0000-4000-8000-00000000ac3e', 'ef59f551-f568-5963-89c9-ee512d0ff73b', 'c72fdde4-7584-5a38-87d8-8278380baa8a', 'declared', 'http', now() - interval '30 days', now()),
  ('f11da6e3-d02f-500c-b500-e74df3c61d55', 'a0000000-0000-4000-8000-00000000ac3e', 'd4727faa-7fb4-5caa-9fbb-94a9d152dcce', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'declared', 'http', now() - interval '30 days', now()),
  ('f8d9b71c-489f-5a45-a303-3cb5224481be', 'a0000000-0000-4000-8000-00000000ac3e', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', '029cc39a-7259-514b-85ff-8e445319068e', 'declared', 'http', now() - interval '30 days', now()),
  ('c3843ee4-01d8-5fcb-b715-ec6e0bb08697', 'a0000000-0000-4000-8000-00000000ac3e', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'http', now() - interval '30 days', now()),
  ('3880c580-4c45-5a1b-b087-d3b53462f2e5', 'a0000000-0000-4000-8000-00000000ac3e', '029cc39a-7259-514b-85ff-8e445319068e', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'declared', 'http', now() - interval '30 days', now()),
  ('8409d0be-8a60-55d0-8ad2-a44225bf452d', 'a0000000-0000-4000-8000-00000000ac3e', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'declared', 'http', now() - interval '30 days', now()),
  ('5a741e35-640b-5a06-8f38-ed006e94f282', 'a0000000-0000-4000-8000-00000000ac3e', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'http', now() - interval '30 days', now()),
  ('42ff14f4-cee0-50c0-9d70-d7ac583b7c8c', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('98179d23-e6ed-5661-8c23-56d9b30e8bc9', 'a0000000-0000-4000-8000-00000000ac3e', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('2f2cadf5-5147-5d75-bcdf-0dc4572b9e49', 'a0000000-0000-4000-8000-00000000ac3e', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('1d9c3975-d484-5a61-bcb2-8246cafedc9e', 'a0000000-0000-4000-8000-00000000ac3e', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('d29354ef-d4d2-5a35-b730-c85028f4a5ec', 'a0000000-0000-4000-8000-00000000ac3e', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('ae608276-c5db-58f6-9e2a-cc9f752782b5', 'a0000000-0000-4000-8000-00000000ac3e', 'c72fdde4-7584-5a38-87d8-8278380baa8a', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('f7704442-3b1d-5e34-8830-eff484dc6212', 'a0000000-0000-4000-8000-00000000ac3e', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('f979e959-d715-5c57-9b62-eafe5b73c649', 'a0000000-0000-4000-8000-00000000ac3e', '1f294556-933f-5c9e-a082-cb323883d4ed', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('f7147443-577c-5980-b1fb-dde4703a53db', 'a0000000-0000-4000-8000-00000000ac3e', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('e248f742-3349-5631-9687-cab4ef31bfff', 'a0000000-0000-4000-8000-00000000ac3e', 'd4473070-93cf-5b54-b91a-62afde6e6e89', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('d0da5ddf-0f15-5474-9c3e-69889cea5439', 'a0000000-0000-4000-8000-00000000ac3e', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('9a34a6c7-46d9-5040-b5b7-9d160fe0a547', 'a0000000-0000-4000-8000-00000000ac3e', 'ef59f551-f568-5963-89c9-ee512d0ff73b', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now() - interval '30 days', now()),
  ('2f4d9110-74c7-5206-8231-a32903db65e6', 'a0000000-0000-4000-8000-00000000ac3e', 'd4473070-93cf-5b54-b91a-62afde6e6e89', '1f294556-933f-5c9e-a082-cb323883d4ed', 'declared', 'http', now() - interval '30 days', now()),
  ('1708d0ae-755d-52a1-adb7-3f499e1185bd', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'kafka', now() - interval '30 days', now()),
  ('cf15f44f-e13a-507f-ba14-3d6eeea4379c', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'declared', 'kafka', now() - interval '30 days', now()),
  ('68c4649e-5b39-55d3-adf5-66a3d5ae5743', 'a0000000-0000-4000-8000-00000000ac3e', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'b396f198-0a23-56c8-b6f2-8511e096d8f1', 'declared', 'db', now() - interval '30 days', now())
ON CONFLICT DO NOTHING;

-- 42 observed edges of the active calls. Each run sets last_seen_at to now (BR-13).
INSERT INTO topology.dependencies (id, tenant_id, source_service_id, target_service_id, dependency_type, protocol, created_at, updated_at, last_seen_at) VALUES
  ('72325832-ad3f-5f24-a9be-4e012f08465f', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', '62c099f8-c969-5a32-bfea-9cab1f1f4012', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('dff9d5b4-dc13-5da2-99d9-203ac3a7b39e', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('f6380f7c-f6b4-57ea-8549-bd9c27f79d42', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('65c5448b-b432-5060-a390-a066c6f0a4a0', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('1ee9e0cc-732f-511f-ae96-280fb83bf20b', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('26b5eae2-7f34-53ba-9f93-9eed444e2c23', 'a0000000-0000-4000-8000-00000000ac3e', '4211838f-9c3d-52b0-aa63-587c340797e5', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('bd91152d-b93c-58b8-8f7f-b127da0bb84f', 'a0000000-0000-4000-8000-00000000ac3e', '62c099f8-c969-5a32-bfea-9cab1f1f4012', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('86ce9e74-048c-53ee-8f61-58cf0c2f6efd', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('5a4a9ba2-dc94-57e9-b22f-0ce5f93101a8', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'c72fdde4-7584-5a38-87d8-8278380baa8a', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('58aad797-00cc-5365-b2f9-1b52582dadc0', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('adcfadfb-40ca-5e05-a96d-5727726076c0', 'a0000000-0000-4000-8000-00000000ac3e', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('f5a349ea-8f39-5d3c-b8b4-59eb109ba905', 'a0000000-0000-4000-8000-00000000ac3e', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('f4f2f2c0-5ba8-5d94-8111-28f1298aa273', 'a0000000-0000-4000-8000-00000000ac3e', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('3fad3fba-b7ed-5d64-9d33-57b332d965cf', 'a0000000-0000-4000-8000-00000000ac3e', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('240f2008-c920-52b6-9283-2a99423613e7', 'a0000000-0000-4000-8000-00000000ac3e', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '1f294556-933f-5c9e-a082-cb323883d4ed', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('4b6ae901-8a4d-52f9-b9e6-f480d52d33b1', 'a0000000-0000-4000-8000-00000000ac3e', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('c58f9529-6a11-55b3-9984-60d484b78430', 'a0000000-0000-4000-8000-00000000ac3e', 'c72fdde4-7584-5a38-87d8-8278380baa8a', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('2111c236-7137-5c85-bdfc-e55e32ab6c3e', 'a0000000-0000-4000-8000-00000000ac3e', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('9997814f-5403-54bf-9e0d-ec9c2d57e589', 'a0000000-0000-4000-8000-00000000ac3e', 'd4473070-93cf-5b54-b91a-62afde6e6e89', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('ba02a358-2998-5bd2-b380-c7ea9ebb5301', 'a0000000-0000-4000-8000-00000000ac3e', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('0a2faf4d-c996-5881-8837-fd3ea0620219', 'a0000000-0000-4000-8000-00000000ac3e', 'ef59f551-f568-5963-89c9-ee512d0ff73b', 'c72fdde4-7584-5a38-87d8-8278380baa8a', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('c9a18e9c-a277-5e83-b9db-dc8c46884151', 'a0000000-0000-4000-8000-00000000ac3e', 'd4727faa-7fb4-5caa-9fbb-94a9d152dcce', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('b30d0c1b-92f9-54bd-aaa3-a77a37142cb5', 'a0000000-0000-4000-8000-00000000ac3e', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', '029cc39a-7259-514b-85ff-8e445319068e', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('16b307c5-d824-5dd9-9e24-6db4707f77d5', 'a0000000-0000-4000-8000-00000000ac3e', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('00907bef-3620-5979-a48c-845e02529c4a', 'a0000000-0000-4000-8000-00000000ac3e', '029cc39a-7259-514b-85ff-8e445319068e', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('bd29d7f2-07f5-587b-ade9-f36939d1f3d6', 'a0000000-0000-4000-8000-00000000ac3e', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('fd8596ae-bd48-575f-9721-1d410c814035', 'a0000000-0000-4000-8000-00000000ac3e', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('0ccc0bbf-6d7e-548d-92a9-ed66e6026a75', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('02f779d3-06de-585c-b493-54a7ee909069', 'a0000000-0000-4000-8000-00000000ac3e', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('e568311d-37b7-5a87-ac75-b4a3b612e7ba', 'a0000000-0000-4000-8000-00000000ac3e', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('3109d22d-976d-5b8b-abf1-d8e9297bfb04', 'a0000000-0000-4000-8000-00000000ac3e', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('34093e22-e4b9-561b-ba14-69d0fd7cad71', 'a0000000-0000-4000-8000-00000000ac3e', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('be6fb6fe-1981-57c2-ae90-379589c7c072', 'a0000000-0000-4000-8000-00000000ac3e', 'c72fdde4-7584-5a38-87d8-8278380baa8a', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('2054d7d0-7233-58f0-bfeb-9a622c36027b', 'a0000000-0000-4000-8000-00000000ac3e', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('f87bd7a4-6c5d-5e98-b353-310ab45ae362', 'a0000000-0000-4000-8000-00000000ac3e', '1f294556-933f-5c9e-a082-cb323883d4ed', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('26fd3079-5e9a-5ef8-8811-d9a77f578146', 'a0000000-0000-4000-8000-00000000ac3e', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('b600e58b-a84c-563e-b69e-6b34b4d91a9a', 'a0000000-0000-4000-8000-00000000ac3e', 'd4473070-93cf-5b54-b91a-62afde6e6e89', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('3d21cb05-4910-5eeb-826a-2221c3d21660', 'a0000000-0000-4000-8000-00000000ac3e', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('69bff842-5811-576c-b272-047d22e71e2f', 'a0000000-0000-4000-8000-00000000ac3e', 'ef59f551-f568-5963-89c9-ee512d0ff73b', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now() - interval '30 days', now(), now()),
  ('2dfa95bb-2ad2-574c-afa3-69d44fea0a90', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'kafka', now() - interval '30 days', now(), now()),
  ('2c1428c0-482e-5e1a-89eb-7d434a8722ae', 'a0000000-0000-4000-8000-00000000ac3e', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'observed', 'kafka', now() - interval '30 days', now(), now()),
  ('593da894-16b2-5d97-a66a-021feee39f31', 'a0000000-0000-4000-8000-00000000ac3e', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'b396f198-0a23-56c8-b6f2-8511e096d8f1', 'observed', 'db', now() - interval '30 days', now(), now())
ON CONFLICT (tenant_id, source_service_id, target_service_id, dependency_type, protocol) WHERE deleted_at IS NULL
DO UPDATE SET last_seen_at = now(), updated_at = now();

-- The external call: a peer.service name with no catalog service.
INSERT INTO topology.unresolved_span_services (id, tenant_id, name, first_seen_at, last_seen_at, seen_count)
VALUES ('c3500b4b-767f-5be1-aede-3409ab446a9b', 'a0000000-0000-4000-8000-00000000ac3e', 'stripe-gateway', now(), now(), 1)
ON CONFLICT (tenant_id, lower(name)) WHERE deleted_at IS NULL
DO UPDATE SET last_seen_at = now(), seen_count = topology.unresolved_span_services.seen_count + 1, updated_at = now();

INSERT INTO topology.span_intake_stats (tenant_id, last_span_at, updated_at) VALUES ('a0000000-0000-4000-8000-00000000ac3e', now(), now())
ON CONFLICT (tenant_id) DO UPDATE SET last_span_at = now(), updated_at = now();

-- The contract copy of the edges, for the consumers of a contract.
INSERT INTO contract.inbound_edges (tenant_id, edge_id, source_service_id, target_service_id, dependency_type, protocol, updated_at) VALUES
  ('a0000000-0000-4000-8000-00000000ac3e', '4c0b50a2-8f49-5c1e-85c8-b31151f50d12', '4211838f-9c3d-52b0-aa63-587c340797e5', '62c099f8-c969-5a32-bfea-9cab1f1f4012', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '0953e05b-4d7f-5630-9a10-f06b499e34f0', '4211838f-9c3d-52b0-aa63-587c340797e5', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'cf888e08-795a-5662-b832-c43226f1d687', '4211838f-9c3d-52b0-aa63-587c340797e5', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '2f33fa1c-7631-50f4-a93c-40ca543353af', '4211838f-9c3d-52b0-aa63-587c340797e5', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '48a0f11a-6b6f-5a0d-9ca7-507f721f3852', '4211838f-9c3d-52b0-aa63-587c340797e5', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '97e9a4d2-9a9c-502f-a629-9ed2b120f1e8', '4211838f-9c3d-52b0-aa63-587c340797e5', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '11d5f780-0edb-5783-aaaa-36a78da67397', '62c099f8-c969-5a32-bfea-9cab1f1f4012', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '6530316a-51d9-5dfa-ac2a-58804aa58749', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'd092eb1b-f81c-574d-a0b6-f2830c92bb66', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'c72fdde4-7584-5a38-87d8-8278380baa8a', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'a0b3a874-18d6-5629-8e0b-d38a647d786c', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '14c82682-fc91-583a-84e7-a7473778b6a7', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'ea3cfd85-f808-564e-aaf6-9ae8a5c74ca1', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '75682a78-fb15-5867-996c-81bd3d93b8ac', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '36dc73fb-1f24-55d2-9798-9fe993f4d578', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '98ef33a9-b6d7-5cff-8d75-774d663312e4', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '1f294556-933f-5c9e-a082-cb323883d4ed', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '140b1e7d-2613-5a13-b172-f16f515deb5f', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '23a8389e-c5b9-55df-a3a5-c89ae4f81496', 'c72fdde4-7584-5a38-87d8-8278380baa8a', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '46ea88ac-9c43-5d38-a10f-43913510b7d4', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f89cad65-09ca-5749-b050-0c2b5e6977cb', 'd4473070-93cf-5b54-b91a-62afde6e6e89', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f5f4a10f-5e5f-578d-ab3b-2fc594dba697', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '6ecb7684-95e6-59fb-9527-ffe28043d980', 'ef59f551-f568-5963-89c9-ee512d0ff73b', 'c72fdde4-7584-5a38-87d8-8278380baa8a', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f11da6e3-d02f-500c-b500-e74df3c61d55', 'd4727faa-7fb4-5caa-9fbb-94a9d152dcce', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f8d9b71c-489f-5a45-a303-3cb5224481be', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', '029cc39a-7259-514b-85ff-8e445319068e', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'c3843ee4-01d8-5fcb-b715-ec6e0bb08697', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '3880c580-4c45-5a1b-b087-d3b53462f2e5', '029cc39a-7259-514b-85ff-8e445319068e', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '8409d0be-8a60-55d0-8ad2-a44225bf452d', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '5a741e35-640b-5a06-8f38-ed006e94f282', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '42ff14f4-cee0-50c0-9d70-d7ac583b7c8c', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '98179d23-e6ed-5661-8c23-56d9b30e8bc9', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '2f2cadf5-5147-5d75-bcdf-0dc4572b9e49', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '1d9c3975-d484-5a61-bcb2-8246cafedc9e', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'd29354ef-d4d2-5a35-b730-c85028f4a5ec', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'ae608276-c5db-58f6-9e2a-cc9f752782b5', 'c72fdde4-7584-5a38-87d8-8278380baa8a', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f7704442-3b1d-5e34-8830-eff484dc6212', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f979e959-d715-5c57-9b62-eafe5b73c649', '1f294556-933f-5c9e-a082-cb323883d4ed', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f7147443-577c-5980-b1fb-dde4703a53db', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'e248f742-3349-5631-9687-cab4ef31bfff', 'd4473070-93cf-5b54-b91a-62afde6e6e89', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'd0da5ddf-0f15-5474-9c3e-69889cea5439', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '9a34a6c7-46d9-5040-b5b7-9d160fe0a547', 'ef59f551-f568-5963-89c9-ee512d0ff73b', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '2f4d9110-74c7-5206-8231-a32903db65e6', 'd4473070-93cf-5b54-b91a-62afde6e6e89', '1f294556-933f-5c9e-a082-cb323883d4ed', 'declared', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '1708d0ae-755d-52a1-adb7-3f499e1185bd', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'declared', 'kafka', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'cf15f44f-e13a-507f-ba14-3d6eeea4379c', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'declared', 'kafka', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '68c4649e-5b39-55d3-adf5-66a3d5ae5743', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'b396f198-0a23-56c8-b6f2-8511e096d8f1', 'declared', 'db', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '72325832-ad3f-5f24-a9be-4e012f08465f', '4211838f-9c3d-52b0-aa63-587c340797e5', '62c099f8-c969-5a32-bfea-9cab1f1f4012', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'dff9d5b4-dc13-5da2-99d9-203ac3a7b39e', '4211838f-9c3d-52b0-aa63-587c340797e5', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f6380f7c-f6b4-57ea-8549-bd9c27f79d42', '4211838f-9c3d-52b0-aa63-587c340797e5', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '65c5448b-b432-5060-a390-a066c6f0a4a0', '4211838f-9c3d-52b0-aa63-587c340797e5', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '1ee9e0cc-732f-511f-ae96-280fb83bf20b', '4211838f-9c3d-52b0-aa63-587c340797e5', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '26b5eae2-7f34-53ba-9f93-9eed444e2c23', '4211838f-9c3d-52b0-aa63-587c340797e5', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'bd91152d-b93c-58b8-8f7f-b127da0bb84f', '62c099f8-c969-5a32-bfea-9cab1f1f4012', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '86ce9e74-048c-53ee-8f61-58cf0c2f6efd', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '5a4a9ba2-dc94-57e9-b22f-0ce5f93101a8', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'c72fdde4-7584-5a38-87d8-8278380baa8a', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '58aad797-00cc-5365-b2f9-1b52582dadc0', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'adcfadfb-40ca-5e05-a96d-5727726076c0', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f5a349ea-8f39-5d3c-b8b4-59eb109ba905', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f4f2f2c0-5ba8-5d94-8111-28f1298aa273', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '3fad3fba-b7ed-5d64-9d33-57b332d965cf', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '240f2008-c920-52b6-9283-2a99423613e7', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '1f294556-933f-5c9e-a082-cb323883d4ed', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '4b6ae901-8a4d-52f9-b9e6-f480d52d33b1', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'c58f9529-6a11-55b3-9984-60d484b78430', 'c72fdde4-7584-5a38-87d8-8278380baa8a', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '2111c236-7137-5c85-bdfc-e55e32ab6c3e', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '9997814f-5403-54bf-9e0d-ec9c2d57e589', 'd4473070-93cf-5b54-b91a-62afde6e6e89', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'ba02a358-2998-5bd2-b380-c7ea9ebb5301', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '0a2faf4d-c996-5881-8837-fd3ea0620219', 'ef59f551-f568-5963-89c9-ee512d0ff73b', 'c72fdde4-7584-5a38-87d8-8278380baa8a', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'c9a18e9c-a277-5e83-b9db-dc8c46884151', 'd4727faa-7fb4-5caa-9fbb-94a9d152dcce', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'b30d0c1b-92f9-54bd-aaa3-a77a37142cb5', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', '029cc39a-7259-514b-85ff-8e445319068e', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '16b307c5-d824-5dd9-9e24-6db4707f77d5', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '00907bef-3620-5979-a48c-845e02529c4a', '029cc39a-7259-514b-85ff-8e445319068e', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'bd29d7f2-07f5-587b-ade9-f36939d1f3d6', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', '05e41ebc-4bae-5362-b12f-3e70b3e3ce9c', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'fd8596ae-bd48-575f-9721-1d410c814035', '8509b28f-30d5-51be-ae4e-94305e1cc5b2', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '0ccc0bbf-6d7e-548d-92a9-ed66e6026a75', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '02f779d3-06de-585c-b493-54a7ee909069', '3b1e126f-5325-5ca1-b340-5492f11fb5eb', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'e568311d-37b7-5a87-ac75-b4a3b612e7ba', 'cffc1aab-9926-5258-b619-1b8ec6cde2ad', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '3109d22d-976d-5b8b-abf1-d8e9297bfb04', '7fac1eb6-6e9d-52f5-bb43-a0a37ba02e7f', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '34093e22-e4b9-561b-ba14-69d0fd7cad71', 'bbf82ff4-c13c-5e58-b515-a407ee09c1ee', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'be6fb6fe-1981-57c2-ae90-379589c7c072', 'c72fdde4-7584-5a38-87d8-8278380baa8a', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '2054d7d0-7233-58f0-bfeb-9a622c36027b', '9f9ce074-32f9-520e-bc0f-1ca5dc24fd66', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'f87bd7a4-6c5d-5e98-b353-310ab45ae362', '1f294556-933f-5c9e-a082-cb323883d4ed', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '26fd3079-5e9a-5ef8-8811-d9a77f578146', 'f7da6a6f-f0a3-5c87-9549-398118df0a04', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', 'b600e58b-a84c-563e-b69e-6b34b4d91a9a', 'd4473070-93cf-5b54-b91a-62afde6e6e89', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '3d21cb05-4910-5eeb-826a-2221c3d21660', '2e8149e0-1530-5461-9dd0-0ad244ad92a3', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '69bff842-5811-576c-b272-047d22e71e2f', 'ef59f551-f568-5963-89c9-ee512d0ff73b', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'observed', 'http', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '2dfa95bb-2ad2-574c-afa3-69d44fea0a90', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', '71ccd847-eeba-550b-85a2-e882e40bedf0', 'observed', 'kafka', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '2c1428c0-482e-5e1a-89eb-7d434a8722ae', 'd87d2034-0df1-5d2d-b0a3-dd0f173eae78', 'd4473070-93cf-5b54-b91a-62afde6e6e89', 'observed', 'kafka', now()),
  ('a0000000-0000-4000-8000-00000000ac3e', '593da894-16b2-5d97-a66a-021feee39f31', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6', 'b396f198-0a23-56c8-b6f2-8511e096d8f1', 'observed', 'db', now())
ON CONFLICT DO NOTHING;

-- The contract of ledger-service: v1, and v2 that adds the history path (compatible).
INSERT INTO contract.api_contracts (id, tenant_id, service_id) VALUES ('49c711f4-8893-5b67-a8b0-51aeba5a3334', 'a0000000-0000-4000-8000-00000000ac3e', '5e3bb7b3-8574-5a92-aa43-805d6b53a1a6') ON CONFLICT DO NOTHING;
INSERT INTO contract.contract_versions (id, tenant_id, contract_id, version_number, label, spec_raw, spec_canonical, spec_hash, created_at, is_breaking, source)
VALUES ('e2a76383-cf3e-50e5-a042-1f852b24e983', 'a0000000-0000-4000-8000-00000000ac3e', '49c711f4-8893-5b67-a8b0-51aeba5a3334', 1, '1.0.0', 'openapi: "3.0.3"
info:
  title: "ledger-service"
  version: "1.0.0"
servers:
  - url: "http://localhost:8111"
paths:
  "/ledgers":
    get:
      summary: "List ledgers"
      responses:
        "200":
          description: OK
    post:
      summary: "Create ledger"
      responses:
        "200":
          description: OK
  "/ledgers/{id}":
    parameters:
      - name: id
        in: path
        required: true
        schema:
          type: string
    get:
      summary: "Get ledger by ID"
      responses:
        "200":
          description: OK
', '{"info":{"title":"ledger-service","version":"1.0.0"},"openapi":"3.0.3","paths":{"/ledgers":{"get":{"responses":{"200":{"description":"OK"}},"summary":"List ledgers"},"post":{"responses":{"200":{"description":"OK"}},"summary":"Create ledger"}},"/ledgers/{id}":{"get":{"responses":{"200":{"description":"OK"}},"summary":"Get ledger by ID"},"parameters":[{"in":"path","name":"id","required":true,"schema":{"type":"string"}}]}},"servers":[{"url":"http://localhost:8111"}]}', '87db0d5b89a36e2a49a29b0b82cf5f48c6dd613fe1a4fc041a1d72d8bc702ad2', now() - interval '29 days', NULL, 'manual')
ON CONFLICT DO NOTHING;
INSERT INTO contract.contract_versions (id, tenant_id, contract_id, version_number, label, spec_raw, spec_canonical, spec_hash, created_at, is_breaking, source)
VALUES ('a79d7d2b-31b7-52aa-b1d0-a2af18d9cf66', 'a0000000-0000-4000-8000-00000000ac3e', '49c711f4-8893-5b67-a8b0-51aeba5a3334', 2, '1.1.0', 'openapi: "3.0.3"
info:
  title: "ledger-service"
  version: "1.1.0"
servers:
  - url: "http://localhost:8111"
paths:
  "/ledgers":
    get:
      summary: "List ledgers"
      responses:
        "200":
          description: OK
    post:
      summary: "Create ledger"
      responses:
        "200":
          description: OK
  "/ledgers/{id}":
    parameters:
      - name: id
        in: path
        required: true
        schema:
          type: string
    get:
      summary: "Get ledger by ID"
      responses:
        "200":
          description: OK
  "/ledgers/{id}/history":
    parameters:
      - name: id
        in: path
        required: true
        schema:
          type: string
    get:
      summary: "History of ledger"
      responses:
        "200":
          description: OK
', '{"info":{"title":"ledger-service","version":"1.1.0"},"openapi":"3.0.3","paths":{"/ledgers":{"get":{"responses":{"200":{"description":"OK"}},"summary":"List ledgers"},"post":{"responses":{"200":{"description":"OK"}},"summary":"Create ledger"}},"/ledgers/{id}":{"get":{"responses":{"200":{"description":"OK"}},"summary":"Get ledger by ID"},"parameters":[{"in":"path","name":"id","required":true,"schema":{"type":"string"}}]},"/ledgers/{id}/history":{"get":{"responses":{"200":{"description":"OK"}},"summary":"History of ledger"},"parameters":[{"in":"path","name":"id","required":true,"schema":{"type":"string"}}]}},"servers":[{"url":"http://localhost:8111"}]}', 'a0fe1e1604ab6b81aca8c9fee74b3997ee8c854019e16672db331369dd03e4c5', now() - interval '28 days', false, 'manual')
ON CONFLICT DO NOTHING;

SELECT topology.refresh_dependency_graph_edges();

-- BR-15: the counts. Expected: 21 services, 5 teams, 43 declared edges, 42 observed edges, 2 contract versions.
SELECT (SELECT count(*) FROM registry.services s WHERE s.tenant_id = 'a0000000-0000-4000-8000-00000000ac3e' AND s.deleted_at IS NULL) AS services,
       (SELECT count(*) FROM registry.teams t WHERE t.tenant_id = 'a0000000-0000-4000-8000-00000000ac3e' AND t.deleted_at IS NULL) AS teams,
       (SELECT count(*) FROM topology.dependencies d WHERE d.tenant_id = 'a0000000-0000-4000-8000-00000000ac3e' AND d.deleted_at IS NULL AND d.dependency_type = 'declared') AS declared_edges,
       (SELECT count(*) FROM topology.dependencies d WHERE d.tenant_id = 'a0000000-0000-4000-8000-00000000ac3e' AND d.deleted_at IS NULL AND d.dependency_type = 'observed') AS observed_edges,
       (SELECT count(*) FROM contract.contract_versions v WHERE v.tenant_id = 'a0000000-0000-4000-8000-00000000ac3e' AND v.deleted_at IS NULL) AS contract_versions;

COMMIT;
