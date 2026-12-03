# Architecture Decision Records

This directory captures significant architectural decisions made during the development of Cartogra. Each ADR is immutable once accepted — superseded decisions are marked with a reference to the superseding record rather than deleted.

## Index

| ID | Title | Status | Date |
| -- | ----- | ------ | ---- |
| [ADR-0001](0001-postgresql-over-graph-database.md) | PostgreSQL over a dedicated graph database (includes CTE query strategy) | Accepted | 2026-04-30 |
| [ADR-0002](0002-scm-provider-abstraction.md) | SCM provider abstraction via SPI | Accepted | 2026-04-30 |
| ADR-0003 | gRPC for internal service-to-service communication | Superseded | 2026-05-18 — dropped in favour of REST via RestClient; gRPC deferred to Phase 6 research |
| [ADR-0007](0007-local-dev-infrastructure.md) | Local development infrastructure | Accepted | 2026-04-30 |
| [ADR-0008](0008-lgtm-observability-stack.md) | LGTM observability stack | Accepted | 2026-04-30 |
| [ADR-0009](0009-spring-data-jdbc.md) | Spring Data JDBC over JPA/Hibernate | Accepted | 2026-05-11 |
| [ADR-0010](0010-gateway-sole-token-issuer.md) | Gateway as the sole JWT issuer | Accepted | 2026-05-11 |
| [ADR-0011](0011-httponlycookie-bearer-dual-auth.md) | HttpOnly cookie + Bearer token dual auth | Accepted | 2026-05-11 |
| [ADR-0012](0012-gateway-servlet-stack.md) | Gateway on Spring MVC servlet stack | Accepted | 2026-05-18 |
| [ADR-0013](0013-guest-demo-access-deferred.md) | Guest demo access deferred to Phase 5 | Accepted | 2026-05-20 |
| [ADR-0014](0014-sync-command-idempotency.md) | Sync command idempotency: concurrent-execution guard | Accepted | 2026-05-20 |
| [ADR-0015](0015-codeowners-persistence-shape.md) | CODEOWNERS persistence shape (auto-assign on `services.team_id`) | Proposed | 2026-05-20 |
| [ADR-0016](0016-otel-span-worker-ingestion.md) | OtelSpanWorker ingestion path (Kafka topic from OTel Collector) | Superseded by 0029 | 2026-05-20 |
| [ADR-0017](0017-audit-events-ownership-port.md) | Audit events: registry-owned table + `AuditEventPort` in shared:common | Accepted (amended 2026-10-28) | 2026-05-20 |
| [ADR-0018](0018-spec-discovery-transport.md) | Spec discovery transport (Kafka topic from ingestion) | Proposed | 2026-05-20 |
| [ADR-0019](0019-guest-enforcement-mechanism.md) | Guest enforcement via special JWT role (no anonymous path) | Accepted (amended 2026-10-28) | 2026-05-20 |
| [ADR-0020](0020-shared-web-module.md) | New `shared:web` Gradle module for cross-service web filters | Proposed | 2026-05-20 |
| [ADR-0021](0021-service-discovery-upsert-keying.md) | Service Discovery Upsert Keying Strategy | Accepted | 2026-06-04 |
| [0022](0022-team-owner-role-tenant-wide-enforcement.md) | TEAM_OWNER role enforced tenant-wide until team membership exists | Superseded by ADR-0025 | 2026-07-01 |
| [0023](0023-kafka-manual-ack-preserves-failure-semantics.md) | Kafka consumers move to manual ack, but still ack on failure | Accepted | 2026-07-08 |
| [0024](0024-gateway-circuit-breaking-via-route-filter-not-restclient.md) | Gateway circuit breaking is a Resilience4j route filter, not a per-service RestClient wrapper | Accepted | 2026-07-08 |
| [0025](0025-team-membership-replaces-team-owner-role.md) | Team membership (live DB check) replaces the TEAM_OWNER role | Accepted | 2026-07-13 |
| [0026](0026-accept-alpha-opentelemetry-logback-appender.md) | Accept `opentelemetry-logback-appender-1.0` as a permanently-alpha dependency | Accepted | 2026-07-17 |
| [0027](0027-topology-consumes-ownership-events-for-orphan-risk.md) | Topology consumes a Registry ownership event to compute orphan risk | Superseded by 0028 | 2026-08-05 |
| [0028](0028-topology-reads-team-id-directly-for-orphan-risk.md) | Topology reads `graph_nodes.team_id` directly for orphan risk, superseding ADR-0027 | Accepted | 2026-09-30 |
| [0029](0029-observed-edges-from-otel-spans.md) | Observed edges from OTel spans: raw OTLP/JSON topic, tenant stamping, span-id join fallback, supersedes ADR-0016 | Accepted | 2026-10-07 |
| [0030](0030-demo-on-single-node-k3s.md) | Public demo on single-node k3s; demo env exempt from HA rules (PDB/HPA/replicas) | Superseded by 0032 | 2026-10-28 |
| [0031](0031-apache-2-core-hosted-first-monetization.md) | Keep Apache-2.0 core; monetize hosted-first with thin proprietary `ee/`; DCO not CLA | Accepted | 2026-11-02 |
| [0032](0032-production-on-single-node-k3s.md) | Production on single-node k3s (supersedes 0030); backups: CNPG PITR, logical dump, R2 copy, object lock | Accepted | 2026-11-18 |
| [0033](0033-github-action-source-and-marketplace-copy.md) | GitHub Action source in `ci-extensions/github-action/`; Marketplace copy `cartogra-contract-check` synced by the tag `action-vX.Y.Z` | Accepted | 2026-11-25 |
| [0034](0034-scm-webhook-setup-paths.md) | SCM webhook setup paths: GitHub manual or App (no token that makes webhooks); Azure DevOps manual or opt-in automatic hooks | Accepted | 2026-11-27 |
| [0035](0035-trusted-otlp-intake.md) | Trusted OTLP intake in the gateway: `spans:write` key, tenant from the key, the gateway is the only writer of the spans topic (ADR-0035 amends ADR-0029) | Accepted | 2026-11-30 |
| [0036](0036-self-telemetry-to-grafana-cloud.md) | Self-telemetry goes to Grafana Cloud (Free, EU); the collector is the agent, one root log agent; in-cluster alerting removed (amends ADR-0008, ADR-0032) | Accepted | 2026-12-02 |

## Process

1. Copy `TEMPLATE.md` and name it `NNNN-<kebab-title>.md`.
2. Fill in context, decision, consequences, and alternatives.
3. Open a PR with **`docs:`** prefix; tag relevant deciders as reviewers.
4. On merge to `main` the status becomes **Accepted**.
5. To supersede: change the old ADR status to *Superseded by ADR-NNNN* and create the new record.

## Statuses

| Status | Meaning |
| ------ | ------- |
| Proposed | Under review — do not implement yet |
| Accepted | Approved and in effect |
| Deprecated | Still in use but being phased out |
| Superseded | Replaced by a later decision |
