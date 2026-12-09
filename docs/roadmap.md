# Cartogra — Product Roadmap

> **Plan of record.** First written 2026-08-18 against commit `d6922fa`. The old execution checklist is in the
> git history.

---

## Where we are (2026-12-02)

| Area | State |
|---|---|
| Gateway, Registry, Ingestion | Live: auth, catalog, SCM and Kubernetes discovery, ownership, audit trail, guest mode |
| Topology | Live: dependency graph, blast radius, SPOF, observed edges from OTel spans, drift |
| Contract | Live (Phase 5 DONE, 2026-12-02): store, diff, breaking-change engine, spec discovery, consumers, CI check, GitHub Action, notifications, trusted OTLP intake. Gate record: `plans/038-phase-5-gate/record.md`. Follow-ups: Phase 5.1 |
| Live SCM | Phase 6: webhook receiver exists (full sync on each event); no UI, no App, no SCM removal |
| Intelligence | Phase 7: no code |
| Production | `cartogra.dev`, single-node k3s (ADR-0032) |
| Self-monitoring | Grafana Cloud (8.6 pulled forward, ADR-0036, plan 039): traces, metrics, logs, 3 dashboards, 10 alert rules by email. The in-cluster `alerting` chart is removed |

---

## Rules this roadmap follows

The old checklist broke each of these; that is why it stopped being usable.

1. **Linear.** A phase depends only on phases before it. No story references a later phase.
2. **One vertical per story.** API + UI + tests + OpenAPI ship together, or the story is not done.
3. **No screen ships on mock data.** A story that adds a screen removes its `MOCK_*` import.
4. **No topic without a consumer.** Producers are written when the consumer exists, not before.
5. **No story on data that does not exist.** If a story needs a column, an API, or an event that is not implemented, the story that creates it comes first — explicitly.
6. **Content is listed, never gating.** Every phase names the posts worth writing when it ships — as many as the work earns, sometimes none. They sit outside the gate checklist and never block a release.
7. **Done means demoable.** Every phase ends with a scripted demo a stranger could follow.

### Definition of done

**Every story, before it merges:**

- **Seed data.** A story that needs data to be demoable extends `infra/k8s/guest-demo.sql` (3.2) and says so in its roadmap item. The old `*Halcyon test:*` lines are history: the Halcyon seed and `pnpm halcyon verify` were removed in plan 040.
- `/code-review` on the story's diff — every correctness finding fixed, or answered in the PR with a reason.
- `/security-review` on the same diff — anything above informational fixed before merge, or recorded as an accepted risk naming the compensating control.

**Every phase, before its gate closes:**

- `/impeccable audit` over every screen the phase created or changed. A phase that touched no UI records that fact rather than skipping silently.
- `/improve` (shadcn) over the services the phase touched. Its plans get triaged into fix-now / next-phase / won't-do — filed and forgotten does not count as run.
- `/improve-codebase-architecture` over the same scope. Architectural findings are fixed, or written up as an ADR that says why not.

**Tooling provenance**, so these gates are reproducible by anyone:

| Skill | Where it comes from |
|---|---|
| `/code-review`, `/security-review` | Ship with Claude Code — nothing to install |
| `/improve` | shadcn's skill — the `.claude/skills/improve` link was removed in `eb74504`, so re-add it via `npx skills add shadcn/improve` (README) |
| `/impeccable`, `/shape` | External: `npx impeccable install`, pinned version in `CONTRIBUTING.md` |
| `/improve-codebase-architecture` | External (mattpocock), pinned version in `CONTRIBUTING.md` — run before use |

---

## ✅ Phase 0 — Make the repo honest DONE

Phases 0–4 are done. Each line below is the item title only; the detail is in `plans/` and the git history.


No user-facing value. It exists because the next phases are unverifiable without it.

- [x] **0.1 — Topology enters CI.**
- [x] **0.2 — Topology test harness.**
- [x] **0.3 — Restore the decision record.**
- [x] **0.4 — Docs match code.**
- [x] **0.5 — Retire the old checklist.**
- [x] **0.6 — Make the gate tooling installable.**

**Worth writing about**

- *Your backlog is lying to you* — auditing an LLM-written roadmap against the code: items already shipped still open, stories citing APIs that were never written. (article)
- Deleting ADRs breaks more than docs: 40 dangling references and public posts pointing at files that no longer exist. (short post)

---

## ✅ Phase 1 — See the map DONE

**Goal:** a user can express and see how their services connect. This is the first time Cartogra does something a catalog cannot.

- [x] **1.1 — Graph nodes projected from the registry.**
- [x] **1.2 — Declared dependencies.**
- [x] **1.3 — Graph read API.**
- [x] **1.4 — Graph page.**
- [x] **1.5 — Dependencies on the service page.**
- [x] **1.6 — `docs/api/topology.openapi.yaml`**

**Demo:** register three services, draw two edges, open `/graph`, click a node, see its neighbours.

**Worth writing about**

- Building a read model from Kafka events instead of calling the owning service synchronously. (article)
- UUIDv5 plus a dedupe table: making a projection survive replay. (thread)
- A force-directed graph in plain D3, and why we did not reach for Cytoscape. (short post + clip)

---

## ✅ Phase 2 — Answer impact questions DONE

**Goal:** the graph stops being a picture and starts making decisions. This is the "seconds, not hours" promise in `PRODUCT.md`.

- [x] **2.1 — Blast radius.**
- [x] **2.2 — Impact panel + on-graph highlight.**
- [x] **2.3 — Cycles.**
- [x] **2.4 — Single points of failure.**
- [x] **2.5 — Risks page.**
- [x] **2.6 — Performance evidence.**

**Demo:** "if payments-api goes down, what breaks?" answered in one click, with the owning teams listed.

**Worth writing about**

- Blast radius in one recursive CTE: the SQL, the cycle guard, the depth cap. (deep dive)
- Materialized view + advisory lock + debounce: refreshing a graph without stalling writers. (article)
- A SPOF score is a heuristic, not a fact — so publish the threshold in the API response. (short post)
- 60-second clip: click a service, see what breaks. (video)

---

## ✅ Phase 3 — The map maintains itself DONE

**Goal:** remove manual upkeep — the reason internal service catalogs die.

- [x] **3.1 — Observed edges from traces.**
- [x] **3.2 — Halcyon Pay seed.** Changed by plan 040: the seed package, the 21 fake services, and the traffic generator are removed. The guest demo is now one SQL file, `infra/k8s/guest-demo.sql`, and a daily workflow runs it again.
- [x] **3.3 — Drift detection.**
- [x] **3.4 — CODEOWNERS team mapping (orphan risk from ownership events).**
- [x] **3.5 — Topology events.** Deferred: `dependency.*` moved to 5.4, `drift.detected` to 6.7.
- [x] **3.6 — Unresolved span services.**
- [x] **3.7 — Messaging and DB edges.**

**Demo:** open the Cartogra tenant, watch an edge appear on the graph that nobody declared, resolve the drift.

**Worth writing about**

- Declared versus observed dependencies: the gap between them *is* the product. (article)
- Turning OTel spans into graph edges: peer resolution, sampling, and what you deliberately throw away. (deep dive)
- Drift as a workflow, not an alert. (short post)
- An ADR reversed before it was built: ADR-0027 to ADR-0028. (short post)
- Kafka edges join on the topic name, and never forget. (short post)

---

## ✅ Phase 4 — A product a stranger can try DONE

**Goal:** the first public artifact. Moved forward from the old plan's Phase 5 — nothing is validated until someone outside can click it. It runs on k3s with 8.1's Helm charts pulled in (ADR-0030). Plan: `plans/021-phase4-public-demo.md`.

- [x] **4.1 — Audit trail.**
- [x] **4.2 — Dashboard on real data.**
- [x] **4.3 — Guest read-only mode.** Changed by plan 040: guests browse the static data of `infra/k8s/guest-demo.sql`. No Halcyon workload runs in the cluster.
- [x] **4.4 — Collector in the deployable compose.**
- [x] **8.1 — Helm charts (pulled forward from Phase 8).**
- [x] **4.5 — One public environment.**

**Demo:** send someone a link. They browse Halcyon Pay, run a blast radius, and cannot change anything.

**Worth writing about**

- A cross-service audit trail through one port and one topic — no shared table. (article)
- Guest mode without an anonymous auth path. (short post)
- Seed data as product storytelling: designing a fake company that shows real value. (article)
- The demo link itself, with the three questions it answers. (launch-ish post)
- Why the core stays Apache 2.0, and where the money comes from (ADR-0031). (article)
- We called it a demo, so we accepted demo risks: production on one node (ADR-0032). (article)

---

## ✅ Phase 5 — Change safety: contracts DONE

**Goal:** the second product pillar — catch breaking API changes before merge. Start with the smallest loop that a CI pipeline can block on. OpenAPI 3.x only; AsyncAPI is a candidate story once a user brings an AsyncAPI spec.

Stories are listed in execution order; numbers are kept stable for their issues, so 5.10 runs first and 5.8 runs after 5.3.

- [x] **5.10 — One topic per entity.** Lifecycle events of one entity share one topic, keyed by entity id, with the event in the envelope's `event_type` — Kafka orders only within a topic, so an `updated` can no longer be read after its `deleted`. Registry's `service.{registered,updated,deleted}` become `cartogra.registry.service.changed`, and `team.{created,updated,deleted}` become `cartogra.registry.team.changed`; topology's `GraphNodeEventConsumer` and its DLQ move with them. Cut over in one deploy, old topics deleted. The naming rule becomes `cartogra.{domain}.{entity}.changed` for lifecycle events (`backend.md`, `patterns.md`, `kafka-topics.md`); single-event topics (`audit.recorded`, …) keep their names. Later, plan 030 moved `ingestion.service.discovered` to `cartogra.ingestion.service.changed` (`service.{discovered,removed,resynced}`); the old topic is deleted. Runs before 5.1 so contract's consumer is written once, against the new topic.
  *Halcyon test:* ✅ `verify` unchanged: graph nodes still appear after `load`, now through the new topic.
- [x] **5.1 — Contract store.** Contract service skeleton + `api_contracts` (one per service), `contract_versions` (`contract_checks` moved to 5.5, where its writer and 5.3's `changes[]` shape exist). `POST /v1/contracts` and `/versions` parse and validate OpenAPI 3.x, canonicalize, store `spec_hash`. Invalid specs return envelope errors. New-service plumbing in the same story: gateway `contract` route + same-named circuit breaker, Helm subchart + umbrella entry, compose service, contract steps enabled in `ci.yml`/`ci-full.yml`. Writes are `@PreAuthorize`-guarded and added to the 4.3 guest-403 IT; every contract write publishes `cartogra.platform.audit.recorded` (ADR-0017). Consumes `cartogra.registry.service.changed` (5.10) and, on `event_type = service.deleted`, soft-deletes that service's contract and versions, idempotently.
  *Halcyon test:* ❌ repos hold one `openapi.yaml` each; needs a second version of one spec (`repos` push of v2).
- [x] **5.2 — Diff + timeline.** `GET /v1/contracts` (paginated) and `/versions/{v}/diff` returning a structured diff against the previous version. Contract list + side-by-side diff + version timeline in the UI, no compatibility status yet (5.3 adds it); `contracts.tsx` drops `MOCK_CONTRACTS`.
  *Halcyon test:* ❌ same as 5.1: a v1 → v2 pair for the diff and timeline.
- [x] **5.3 — Breaking-change engine.** Own rule engine, direction-aware: removed path or operation; removed response field; field or parameter type change; new required request field or parameter; enum value removed from a request or added to a response. Result is binary — `breaking` | `compatible` — as `is_breaking` + `changes[]`. Adds the status badge and filter to the contract list. Golden tests over compatible and breaking pairs, including request-vs-response cases of the same change.
  *Halcyon test:* ✅ `pnpm halcyon load --breaking` publishes ledger-service v3 (one v1 path removed, a required `currency` query parameter added); `pnpm halcyon verify --breaking` asserts v3 is breaking with `path-removed` and `parameter-required-added`, v2 is compatible (`path-added`), and `?status=breaking` lists ledger-service.
- [x] **5.8 — Spec discovery.** Ingestion publishes `cartogra.ingestion.spec.discovered` after each sync, with no `service_id`: ingestion cannot know it (Registry makes random ids keyed by `external_id`, ADR-0021). Contract resolves the repository to a service through its `services.external_id` projection or a Registry lookup, keeps a spec that comes before its service as PENDING, and skips a spec only when it equals the last spec seen for `(tenant_id, repository_full_name, file_path)` (a revert publishes again), into 5.1 (ADR-0018, amended). Runs before 5.5 so a merged change becomes the next baseline without a manual `POST /versions`. Admins add custom probe paths in Settings → SCM Configuration.
  *Halcyon test:* ✅ `verifySpecDiscovery`: with an SCM connection, each seed service has a contract, and each service with no manual seed versions has a `source=discovery` version; with no SCM connection it prints SKIP.
- [x] **5.4 — Consumers from the graph.** No manual consumer table: affected consumers are the services with inbound declared or observed edges to the contract's service. Topology publishes `dependency.{declared,observed,removed}` on one topic, `cartogra.topology.dependency.changed`, keyed by edge id (5.10's rule; pulled forward from 7.7; contract is the consumer, so rule 4 holds); contract projects them into a local inbound-edge table (`inbound_edges`), idempotent on edge id. Topology writes them through a transactional outbox in `shared/web`, and a one-time migration backfilled the edges that existed before the topic. A Consumer is a live `http` or `grpc` edge; kafka and db edges do not call the API. Surfaced in contract detail and feeding `affected_consumers`. Endpoint-level matching (which consumer calls which path) is 6.6.
  *Halcyon test:* ✅ `verify` checks it: the 43 declared edges give each contract its consumers (`ledger-service` has 12).
- [x] **5.5 — CI check.** Tenant API keys (hashed, scoped, create/revoke audited; the migration lands in the **registry** schema — the gateway has no Flyway setup today, contrary to the old plan) + `POST /v1/contracts/check` authenticated by `X-Cartogra-Api-Key` with scope `ci:check`. Body `{service, spec}` (service id or slug); diffs the candidate against the latest stored version and returns `{is_breaking, changes[], affected_consumers[]}`; records a `contract_checks` row (table created in this story), never creates a version; 404 when the service has no baseline. API key management page replaces the "coming soon" stub.
  *Halcyon test:* ✅ `verify` posts the `--breaking` spec to `/v1/contracts/check` and asserts `is_breaking` and the consumers named.
- [x] **5.6 — GitHub Action.** One CI integration, published under `ci-extensions/`, blocking on breaking changes. Azure Pipelines only when a user asks for it. The Action is `ci-extensions/github-action/`, with a Marketplace copy `allanweber/cartogra-contract-check` synced by the tag `action-vX.Y.Z` (ADR-0033). The Halcyon GitHub mirror gets the workflow. Correction for the Halcyon test: under the 5.3 rules a removed request field is compatible, so the test pull request removes a response field or a path.
  *Halcyon test:* ✅ on `Halcyon-cartogra/ledger-service`, a PR that removes a path fails the Action (1 breaking change, 12 affected consumers), and a PR that adds a path passes.
- [x] **5.7 — Notifications on breaking checks.** Contract owns `notification_rules` + `notification_log` and sends to Slack, Teams, and email from one tenant rule with an optional Service scope. A breaking check returns before a virtual thread sends to every matching enabled rule. Each try writes a log row, with three tries and waits of 1 s and 2 s. Slack and Teams receive one text payload; Contract sends email directly to Resend. Rule changes are audited with no destination value. The settings page replaces the notifications stub with rules, attempts, and a test button. No Kafka topic carries a check result.
  *Halcyon test:* n/a: needs a real Slack webhook; an IT covers delivery against a stub server.
- [x] **5.9 — Trusted OTLP intake.** A gateway OTLP/HTTP endpoint `POST /api/otlp/v1/traces` (so `OTEL_EXPORTER_OTLP_ENDPOINT=<origin>/api/otlp` works), authenticated by `X-Cartogra-Api-Key` with a new scope `spans:write` (ADR-0035, amends ADR-0029). The gateway decodes protobuf or JSON (gzip or none) with hard size limits, rejects a broken request with 400, keeps only the attributes that Topology reads, sets `cartogra.tenant.id` from the key, and produces to Kafka. The gateway is the only writer of the spans topic: the collector loses its Kafka exporter, and `CARTOGRA_TENANT_ID` goes away from compose, Helm, and `values-production.yaml`. The Intake Limit is one token bucket for each tenant, shared by all its keys, from the plan (Free 100/day, Business 50/s, Enterprise 100/s) with an SQL override on `tenants`. The join wait of span halves becomes 24 h. Settings → Connections → OpenTelemetry card: create/revoke `spans:write` keys (hashed, shown once), a copy-paste snippet (endpoint, header, 1% parent-based sampling), and status — last span (`span_intake_stats` in Topology), observed edge count, unknown service names, and the plan limit. The in-cluster Halcyon pods send through the gateway with `HALCYON_OTLP_API_KEY`; after the deploy, an admin creates the key and seals it as `halcyon-otlp` (manual step, `deployment.md` section 13). Depends on 5.5.
  *Halcyon test:* ✅ the Halcyon pods read the key from the Secret file `halcyon-otlp` (`HALCYON_OTLP_API_KEY_FILE`) and send through the gateway; `verify` asserts "declared calls observed from spans" (passed on cartogra.dev, 2026-12-02).

**Demo:** open a PR with a breaking change (a removed path or operation, a removed response field, a type change, a new required request field or parameter, or an enum change in the breaking direction); CI fails with the affected consumers named; Slack shows it. A compatible change passes.

**Gate**

- [x] A PR with a breaking change fails the GitHub Action: a removed path or operation, a removed response field, a type change, a new required request field or parameter, or an enum change in the breaking direction. A compatible change passes.
- [x] API key scopes enforced (missing `ci:check` → 403); keys hashed at rest; revocation takes effect immediately.
- [x] Golden diff tests cover OpenAPI compatible and breaking pairs, including request-vs-response direction cases.
- [x] The CI check names affected consumers from topology edges; a `dependency.removed` drops that consumer.
- [x] Slack delivery logged with retry and backoff; the failure path is recorded, not silent.
- [x] Spec discovery skips a spec only when it equals the last spec seen for `(tenant_id, repository_full_name, file_path)`.
- [x] Deleting a service soft-deletes its contract.
- [x] OTLP intake: no key → 401, key without `spans:write` → 403, `cartogra.tenant.id` overwritten from the key.
- [x] `MOCK_CONTRACTS` is deleted.
- [x] Lifecycle events use one topic per entity (`registry.service.changed`, `registry.team.changed`, `topology.dependency.changed`); the per-event registry topics no longer exist.

*Standing checks (§2 — Definition of done):*

- [x] `/impeccable audit` run over every screen this phase touched; findings fixed or recorded.
- [x] `/impeccable critique` run over every screen this phase touched; findings fixed or recorded.
- [x] `/improve` run over the services this phase touched; its plans triaged, blockers fixed.
- [x] `/improve-codebase-architecture` run (as `codebase-design`); findings fixed or captured in an ADR.

**Worth writing about**

- Structured diffs over OpenAPI specs: canonicalization, `spec_hash`, and why text diff fails. (deep dive)
- The breaking-change rule set, in full, with the cases we chose not to flag. (article)
- Hashing and scoping tenant API keys. (short post)
- Shipping a GitHub Action that blocks a merge on your own API. (article)
- Screen recording: PR blocked, affected consumers named. (video)
- Six months of row-level security that protected nothing (audit F7). (article)
- An 8 KiB request held 208 MiB of heap: trusted OTLP intake (5.9). (deep dive)
- Kafka orders only within a topic: one topic for each entity (5.10). (short post)
- A lost event is a permanent error: the transactional outbox (5.4). (article)
- Notifications without a Kafka topic (5.7). (short post)
- When the spec arrives before its service (5.8). (short post)

---

## ⬜ Phase 5.1 — Contract follow-ups

**Goal:** fix the next-phase findings of the Phase 5 gate. Each item has its evidence (`file:line`) in `plans/038-phase-5-gate/record.md`, under the ID in brackets. The Phase 5 gate stays closed: these items do not reopen it.

*Security*

- [x] **[I1] Webhook SSRF by DNS rebinding.** The check resolves the host, and then the HTTP client resolves it again. Pin the address that was checked, and add 100.64.0.0/10, 198.18.0.0/15, and `64:ff9b::/96` to the blocklist.
- [x] **[I6] Escape the notification text.** Escape the Slack and Teams markup (`<!channel>`, `<url|label>`) in the service name and the spec paths, limit the length of the message, and get the base URL from the configuration, not from the code.
- [x] **[I7] Refuse the keys of a deleted tenant.** Add `t.deleted_at IS NULL` to the API key lookup.

*Performance*

- [ ] **[I4] Rule test off the request thread.** One try for each destination in a test, or an async test. Today the test endpoint sends to all destinations with up to 3 tries and DB writes in a loop.
- [ ] **[I5] OTLP intake limits.** The permits for each gateway and each tenant, the time that a slow body can hold a permit, and an IP bucket that is lower than the Business and Enterprise plan limits.
- [ ] **[I8] Contract list without a call to Registry on each request.** Keep a negative result for a service name that Registry does not return.

*Frontend*

- [ ] **[I11] All the notification rules.** The list shows only 20 rules and does not read `total`.
- [ ] **[I12] All the versions in the timeline.** The timeline shows only the first 100 versions. Add "load more".
- [ ] **[I13] Keep the loaded consumers on a failed "Show more".** Today the `Alert` replaces the list.
- [ ] **[I14] Permissions through `useCan`.** The notification and spec path screens check roles directly, in 4 copies.
- [ ] **[U2] Collapse the long unchanged runs in the diff.**
- [ ] **[U3] Consumer count and owner team in the contract list.**
- [ ] **[U4] A next step in the empty contract list.** For example: "Add an `openapi.yaml`, or add a probe path in Settings → SCM Configuration".
- [ ] **[U5] TanStack Table for the contract list.**

*Tests*

- [ ] **[I16] HTTP cross-tenant test for the notification rules.**
- [ ] **[I17] E2E test for the notification settings, with the error paths.**

*Architecture*

- [ ] **[A1] One module for the delivery of a breaking notification.** It owns the virtual thread, the tenant context, the wait for the commit, and the error log, for both the check and the publication.
- [ ] **[A2] A `ContractWriter` module for spec discovery.** It replaces the package-private `createInTx` and `publishInTx`, which have no role check, and has the system actor in its interface.
- [ ] **[A3] One API key component for a scope.** It replaces the copy of the key table in `OtelIntakeDialog`.

---

## ⬜ Phase 6 — Live SCM

**Goal:** the catalog follows the SCM in seconds, not at the next poll. A change event updates only the repository that changed. The poll stays as a safety net. Source: `/grill-with-docs` session 2026-11-27. Decisions: ADR-0034 (setup paths for each provider), ADR-0021 (amended: key on the stable repository id).

Current state: `POST /api/v1/ingestion/webhooks/{provider}/{connectionId}` exists and checks the GitHub HMAC signature or the Azure DevOps Basic auth. Each accepted event starts a full sync of the connection. The UI cannot set the webhook secret and does not show the URL. SCM sync never removes a service, and a repository rename makes a second service row.

Setup paths (ADR-0034):

| Provider | Manual | Automatic |
|---|---|---|
| GitHub | A read-only fine-grained token for reads. The admin makes one org webhook. | The Cartogra GitHub App, installed on all or on selected repositories. No token is stored. |
| Azure DevOps | The admin makes the service hooks in each project. | Opt-in. The connection credential also gets the right to write service hooks, and Cartogra manages the subscriptions. |

A token that lets Cartogra make the GitHub org webhook is not a path: it needs write access to the org webhooks and saves only one copy-paste.

- [ ] **6.1 — Stable repository identity and SCM removal.** The discovery key changes from the repository path to the provider repository id (GitHub numeric id, Azure DevOps GUID), so a rename updates the same row (ADR-0021 amended). A backfill writes the id to the existing rows at the first sync. A deleted, archived, or deselected repository clears the SCM fields and keeps the owner and the history, as plan 030 does for Kubernetes. After each full sync, ingestion sends the set of present repositories, with the `observedAt` guard of plan 030. A sync with a failed list call sends no set.
  *Halcyon test:* ✅ rename one Halcyon repository: the service id stays the same and the name changes. Archive one repository: its SCM fields clear.
- [ ] **6.2 — Event-driven repository sync.** A push to the default branch syncs only that repository: CODEOWNERS, tech stack, OpenAPI spec (5.8), and last commit. Repository created, renamed, archived, or deleted events add, update, or remove the service. Pull request events and pushes to other branches are ignored. A repeated delivery id is processed once. Each connection keeps its webhook status: the time of the last accepted event, and the time and reason of the last rejected event (no payload). When webhooks are on, the default poll interval is 24 h, and the admin can change it. If no event arrives for 7 days and the poll finds new commits, the connection shows a warning.
  *Halcyon test:* 🔎 push a CODEOWNERS change to `main` of one Halcyon repository: the owner changes in less than 60 s.
- [ ] **6.3 — Manual webhook setup.** Settings → SCM Configuration → "Enable webhooks" on a connection. Cartogra makes a strong random secret (Azure DevOps: a Basic-auth user and password), shows it once with the webhook URL, and gives copy-paste steps for a GitHub org webhook or for Azure DevOps service hooks. "Rotate" makes a new secret. The connection card shows the status from 6.2.
  *Halcyon test:* 🔎 enable webhooks on the Halcyon Azure DevOps connection and make the service hooks by hand.
- [ ] **6.4 — Azure DevOps automatic hooks.** An opt-in switch on an Azure DevOps connection. Cartogra makes the service hook subscriptions in each project with the connection credential (PAT or service principal). The poll adds subscriptions for new projects. A secret rotation updates the subscriptions. If the admin turns the switch off or deletes the connection, Cartogra deletes the subscriptions that it made. A missing write right gives a clear error on the connection, not a quiet failure.
  *Halcyon test:* 🔎 manual: turn on the switch on the Halcyon Azure DevOps connection; the subscriptions appear in the project, and they go away when the switch is turned off.
- [ ] **6.5 — GitHub App.** A new auth mode `app` of a GitHub SCM Connection. Reads use installation tokens that expire after 1 hour. cartogra.dev has one public App with one webhook URL; Cartogra maps each installation id to one tenant. The install flow sends a one-time state value tied to the admin session. On return, a GitHub OAuth step checks that the GitHub user can access the installation. One installation links to one tenant only. Installation events: `deleted` and `suspend` disable the connection, `unsuspend` enables it, and a change to the repository selection adds or removes services. A self-hosted Cartogra registers its own App from a manifest; a `/wizard` guides the admin, and the App id, private key, and webhook secret come from config.
  *Halcyon test:* ✅ `verifyWebhooks`: with the App installed on the Halcyon GitHub mirror, the connection has a recent accepted event; without the App it prints SKIP.

**Demo:** on the Halcyon GitHub mirror, install the App and edit CODEOWNERS on `main` of one repository. The owner changes in Cartogra in less than 60 s. Rename a repository: the same service shows the new name. Archive a repository: its SCM fields clear.

**Gate**

- [ ] A bad signature gives 401, and the connection shows the rejected event with its reason.
- [ ] A repeated delivery id is processed once.
- [ ] A forged `installation_id` on the App setup return links no installation.
- [ ] One installation cannot link to two tenants.
- [ ] Azure DevOps automatic hooks are made when the switch is turned on and deleted when the connection is deleted (IT against a stub server, plus one manual Halcyon run).
- [ ] With webhooks on, the default poll interval is 24 h.
- [ ] A repository rename keeps the service id; a deleted repository clears the SCM fields.
- [ ] A push to a branch that is not the default branch starts no sync.

*Standing checks (§2 — Definition of done):*

- [ ] Every story in this phase passed `/code-review` and `/security-review` before merge.
- [ ] `/impeccable audit` run over every screen this phase touched; findings fixed or recorded.
- [ ] `/impeccable critique` run over every screen this phase touched; findings fixed or recorded.
- [ ] `/improve` run over the services this phase touched; its plans triaged, blockers fixed.
- [ ] `/improve-codebase-architecture` run; findings fixed or captured in an ADR.

**Worth writing about**

- A GitHub App or a token: what a security team accepts, and why we did not build the token that makes webhooks. (article)
- From a 15-minute poll to events: the poll as a safety net. (short post)
- Repository identity: why a path is not a key. (short post)

---

## ⬜ Phase 7 — Intelligence

**Goal:** explanation on top of evidence. Deliberately after Phases 1–5, because an LLM narrating an empty graph is a demo, not a product.

- [ ] **7.1 — Deterministic findings.** Intelligence service + `analysis_runs`, `anti_pattern_findings`. Circular dependency, god service, orphaned service — each with structured evidence (cycle path, fan-in count, days since last commit). Fixture ITs assert exact findings on known shapes.
  *Halcyon test:* ✅ circular (2 cycles), god service (`ledger-service`), orphans (3). ❌ "days since last commit": all repos have one fresh commit; backdate one.
- [ ] **7.2 — Narrative layer.** Claude client with externalized prompts, Redis cache, per-tenant rate limits, token/latency persisted per request. The model writes prose over 7.1's evidence and never invents a fact. ADR-0031.
  *Halcyon test:* 🔎 shares 7.1's findings as input.
- [ ] **7.3 — Findings feed.** `POST /v1/intelligence/analyze`, `GET /findings`, acknowledge/resolve. `intelligence.tsx` replaces its placeholder.
  *Halcyon test:* 🔎 shares 7.1's findings as input.
- [ ] **7.4 — NL query, guarded.** Allowlisted views only, read-only role, bound parameters, row limit, statement timeout. `POST /v1/intelligence/query` returns `{answer, data?, generated_sql?, query_id}` + feedback endpoint. Committed eval set under `src/test/resources/nl-eval/` with a stated pass bar.
  *Halcyon test:* 🔎 manual queries over the Halcyon tenant ("which services have no owner?" → 3).
- [ ] **7.5 — Health score + weekly digest**, persisted as trends, surfaced in the same panel.
  *Halcyon test:* 🔎 a score over the Halcyon tenant; trends need repeated runs.
- [ ] **7.6 — Endpoint-level consumers** (refines 5.4): match span `url.full` against each contract's servers and paths, so a breaking change names only the consumers that call the changed operation, not every service with an edge.
  *Halcyon test:* ❌ spans carry no `url.full`; add it (paths match each repo's `openapi.yaml`).
- [ ] **Candidate — Accept a planned breaking change** (refines 5.5, 5.6). Let a check accept one planned breaking change, for example the removal of a deprecated field with no consumers. Today only `fail-on-breaking: false` lets it pass, and that turns off the whole check.
  *Halcyon test:* 🔎 when the story is planned.
- [ ] **7.7 — `drift.detected` published** (deferred from 3.5), now that Intelligence consumes it. `dependency.{declared,observed,removed}` already ship in 5.4.
  *Halcyon test:* n/a: deferred.

- [ ] **7.8 — Deployed contract version** (refines 5.4). A consumer does not select a contract version: it calls the version that is deployed. Contract shows which version runs, for example "v3 is published, v2 is deployed, so v3's breaking change has not reached the 12 consumers yet". K8s discovery reads the container image tag of each workload and an optional annotation `cartogra.dev/contract-version`. Without the annotation, contract matches the image tag to the spec `info.version` of a stored version. If nothing matches, the deployed version is "unknown", never a guess. Contract detail shows a "deployed" marker on the timeline, and 5.5's check can tell whether the breaking change compares with the deployed version or with a version that is not deployed. Prerequisite: K8s discovery does not read images today, and there is no deploy history (see the anomaly-detection cut below). This story keeps only the current deployed version, not a history.
  *Halcyon test:* ❌ the halcyon fake-service Deployments use one generic image; add a per-service image tag or the annotation so that `ledger-service` reports a deployed version.

**Cut from the old plan, with reasons:** *AI ownership suggestions* assumed `ScmProvider.getCommitHistory` — the interface has `getLastCommit` only, so the prerequisite is a new SCM API and 90 days of commit aggregation; it is not a story until someone builds that. *Anomaly detection* assumed `services.last_deploy_at` history — no such column, no deploy-event ingestion, no history table. Both return as candidates once their data sources exist.

**Demo:** ask "which services have no owner and the most dependents?" in plain English; get the answer, the evidence, and the generated SQL.

**Gate**

- [ ] Three anti-pattern types produce findings with structured evidence on fixtures.
- [ ] The narrative layer cites only fields present in the evidence payload — a test asserts no invented service or team names.
- [ ] The NL eval set passes its documented bar; unsafe SQL cases are rejected, not sanitized.
- [ ] Token count and latency persisted per AI request and visible in Grafana.

*Standing checks (§2 — Definition of done):*

- [ ] Every story in this phase passed `/code-review` and `/security-review` before merge.
- [ ] `/impeccable audit` run over every screen this phase touched; findings fixed or recorded.
- [ ] `/impeccable critique` run over every screen this phase touched; findings fixed or recorded.
- [ ] `/improve` run over the services this phase touched; its plans triaged, blockers fixed.
- [ ] `/improve-codebase-architecture` run; findings fixed or captured in an ADR.

**Worth writing about**

- Evidence first, narrative second: letting an LLM explain without letting it invent. (article)
- Natural language over PostgreSQL with allowlists, bound parameters, row limits and timeouts. (deep dive)
- Tracking tokens and latency per tenant request. (short post)
- The trust model users need before they believe an AI finding. (article)
- NL query demo against the live Halcyon tenant. (video)
- Endpoint-level consumers: name only the callers of the changed operation (7.6). (short post)
- v3 is published, v2 is deployed (7.8). (short post)

---

## ⬜ Phase 8 — Production hardening

Triggered by real users, not by a calendar. Before this, Phase 4's single-node k3s host is enough.

- [ ] ~~**8.1** Helm charts per service + umbrella~~ — moved into Phase 4 (ADR-0030); Phase 8 adds staging values and HA settings.
- [ ] **8.2** Terraform modules + one staging environment + remote state (S3 + DynamoDB lock + encryption + versioning).
- [ ] **8.3** Staging deploy pipeline + `:smoke:test` (readiness on every service, one authenticated call each, envelope conformance) gating the deploy.
- [ ] **8.4** NetworkPolicy restricting services to gateway-namespace ingress + short-lived `X-Gateway-Token` validated by a shared filter in `shared:common`; IT proves direct access is rejected.
- [ ] **8.5** DLQ (`cartogra.platform.dead-letter`) + admin replay writing audit events; IT proves poison → DLQ → replay.
- [x] **8.6 — Self-monitoring in Grafana Cloud (pulled forward, ADR-0036).** New scope: the collector sends Cartogra's own traces, metrics, and logs to Grafana Cloud (Free, EU), with the cluster, Postgres, Kafka, and Valkey metrics. A root log agent sends the logs of the pods that are not Java services. Dashboards and 10 alert rules are files in `infra/grafana-cloud/`, applied with the commands of `deployment.md` section 14. The in-cluster `alerting` chart is removed. Plan: `plans/039-grafana-cloud-monitoring/`.
- [ ] **8.7** Playwright E2E (guest browse, graph exploration, contract check, one NL query) + k6 thresholds committed under `infra/perf/results/`.
- [ ] **8.8** Docs site with the ADR index and runbooks.

- [x] **8.9** (done in plan 040) Cartogra emits its own CLIENT spans. Replace the static `RestClient.builder()` calls (topology `RegistryMembershipClient`, contract `RegistryNameClient`, ingestion `RegistryPlanLimitClient`, registry `HttpClientConfig`) with the injected, instrumented `RestClient.Builder`; drop the gateway `AppConfig` builder override; turn on Kafka template/listener observation. IT asserts a CLIENT span with `server.address`.
- [ ] **8.10 — Observe the infrastructure dependencies.** Observed `db` edges to `postgres` and `valkey`, and `kafka` edges from each Kafka client to the broker, so that SPOF and blast radius of the infrastructure are real. Topology matches a host by its first DNS label when the full host does not match, and a DB target prefers `server.address` to `db.namespace` (ADR-0029 amended). Each service makes JDBC spans, the gateway makes Valkey spans, and the Kafka spans carry `server.address`. The span worker exports no spans. The k8s watch skips a headless Service only when a Service with a cluster IP has the same pod selector, for example `kafka-headless` next to `kafka`. The Grafana Cloud pipeline drops the DB spans. `connections.md` tells customers how to get the same edges with Grafana Beyla. Plan: `plans/041-observe-infra-dependencies/`.
- [ ] **8.11 — Topic edges.** A `producer → consumer` edge through a Kafka topic gets the protocol `topic`, not `kafka`. The graph draws it dotted, with a legend. The blast radius, SPOF, and cycles skip it, so the services that only write audit events are not in the blast radius of `registry`. The topic join removes the old observed `kafka` edge of the same pair (ADR-0029 amended). Plan: `plans/042-topic-edges/`.
- [ ] **8.12 — Remove the cleanup of the old Kafka topic edges.** When no tenant has a live observed `kafka` edge that has a live `topic` edge for the same pair, delete `retireKafkaTwins` in `ObservedDependencyService`, `DependencyRepository.softDeleteObservedPairs`, `EdgePair`, and their tests.

**Decision (plan 040, 2026-12-03):** no Halcyon workload and no Halcyon code. The guest demo is static SQL. Cartogra catalogs itself in a tenant of cartogra.dev: the k8s watch discovers its services, the collector copies its own spans to the OTLP intake, and `seed/cartogra-self/cartogra-self.yaml` declares its dependencies.

**Demo:** kill a pod mid-demo; readiness pulls it, Grafana shows it, nothing user-visible breaks.

**Gate**

- [ ] Staging rebuilt from the docs alone, by following the runbook and nothing else.
- [ ] `:smoke:test` gates the deploy — a failing readiness probe blocks it.
- [ ] Poison message → DLQ → replay, with audit rows for the replay.
- [ ] A direct call to a service bypassing the gateway is rejected (NetworkPolicy + service-token IT).
- [ ] Playwright and k6 thresholds enforced in CI, not advisory.

*Standing checks (§2 — Definition of done):*

- [ ] Every story in this phase passed `/code-review` and `/security-review` before merge.
- [ ] `/impeccable audit` run over every screen this phase touched; findings fixed or recorded.
- [ ] `/impeccable critique` run over every screen this phase touched; findings fixed or recorded.
- [ ] `/improve` run over the services this phase touched; its plans triaged, blockers fixed.
- [ ] `/improve-codebase-architecture` run; findings fixed or captured in an ADR.

**Worth writing about**

- Flyway in a multi-service monorepo sharing one Postgres. (article)
- The observability stack that answers "what is broken" in under a minute. (deep dive)
- Before/after k6 numbers from index and MV tuning. (short post)
- A real DLQ incident — only if one happens, and only if the write-up is honest. (post)
- A direct call that skips the gateway is refused (8.4). (short post)
- Cartogra traces itself (8.9). (short post)

---

## ⬜ Phase 9 — Commercial (only when someone wants to pay)

Partially built already: `billing_plans` (V010/V013), `tenants.plan_id` (V011), `PlanLimitService`, and the plan-limit advisory lock exist.

- [ ] **9.1** Stripe checkout + customer portal + webhook receiver; `tenant_subscriptions`, `billing_events`; `PlanEnforcementFilter` with a Redis-cached plan tier returning 402 on overage.
- [ ] **9.2** `/settings/billing` page.
- [ ] **9.3** GDPR erasure: admin + re-auth, anonymize users and audit events, `tenant.erased` event, 30-day hard delete, signed receipt.

Moved out of the old Phase 3 because none of it tests the product hypothesis, and all of it blocked contract work behind Stripe.

**Demo:** a new tenant subscribes, exceeds the free service limit, and is upgraded through the portal without support involvement.

**Gate**

- [ ] Checkout → active subscription → portal → webhook update, end to end, with signature verification.
- [ ] Overage returns 402 in the standard envelope; the cached plan tier invalidates correctly.
- [ ] GDPR erase produces a signed receipt, anonymizes users and audit events, and schedules the hard delete.

*Standing checks (§2 — Definition of done):*

- [ ] Every story in this phase passed `/code-review` and `/security-review` before merge.
- [ ] `/impeccable audit` run over every screen this phase touched; findings fixed or recorded.
- [ ] `/impeccable critique` run over every screen this phase touched; findings fixed or recorded.
- [ ] `/improve` run over the services this phase touched; its plans triaged, blockers fixed.
- [ ] `/improve-codebase-architecture` run; findings fixed or captured in an ADR.

**Worth writing about**

- Metering a B2B platform on plan limits that already existed in the schema. (article)
- The full data-architecture retrospective: the schema at launch versus the schema on day one. (deep dive)
- Launch post with the live demo link and the how-to-try-it path. (post)

---

## Not in the plan

**Content is inside the phases now, not here.** The old checklist carried 31 build-in-public items as numbered backlog entries and made every phase gate depend on them ("minimum BIP set shipped"). Each phase above ends with *Worth writing about* — as many pieces as that phase actually earns, sometimes four, sometimes two — sitting outside the gate checklist. Items whose subject got cut (dual-marketplace, one-check-two-CI-systems, the marketplace listing) are gone with it.

**Removed as unexecutable or already done:**

| Old item | Why it is gone |
|---|---|
| "Write ADR-0016…0021" | Those numbers belong to ADRs deleted in `e6f0b45`; new ADRs start at 0028 |
| 2.10 full-text search, 2.11 pagination | Already shipped — `to_tsvector` + GIN index (V005), `limit`/`offset` on services and teams, `search` wired in `catalog.index.tsx`. Only audit-event pagination remained, and it moved into 4.1 |
| Gateway-owned Flyway migrations (API keys, billing) | Gateway has no Flyway and shares the `registry` schema; the plan assumed an ownership split that does not exist |
| ~12 speculative Kafka topics + "Notification worker" context | No producer, no consumer, no module. Violates the project's own no-speculative-topics rule |
| Azure Pipelines extension, Teams channel, dual-marketplace listing | Duplicate integrations before the first one has a user |

**Parking lot (research, unscheduled):** gRPC for internal calls, Avro + Schema Registry, SSE/WebSocket live graph updates, multi-region, users in multiple tenants, tenant-level OIDC beyond what ships today.

---

## Sequencing at a glance

```
P0 repo truth  →  P1 see the map  →  P2 answer impact  →  P3 self-maintaining
                                                              │
                                            P4 public demo ◄──┘
                                                 │
                                     P5 contracts + CI check
                                                 │
                                          P6 live SCM
                                                 │
                                        P7 intelligence
                                                 │
                                    P8 production   →   P9 commercial
```

**P0–P4** deliver a public, self-maintaining dependency map with an audit trail — the smallest thing that is recognisably Cartogra rather than a catalog. P5 adds the contract pillar, P6 keeps the SCM data live, P7 adds the intelligence pillar.

No time estimates: the work is executed by AI agents, so human-pace weeks mean nothing. If scope must shrink, cut Phase 5 to 5.10, 5.1, 5.3, 5.8, 5.5, 5.6 (topics, store, engine, discovery, check, Action) rather than thinning every story.

