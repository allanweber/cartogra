# Cartogra — Context Map

> Bounded-context relationships across the monorepo, using the project's domain vocabulary.
> Each box is an independent deployable unit with its own schema, ubiquitous language, and lifecycle.

---

## Bounded Contexts

| Context | Module | Status |
|---------|--------|--------|
| **Identity & Access** | `services/gateway` | Live (Phase 0/1) |
| **Service Catalog** | `services/registry` | Live (Phase 0/1) |
| **Ingestion** | `services/ingestion` | Live (Phase 0/1) |
| **Topology** | `services/topology` | Live (Phase 1 complete — backfill, dependency CRUD, graph read; Phase 2 mostly complete — blast radius [2.1], impact panel [2.2], cycles [2.3], SPOFs [2.4], risks [2.5] shipped; performance evidence [2.6] in progress) |
| **Contract** | `services/contract` | Live (Phase 5 — contract store [5.1], diff + timeline [5.2], breaking-change engine [5.3], consumers from the graph [5.4], CI check [5.5], GitHub Action [5.6, `ci-extensions/github-action/`], spec discovery [5.8]) |
| **Intelligence** | `services/intelligence` | Empty directory (Phase 7) |
| **Frontend Shell** | `frontend/` | Partial (Phase 1) |
| **Shared Kernel** | `shared/common` | Live |

---

## Relationship Map

```
┌──────────────────────────────────────────────────────────────────────────┐
│                        External Clients                                  │
│            Browser · CI/CD tools · Third-party integrations              │
└──────────────────────────────┬───────────────────────────────────────────┘
                               │ HTTPS  (JWT cookie / Bearer / API Key)
                               ▼
        ╔══════════════════════════════════╗
        ║    Identity & Access (Gateway)   ║  ← Open Host Service
        ║  Issues JWT · Rate-limits Redis  ║
        ║  Injects X-Tenant-Id · Proxies   ║
        ╚═══════════╤══════════════════════╝
                    │  REST (Spring Cloud Gateway declarative proxy + traceparent)
          ┌─────────┼──────────────────────┐
          │         │                      │
          ▼         ▼                      ▼
  ╔════════════╗  ╔════════════╗   ╔══════════════╗
  ║  Service   ║  ║  Topology  ║   ║   Contract   ║
  ║  Catalog   ║  ║  (Ph. 1-2) ║   ║   (Ph. 5)    ║
  ║ (Registry) ║  ╚═════╤══════╝   ╚══════╤═══════╝
  ╚═════╤══════╝         │                 │
        │                └────────┬────────┘
        │  Kafka                  │  Kafka
        │  (lifecycle events)     │  (graph + contract events)
        └────────────────┬────────┘
                         ▼
                ╔═════════════════╗
                ║  Intelligence   ║  ← Conformist consumer
                ║   (Ph. 7)       ║    (reads from all others)
                ╚═════════════════╝

  ╔═══════════════╗
  ║   Ingestion   ║  ← Separate inbound channel
  ║   (Ph. 0/1)   ║    (SCM webhooks · K8s watch)
  ╚══════╤════════╝
         │  Kafka: service.discovered / ownership.resolved → Catalog
         │  Kafka: spec.discovered → Contract (5.8)
         ▼
  ╔════════════╗
  ║  Service   ║  ← Catalog consumes ingestion events
  ║  Catalog   ║
  ╚════════════╝

  ┌────────────────────┐
  │   Shared Kernel    │  shared/common — zero Spring dependencies
  │  EventEnvelope<P>  │  ApiResponse<T> · ApiError · PageResult<T>
  │  ErrorCodes        │  TenantId · ServiceId · SystemActors
  │  SyncCommandPayload│  UuidV5
  └────────────────────┘
```

---

## Relationship Types (DDD vocabulary)

| Upstream (U) | Downstream (D) | Relationship | Integration point |
|---|---|---|---|
| Identity & Access | Service Catalog | **Open Host Service / Conformist** | Declarative reverse proxy (Spring Cloud Gateway route, circuit-breaker guarded); Gateway forwards `X-Tenant-Id` derived from JWT |
| Identity & Access | Topology | Open Host Service / Conformist | Declarative reverse proxy (`gateway/application.yml`, `Path=/api/v1/topology/**`); backfill, dependency CRUD, graph read, blast radius, cycles, SPOFs, and risks are all live behind it — [1.1]–[1.6], [2.1]–[2.5] |
| Identity & Access | Contract | Open Host Service / Conformist | Declarative reverse proxy (`gateway/application.yml`, `Path=/api/v1/contracts/**`, breaker `contract`) — [5.1]. Live (5.5): an API key with scope `ci:check` (`X-Cartogra-Api-Key`) authenticates only `POST /api/v1/contracts/check`; the gateway finds the key in the registry `api_keys` table and sends role `CI_CHECK` in the internal token |
| Identity & Access | Intelligence | Open Host Service / Conformist | Declarative reverse proxy (Phase 7 — route not yet created) |
| Service Catalog (U) | Topology (D) | **Customer / Supplier** | Live: Kafka `cartogra.registry.service.changed` (`event_type` `service.{registered,updated,deleted}`), consumed by `GraphNodeEventConsumer` to project `graph_nodes` (including `team_id`/`tier`, used for orphan risk and SPOF scoring — ADR-0028). No separate `ownership-changed` topic exists or is needed (ADR-0028 supersedes ADR-0027's plan to add one) |
| Service Catalog (U) | Contract (D) | Customer / Supplier | Live: Kafka `cartogra.registry.service.changed`, consumed by `ServiceEventConsumer`: names and `externalId` from `service.registered`/`updated` (which also apply PENDING discovered specs), and `service.deleted` (soft-deletes the contract, tombstones the service) |
| Service Catalog (U) | Intelligence (D) | Customer / Supplier | Planned, Phase 7: Kafka registry events |
| Ingestion (U) | Service Catalog (D) | **Published Language** | Live today: Kafka `cartogra.ingestion.service.changed`, `ownership.resolved` |
| Ingestion (U) | Contract (D) | Published Language | Live (5.8): Kafka `cartogra.ingestion.spec.discovered`, consumed by `SpecDiscoveredConsumer`. The payload has no service id; Contract resolves the repository through its `services.external_id` projection or Registry `GET /internal/services/by-external-id` (ADR-0018) |
| Topology (U) | Contract (D) | Customer / Supplier | Live (5.4): Kafka `cartogra.topology.dependency.changed` (`dependency.{declared,observed,removed}`, keyed by edge id), sent through Topology's transactional outbox, consumed by `DependencyEventConsumer` into `inbound_edges` to name Consumers |
| Topology (U) | Intelligence (D) | Customer / Supplier | Planned, deferred to Phase 7 per roadmap 3.5 — exact topic names TBD, see `docs/roadmap.md` Phase 7 |
| Contract (U) | Intelligence (D) | Customer / Supplier | Planned, Phase 7 — no topic names committed yet in `docs/roadmap.md` |
| Shared Kernel | All JVM modules | **Shared Kernel** | Gradle dep `:shared:common` |

**Breaking-check notifications (5.7).** Contract sends to Slack, Teams, and email from one Notification Rule per tenant and an optional Service scope. A breaking check returns before delivery starts on a virtual thread. Contract calls the providers directly and records each delivery attempt. No Kafka topic carries a check result or a delivery attempt.

**Observed dependencies (Phase 3) no longer route through Ingestion.** Earlier drafts of this map had
Ingestion publish `cartogra.ingestion.dependency.observed` for Topology to consume. The current plan of
record has the customer send OTLP/HTTP to the gateway (`POST /api/otlp/v1/traces` with a `spans:write` key, 5.9,
ADR-0035). The gateway sets the tenant from the key, keeps only the allowlisted attributes, and produces to
`cartogra.observability.spans`, consumed by Topology's own `OtelSpanWorker`. Path: customer → gateway → Kafka →
Topology. The collector and Ingestion are not in that path.

**Orphan-risk ownership source, resolved (ADR-0028).** ADR-0027 originally proposed Registry publishing a new
`cartogra.registry.service.ownership-changed` topic for this. `docs/roadmap.md` 3.4 instead described Topology
consuming the already-existing `cartogra.ingestion.ownership.resolved` topic "without a registry round-trip."
Neither was built: by the time 2.4/2.5 (SPOFs, Risks) shipped, `graph_nodes.team_id` was already live via the
general `cartogra.registry.service.{registered,updated}` lifecycle sync (`GraphNodeEventConsumer`) — Registry's
`assignOwner` already publishes `service.updated` on every ownership change, manual or CODEOWNERS-driven.
ADR-0028 supersedes ADR-0027 on this basis; `#122` (roadmap 3.4) was rescoped to the CODEOWNERS → team mapping
that makes `ownership.resolved` actually assign owners in Registry.

**Anti-corruption layer notes:**
- Gateway strips any client-supplied `X-Tenant-Id` / `X-User-Id` before forwarding — protecting all downstream contexts from tenant spoofing.
- Each Kafka consumer extracts `traceparent` via `W3CTraceContextPropagator` — trace context never bleeds across context boundaries unintentionally.
- Cross-context references store IDs only (e.g. Topology stores `source_service_id` as a UUID, never a hydrated `Service` object from the Catalog context).
- Exception: Topology mirrors `team_id` from Registry's existing `service.{registered,updated}` lifecycle sync solely to flag orphan risk on `/v1/risks` (live since 2.4/2.5 — ADR-0028, superseding ADR-0027; see the note above) — a narrow, documented deviation, not a general hydration path.

---

## Data Sovereignty

Each bounded context owns its own Postgres schema (same `cartogra` database, one schema per service via
`currentSchema=<service>` in each `application.yml`). No cross-service joins allowed. Every schema's Flyway
history table is simply `flyway_schema_history` — scoping comes from the schema, not a suffixed table name.

| Context | Database schema | Flyway history table |
|---|---|---|
| Identity & Access | Reads the `registry` schema's tables directly (shared DB, Phase 0 compromise) — owns no migrations itself | — |
| Service Catalog | `registry` | `flyway_schema_history` (in `registry`) |
| Ingestion | `ingestion` | `flyway_schema_history` (in `ingestion`) |
| Topology | `topology` — already dedicated, not a future-phase item; `dependencies`, `dependency_drifts`, `dependency_graph_edges` MV exist there today | `flyway_schema_history` (in `topology`) |
| Contract | `contract` | `flyway_schema_history` (in `contract`) |
| Intelligence | Not created yet (Phase 7) | — |

> **Phase 0 compromise**: Gateway reads the `registry` schema's `users`, `tenants`, `refresh_tokens`, and `tenant_oidc_configs` tables directly. This avoids a premature auth microservice. Tracked in ADR-0010.

---

## Telemetry Terms

Cartogra has two types of telemetry. Do not mix them.

| Term | Meaning |
|---|---|
| **Self-telemetry** | The traces, metrics, and logs that Cartogra and its cluster make about themselves: the services, Kafka, Postgres, Valkey, k3s, and the node. It is operational data. It can leave Cartogra to an external monitoring service. |
| **Tenant span** | A span that a tenant sends to Cartogra (OTLP intake, ADR-0035). It is customer data and an input to Topology. It never leaves Cartogra as telemetry. |

Cartogra also catalogs itself as a tenant. The collector sends a copy of each self-telemetry span to the OTLP intake of that tenant. Inside Cartogra, that copy is a tenant span of the Cartogra tenant.

---

## Event Flow Summary

```
SCM / K8s ──► Ingestion ──Kafka──► Service Catalog ──Kafka──► Topology ──Kafka──► Intelligence
                    │                                    │
                    └──────────────────────────Kafka──► Contract ──Kafka──► Intelligence
```

Live: Ingestion → Service Catalog, Ingestion → Contract (`spec.discovered`), Service Catalog → Topology and
Contract (`service.changed`), Topology → Contract (`dependency.changed`). Intelligence is planned and has no code.
Topic list: [`docs/architecture/kafka-topics.md`](docs/architecture/kafka-topics.md).

---

## See Also

- `services/gateway/CONTEXT.md` — Identity & Access context
- `services/registry/CONTEXT.md` — Service Catalog context
- `services/ingestion/CONTEXT.md` — Ingestion context
- `services/topology/CONTEXT.md` — Topology context (Phase 1 complete, Phase 2 mostly complete)
- `services/contract/CONTEXT.md` — Contract context (5.1 store, 5.2 diff, 5.4 consumers live)
- `services/intelligence/CONTEXT.md` — Intelligence context (planned)
- `frontend/CONTEXT.md` — Frontend Shell context
- `shared/common/CONTEXT.md` — Shared Kernel
- `docs/architecture/kafka-topics.md` — full topic catalog
- `docs/architecture/data-model.md` — per-service table definitions
