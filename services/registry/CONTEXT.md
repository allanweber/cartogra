# Service Catalog Context — Registry

**Service**: `services/registry` · Port `8081` · Phases 0–5 · **Live**

---

## Purpose

The Registry is Cartogra's source of truth for the service estate. It owns every **Service** and **Team** record, tracks full mutation history, publishes lifecycle events to the rest of the platform, and consumes discovery events from the Ingestion context to auto-populate the catalog.

> **SCM Connection moved.** Earlier revisions of this doc listed `ScmConnection` as a Registry aggregate. It is now owned entirely by `services/ingestion` (`scm_connections` table, `ScmConnectionService`) — Registry has no SCM Connection code, table, or endpoint.

---

## Ubiquitous Language

| Term | Meaning in this context |
|---|---|
| **Service** | A deployable unit tracked in the catalog (microservice, job, library, or infra component) |
| **Team** | An ownership group; owns one or more Services |
| **Orphan** | A Service with no Team assigned |
| **History / Snapshot** | An append-only record of every state a Service has been in; supports point-in-time queries |
| **Health Status** | Current runtime health of a Service: `HEALTHY`, `DEGRADED`, `UNHEALTHY`, `UNKNOWN` |
| **Tier** | Criticality classification of a Service: `CRITICAL`, `STANDARD`, or `EXPERIMENTAL`. Governs incident response priority and change-management strictness |
| **Tags** | Operational or business labels on a Service (e.g. `pci-scope`, `payment`). Free-form; distinct from `techStack` which identifies technologies used |
| **SLA Target** | Numeric uptime percentage a Service commits to (e.g. `99.9`). Human-declared; not yet computed by the platform |
| **Discovery** | Automatic creation or update of a Service record from an external signal (SCM scan, K8s watch) |
| **External ID** | The provider-scoped stable key used for upsert deduplication (`tenant_id + external_id` UNIQUE) |
| **Source** | How a Service was discovered: `scm`, `k8s`, or `manual` |
| **Ownership Resolution** | Assigning a Team to a Service based on CODEOWNERS or K8s namespace labels |
| **Team Member** | A tenant User attached to a Team via `team_members` (any tenant role — VIEWER/MEMBER/ADMIN — is eligible). All members of a Team are equal; there is no distinguished lead |
| **Team management** | Mutating a Team's own state: rename, delete, add/remove members. Gated to ADMIN or an existing member of that Team; creating a new Team is ADMIN-only (a new Team has no members yet). Distinct from editing the Services a Team owns |
| **Audit Event** | An immutable record that something changed in a Tenant: what (entity type + id), which action, who (the Actor), when, and the details. Covers changes from every context, not just the Service Catalog. Shown to users as the Timeline and as recent activity |
| **Actor** | Who caused an Audit Event: a `user` (a human User) or `system` (discovery, sync, observed traffic, drift detection — no User behind it) |
| **API Key** | A named, tenant-scoped secret for machine callers (CI). Stored only as a hash with a display prefix; the full key is shown once at creation. **Active** until it is revoked or its optional expiry passes; then **Revoked** or **Expired**, and it never authenticates again |
| **Key Scope** | One permission an API Key carries, for example `ci:check`. A key reaches only the endpoints that its scopes allow |

---

## Core Responsibilities

1. **Service CRUD** — create, read, update, soft-delete; name UNIQUE per tenant (case-insensitive)
2. **Team management** — CRUD for Teams, including membership (`team_members`)
3. **History** — snapshot saved on every mutating operation; point-in-time retrieval
4. **Orphan detection** — list Services with `team_id IS NULL`
5. **Discovery upsert** — idempotent create-or-update keyed on `(tenant_id, external_id)`
6. **Ownership assignment** — auto-assign Team when exactly one match (ADR-0015); manual override always wins
7. **Lifecycle events** — publish `service.registered`/`updated`/`deleted` and `team.created`/`updated`/`deleted` to Kafka
8. **Plan limits** — expose per-tenant service/team plan limits to other services (`/internal/plan-limits`)

---

## Domain Model

```
Tenant ──< Team ──< Service
Team ──< TeamMember ──> User   (child of Team aggregate; user_id references Gateway's User by ID only)
Service ──< ServiceSnapshot   (append-only history)
Service ──> Team               (team_id FK, nullable — orphan when NULL)
```

**Aggregates** (Spring Data JDBC — one Repository per aggregate root):

| Aggregate root | Entity | Table |
|---|---|---|
| `Service` | `Service` record | `services` |
| `Team` | `Team` record; `TeamMember` is a child entity saved through the `Team` root | `teams`, `team_members` |
| `ApiKey` | `ApiKey` record (5.5); `ApiKeyScope`, `ApiKeyStatus`; status derived from `revoked_at` / `expires_at` | `api_keys` |

**Authorization model**: service edit (`PUT /services/{id}`) and team management (rename/delete/add-member/remove-member) are both checked live against `team_members` on each request — ADMIN always passes; otherwise the requester must be a member of the Team in question. Orphan services (`team_id IS NULL`) have no owning Team, so only ADMIN can edit them. No role is baked into the JWT for this (see ADR-0025, supersedes ADR-0022).

**Value objects / supporting types**:
- `ServiceHealthStatus` enum: `HEALTHY`, `DEGRADED`, `UNHEALTHY`, `UNKNOWN`
- `ServiceSnapshot` record: full service row + changed_by + changed_at

**Discovery fields on `Service`** (part of `V005__create_services.sql`): `external_id`, `connection_id`, `source`, `repository_ref`, `k8s_cluster`, `k8s_namespace`, `k8s_deployment`, `health_endpoint`, `last_commit_at`, `last_commit_sha`

---

## Domain Services

No `*UseCase`/`*UseCaseImpl` layer — one `@Service` class per domain concept in `domain/`, called directly by the controllers (see `.claude/rules/backend.md` — Application Layering).

| Service class | Key methods | Notes |
|---|---|---|
| `ServiceService` | `create`, `update`, `delete`, `get`, `list`, `detectOrphans`, `assignOwner`, `history`, `historyAt`, `listTechStacks`, `countByConnectionId`, `upsertDiscovered`, `resolveOwnership` | Every mutating method saves a history snapshot and publishes the matching lifecycle event (`create`/`update`/`delete` directly; `upsertDiscovered` publishes `registered` on first insert, `updated` on a changed re-sync, nothing when the diff is a no-op; `resolveOwnership` publishes transitively via `assignOwner`) — this is what lets Topology's `GraphNodeEventConsumer` project discovered services into `graph_nodes`, not just manually-created ones. `upsertDiscovered`/`resolveOwnership` are invoked from the Kafka consumers below, not from HTTP |
| `TeamService` | `create`, `update`, `delete`, `get`, `list`, `addMember`, `removeMember`, `listMembers`, `myTeamIds` | `create`/`update`/`delete` publish `team.created`/`updated`/`deleted` |
| `ServiceHealthService` | health probing | Backs `HealthProbeScheduler` |
| `ApiKeyService` | `create`, `list`, `revoke` (5.5) | ADMIN only for `create`/`revoke`. `create` makes `cgk_` + 32 random bytes (base64url), stores the SHA-256 hex and the prefix, and counts active keys against `max_api_keys` under an advisory lock (402 `PLAN_LIMIT_EXCEEDED`). `create` and the first `revoke` write an `api_key` audit event (hidden from guests, no key or hash); a second revoke is a no-op |
| `PlanLimitService` | plan-limit checks | Backs `/internal/plan-limits`; advisory-lock guarded against TOCTOU |

---

## Inbound Ports (API)

All require header `X-Tenant-Id` (injected by Gateway). All responses use `ApiResponse<T>` envelope.
The service's own `server.servlet.context-path` is `/api/v1/registry` — paths below are relative to that
(e.g. `POST /services` is `POST /api/v1/registry/services` behind the Gateway route `Path=/api/v1/registry/**`).

| Method | Path | Service method |
|---|---|---|
| POST | `/services` | `ServiceService.create` |
| GET | `/services` | `ServiceService.list` |
| GET | `/services/counts-by-connection` | `ServiceService.countByConnectionId` |
| GET | `/services/tech-stacks` | `ServiceService.listTechStacks` |
| GET | `/services/orphaned` | `ServiceService.detectOrphans` |
| GET | `/services/{id}` | `ServiceService.get` |
| PUT | `/services/{id}` | `ServiceService.update` |
| DELETE | `/services/{id}` | `ServiceService.delete` |
| PATCH | `/services/{id}/owner` | `ServiceService.assignOwner` |
| DELETE | `/services/{id}/owner` | `ServiceService.assignOwner` (unassign) |
| GET | `/services/{id}/history` | `ServiceService.history` / `historyAt` |
| POST/GET/GET·`/mine`/GET·`{id}`/PUT·`{id}`/DELETE·`{id}` | `/teams` | Team CRUD — `TeamService` |
| PUT | `/teams/{id}` | `TeamService.update` — saves the whole team in one request: `{name, serviceIds, memberIds}`, all required; the lists are the full desired sets. Ownership goes through `ServiceService.setTeamServices`. A fixed number of queries, whatever the number of changes |
| GET/POST·`/members`/DELETE·`/members/{memberUserId}` | `/teams/{id}/members` | Team membership — `TeamService` |
| GET/POST·`/api-keys`/DELETE·`/api-keys/{id}` | `/api-keys` | `ApiKeyService` (5.5) — list (all roles, `PageResult`, no key or hash), create (ADMIN, 201 with the key one time), revoke (ADMIN, 204, idempotent; unknown or other-tenant key → 404 `API_KEY_NOT_FOUND`) |
| GET | `/internal/plan-limits/{tenantId}` | `PlanLimitInternalController` → `PlanLimitService` |
| POST | `/internal/services/access` | `ServiceAccessInternalController` → `ServiceService.checkAccess` (one query) — body `{tenantId, userId, serviceIds[]}` (max 100 ids), returns `{serviceId: boolean}` per id. Tenant-scoped — unknown/cross-tenant/orphan-team resolves to `false`, never an error. Backs Topology's declared-dependency authorization check (Topology issue [1.2]) |
| POST | `/internal/services/names` | `ServiceNamesInternalController` → `ServiceService.findNames` — body `{tenantId, serviceIds[]}` (1–100), returns `{serviceId: name}` from one query. Tenant-scoped; unknown/deleted/cross-tenant ids are left out. Backs Contract's name lookup for services it has no name for (5.2) |

There is no `/scm-connections` endpoint in this service — see the SCM Connection note above.

---

## Outbound Ports (Dependencies)

| Dependency | Type | Purpose |
|---|---|---|
| PostgreSQL | Spring Data JDBC + `NamedParameterJdbcTemplate` | All service, team, history reads/writes |
| Kafka | `KafkaTemplate` | Publish service + team lifecycle events |

---

## Kafka

**Produced:**

| Topic | Trigger |
|---|---|
| `cartogra.registry.service.changed` | Every service lifecycle event, keyed by service id; `event_type` `service.registered` (created, manual or discovered), `service.updated` (mutated), `service.deleted` (soft-deleted) |
| `cartogra.registry.team.changed` | Every team lifecycle event, keyed by team id; `event_type` `team.created`, `team.updated` (renamed), `team.deleted` |

`cartogra.registry.sync.command` is **not** produced here despite the `registry.` prefix — it is produced and
consumed entirely within `services/ingestion` (`SyncCommandProducer` → `SyncCommandConsumer`), triggered by an
SCM Connection created/synced there. See `docs/architecture/kafka-topics.md`.

**Consumed:**

| Topic | Consumer class | Method invoked |
|---|---|---|
| `cartogra.ingestion.service.changed` | `RegistryServiceDiscoveryConsumer` | By `event_type`: `service.discovered` → `ServiceService.upsertDiscovered`; `service.removed` → `removeFromCluster`; `service.resynced` → `reconcileCluster` (rows of the cluster not in the set and not changed after `observedAt` lose `k8s_cluster`/`k8s_namespace`/`k8s_deployment`/`health_endpoint`, health becomes `UNKNOWN`; the row and its owner stay) |
| `cartogra.ingestion.ownership.resolved` | `OwnershipResolvedConsumer` | `ServiceService.resolveOwnership` (service by external id, else repo-URL suffix; handles matched to teams by slug; assign when exactly one distinct team matches; never overrides an existing owner) |
| `cartogra.platform.audit.recorded` | `AuditRecordedConsumer` | `AuditEventService.recordPublished` (insert into `audit_events`, ignored on a repeated `event_id`) |

---

## Database (Flyway V001–V020)

| Version | Description |
|---|---|
| V001 | `tenants` table |
| V002 | `teams` table |
| V003 | `users` table (auth data, owned by Gateway semantically) |
| V005 | `services` table (includes the discovery fields — `external_id`, `connection_id`, `source`, etc. — from day one) |
| V006 | `services_history` table |
| V008 | `refresh_tokens` table |
| V009 | `tenant_oidc_configs` table |
| V010 | `billing_plans` table |
| V011 | Add `plan_id` to `tenants` |
| V012 | `team_members` table |
| V013 | Add `max_teams` to `billing_plans` |
| V014 | `invitations` table |
| V015 | Add `disabled_at` to `users` |
| V016 | Rotate refresh tokens in place |
| V017 | `audit_events` table — append-only audit trail for every service (ADR-0017); also written by Gateway |
| V020 | `api_keys` table (5.5) — RLS `ENABLE` + `FORCE` + `tenant_isolation`; the gateway reads it by `key_hash` and writes `last_used_at` |

V004 and V007 are gaps in the sequence — no migration with those numbers exists in this service (nothing to restore; Flyway only requires versions to be increasing, not contiguous). Neither `scm_connections` nor `scm_webhooks` live here — both moved to `services/ingestion`.

Flyway history table: `flyway_schema_history_registry`

---

## Context Relationships

| Neighbour | Relationship | Notes |
|---|---|---|
| Identity & Access (Gateway) | Conformist ← Open Host Service | Receives proxied requests with `X-Tenant-Id` already validated |
| Ingestion | Downstream ← Upstream (Published Language) | Consumes `service.discovered` and `ownership.resolved` events |
| Topology | Upstream → Downstream (Customer/Supplier) | Produces registry lifecycle events; Topology builds graph from them. Also serves Topology's synchronous `POST /internal/services/access` membership check for declared-dependency authorization (direct service-to-service, bypasses the Gateway) — [1.2] |
| Contract | Upstream → Downstream | Produces `service.deleted` (consumer matrix cleanup) |
| Intelligence | Upstream → Downstream | Produces registry events; Intelligence builds health baselines |
| Shared Kernel | Shared Kernel | `EventEnvelope`, `ApiResponse`, `SyncCommandPayload`, `ErrorCodes` |

---

## Key Files

| Path | Role |
|---|---|
| `src/main/java/.../api/` | `ServiceController`, `TeamController`, `PlanLimitInternalController`, `GlobalExceptionHandler` |
| `src/main/java/.../api/dto/` | Request/response records (`static from(domain)` mapping on each response) |
| `src/main/java/.../domain/` | `Service`, `Team`, `TeamMember` records; `ServiceService`, `TeamService`, `ServiceHealthService`, `PlanLimitService`; `domain/event`, `domain/exception` |
| `src/main/java/.../repository/` | `ServiceRepository`, `TeamRepository`, `ServiceHistoryRepository`, `PlanLimitRepository`, `AdvisoryLockRepository` (port interfaces) + `ServiceFilter` |
| `src/main/java/.../infrastructure/jdbc/` | `JdbcServiceRepository`, `JdbcTeamRepository`, `JdbcServiceHistoryRepository`, `JdbcPlanLimitRepository`, `JdbcAdvisoryLockRepository` |
| `src/main/java/.../infrastructure/kafka/` | `ServiceLifecycleEventProducer`, `TeamLifecycleEventProducer`, `RegistryServiceDiscoveryConsumer`, `OwnershipResolvedConsumer` |
| `src/main/resources/db/migration/` | V001–V015 Flyway scripts (see table above) |
| `src/main/resources/application.yml` | DB, Kafka, OTel config; `server.servlet.context-path: /api/v1/registry` |

---

## ADRs

- ADR-0009 — Spring Data JDBC (no JPA/Hibernate)
- ADR-0015 — CODEOWNERS → auto-assign team_id when exactly one team matches; ambiguous/no-match → log WARN, skip
- ADR-0017 — Audit events ownership port (`AuditEventPort` in `shared:common`; topic `cartogra.platform.audit.recorded`; Phase 4)
- ADR-0021 — Service discovery upsert keyed on `(tenantId, externalId)`
- ADR-0022 — `TEAM_OWNER` enforced tenant-wide (superseded by ADR-0025)
- ADR-0025 — Live `team_members` check replaces the `TEAM_OWNER` role
