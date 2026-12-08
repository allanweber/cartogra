# Cartogra — System Overview

## Purpose

Cartogra is a **multi-tenant service intelligence platform**. It auto-discovers microservices from Kubernetes and SCM providers, maps declared and observed dependencies, guards API contracts, and will surface AI-generated insights (Phase 7). External clients communicate with the Gateway via REST. The Gateway proxies requests to downstream services with Spring Cloud Gateway (webmvc) routes (ADR-0024). Asynchronous events flow over Kafka. No service calls another service's database.

---

## Implementation Status

| Service | Phase | Status |
|---------|-------|--------|
| `gateway` | Phase 0-5 | Live — auth, routing, guest mode, API keys, trusted OTLP intake |
| `registry` | Phase 0-4 | Live — catalog, teams, ownership, audit trail, health probes |
| `ingestion` | Phase 0-5 | Live — SCM and Kubernetes discovery, webhook receiver, spec discovery. Live SCM is Phase 6 |
| `topology` | Phase 1-3 | Live — dependency graph, blast radius, cycles, SPOFs, observed edges from OTel spans, drift |
| `contract` | Phase 5 | Live — contract store, diffs, breaking-change engine, consumers, CI check, notifications |
| `intelligence` | Phase 7 | Not started — no code |
| `frontend` | Phase 0-5 | Live — catalog, graph, impact, risks, drift, contracts, settings |

Production runs at `cartogra.dev` on a single-node k3s cluster (ADR-0032). Status per phase: [roadmap.md](../roadmap.md).

---

## Service Map

| Service | Port | Responsibility |
|---------|------|---------------|
| `gateway` | 8080 | Auth (JWT issuance), tenant injection (`X-Tenant-Id`), rate limiting (Redis), reverse proxy to domain services |
| `registry` | 8081 | Service CRUD, teams and ownership, temporal history, audit trail, health probes |
| `topology` | 8082 | Dependency graph, blast radius, cycle detection, SPOF scoring, observed edges from OTel spans, drift detection |
| `contract` | 8083 | Contract store, structured diffs, breaking-change detection, consumers from the graph, CI check, breaking-change notifications |
| `intelligence` | 8084 | Planned: anti-pattern findings, Claude narrative layer, natural language queries |
| `ingestion` | 8085 | SCM/K8s sync workers, webhook receivers (GitHub, Azure DevOps), spec discovery |
| `frontend` | 3006 | TanStack Start app — catalog, D3 dependency graph, impact, drift, contracts, settings |

---

## Architecture Style

```
┌─────────────────────────────────────────────────────┐
│                     Browser / CI                    │
└──────────────────────┬──────────────────────────────┘
                       │ HTTPS
                       ▼
              ┌─────────────────┐
              │    Gateway      │  JWT · Redis rate limit
              │    :8080        │  X-Tenant-Id injection
              └────────┬────────┘
     ┌────────────┬───────┴─────┬────────────┐
     ▼            ▼             ▼            ▼
┌─────────┐  ┌──────────┐  ┌──────────┐  ┌──────────┐
│Registry │  │Topology  │  │Contract  │  │Ingestion │  Webhooks (GitHub, Azure DevOps)
│ :8081   │  │  :8082   │  │  :8083   │  │  :8085   │  K8s watch · SCM polling
└────┬────┘  └────┬─────┘  └────┬─────┘  └────┬─────┘
     │            │             │             │
     └────────────┴──── Kafka ──┴─────────────┘

     Intelligence (:8084) — planned, no code
```

---

## Cross-Cutting Concerns

### Multi-Tenancy

- Every domain table carries `tenant_id UUID NOT NULL`.
- Gateway strips client-supplied `X-Tenant-Id` and re-injects from the validated JWT (`tid` claim).
- PostgreSQL RLS policy on all tenant tables as defence-in-depth. See "Row-level security" below.
- Redis keys: `tenant:{tenantId}:...`

#### Row-level security

Each table with `tenant_id` has `ENABLE` and `FORCE ROW LEVEL SECURITY` and one policy, `tenant_isolation`. A row is visible when its `tenant_id` equals the session setting `app.current_tenant_id`, or when `app.rls_bypass` is `on`.

- Roles: the services connect as `cartogra_app` (not the owner, `NOBYPASSRLS`). Flyway connects as `cartogra_owner` (`spring.flyway.user`). `infra/helm/cartogra/charts/postgres/files/bootstrap-roles.sql` creates both roles.
- Connection scope: each service sets `spring.datasource.type: io.cartogra.web.tenant.TenantAwareDataSource`. This Hikari pool writes the current scope to each connection at checkout. Do not remove this setting: without it, each connection has an empty tenant, and no query returns rows.
- Tenant scope: `InternalTokenFilter` binds `TenantContext` from the tenant of the verified `X-Internal-Token`. The gateway binds it from the JWT in `TenantInjectionFilter`. Kafka listeners bind it from the `tenant_id` of the envelope (`TenantContext.runAs`).
- System scope: code that must read more than one tenant (schedulers), or that runs before the tenant is known (login, token refresh, webhook lookup), runs in `TenantDb.asSystem` / `TenantDb.runAsSystem`. Search for these calls to see each bypass.
- Set the scope before a transaction starts. A transaction holds its connection, so a later change of scope cannot apply. `TenantContext` throws if you try.
- No scope is fail-closed: the queries return no rows, and inserts fail.
- Known gap: RLS does not apply to the materialized view `topology.dependency_graph_edges`. Its reads filter by `tenant_id` in the code. The app refreshes it through `refresh_dependency_graph_edges()`, a function that runs as the owner and sets `app.rls_bypass` to `on` for the refresh only.

### Authentication

| Client type | Mechanism |
|------------|-----------|
| Browser | httpOnly JWT cookie (gateway-issued) |
| Non-browser API | `Authorization: Bearer <token>` |
| CI/automation | `X-Cartogra-Api-Key: <key>` (tenant-scoped, 5.5). An ADMIN creates it in Settings → API Keys. The gateway accepts it only on the API Key Allowlist (today `POST /api/v1/contracts/check`, scope `ci:check`) and ignores it on every other path. The GitHub Action "Cartogra Contract Check" (5.6, `ci-extensions/github-action/`, ADR-0033) is the CI client of this endpoint. |

Auth flows: local email+password with Resend OTP, Google OAuth, GitHub OAuth, per-tenant OIDC. All token issuance in the gateway — no separate auth service.

### Observability

- **Tracing:** OpenTelemetry on every JVM service; OTLP export; W3C `traceparent` propagated to all downstream HTTP calls and Kafka message headers.
- **Metrics:** Micrometer → OTLP. Locally: the LGTM stack of Docker Compose (ADR-0008). Production: Grafana Cloud through an in-cluster collector (ADR-0036).
- **Logs:** Structured JSON; every log line includes `traceId`.
- **HTTP envelope:** All REST responses carry `traceId` in body and `X-Trace-Id` response header.

### HTTP Response Envelope

```json
// Success
{ "data": <T>, "traceId": "a3f1c8d2...32 hex chars" }

// Error
{ "error": { "code": "...", "message": "...", "details": {} }, "traceId": "..." }
```

Webhook receivers (GitHub, Azure DevOps) are exempt — they respond as the upstream expects.

### Persistence

- PostgreSQL for all domain data; Spring Data JDBC (never JPA/Hibernate).
- Flyway migrations per-service under `src/main/resources/db/migration/`.
- Redis for session state, rate limit counters, and short-lived caches.
- Soft deletes only: `deleted_at TIMESTAMPTZ`; no `DELETE` on domain rows.

### Communication Model

| Channel | Protocol | When to use |
|---------|----------|-------------|
| External (client → Gateway) | REST / JSON / HTTPS | Browser, API clients, CI integrations |
| Internal synchronous (Gateway → service) | REST / JSON / HTTP (Spring Cloud Gateway routes, a circuit breaker on each route) | Gateway-proxied calls to domain services (registry, ingestion, topology, contract) |
| Internal asynchronous (service → service) | Kafka | Event propagation, decoupled workflows, fan-out |

No service calls another service's database — all cross-service data access goes through the Gateway (REST) or Kafka.

### Messaging

- Apache Kafka for all async event propagation.
- Topic naming: one topic per entity for lifecycle events, `cartogra.{domain}.{entity}.changed`. A topic with a single kind of event keeps `cartogra.{domain}.{entity}.{event}`. See [kafka-topics.md](kafka-topics.md).
- Every Kafka message uses the standard event envelope (`event_id`, `event_type`, `entity_id`, `tenant_id`, `timestamp`, `version`, `correlation_id`, `payload`).
- W3C `traceparent` included as a Kafka header on every producer send.

---

## Data Flow Examples

### Service Registration

```
POST /registry/services (via Gateway)
  → Registry validates + persists
  → Publishes service.registered on cartogra.registry.service.changed
  → Topology consumer adds the graph node
  → Contract consumer updates its service projection
```

### Breaking Contract Change

```
SCM sync or webhook event (raw, no envelope)
  → Ingestion finds the OpenAPI spec of a repository
  → Publishes cartogra.ingestion.spec.discovered
  → Contract stores the version and diffs it against the previous version
  → Breaking-change engine classifies the diff
  → If breaking: Contract sends to the Slack and Teams webhooks of the notification rules directly, with no topic

CI: POST /api/v1/contracts/check (X-Cartogra-Api-Key)
  → Contract diffs the proposed spec against the latest version
  → The GitHub Action fails the PR check if the change is breaking
```

---

## References

- [data-model.md](data-model.md) — per-service table definitions
- [kafka-topics.md](kafka-topics.md) — full topic catalog
- [ADR-0001](../adr/0001-postgresql-over-graph-database.md) — graph storage decision
- [ADR-0002](../adr/0002-scm-provider-abstraction.md) — SCM SPI decision
- [ADR-0024](../adr/0024-gateway-circuit-breaking-via-route-filter-not-restclient.md) — gateway routes with circuit breakers
- [ADR-0032](../adr/0032-production-on-single-node-k3s.md) — production on single-node k3s
