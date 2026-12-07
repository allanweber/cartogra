# ADR-0021 — Service Discovery Upsert Keying Strategy

## Context

Services can be discovered from multiple sources (GitHub, Azure DevOps, Kubernetes). The ingestion
service publishes a `service.discovered` event for every non-archived repo and every K8s Service.
The registry must upsert service rows idempotently: re-syncing the same repo must not create duplicate
rows.

The `services` table already has a unique index on `(tenant_id, lower(name)) WHERE deleted_at IS NULL`,
but service names in SCM do not always match the human-assigned registry name, and K8s service names
are not guaranteed to match either.

## Decision

Key discovery upserts on `(tenantId, externalId)` where `externalId` is the source system's stable
opaque identifier:

- SCM sources: `externalId = repo.fullPath` (e.g., `halcyon-corp/payments-service`)
- Kubernetes: `externalId = "{namespace}/{k8s-service-name}"`

A partial unique index `(tenant_id, external_id) WHERE external_id IS NOT NULL AND deleted_at IS NULL`
enforces uniqueness. The upsert implementation uses find-then-update-or-insert rather than
`ON CONFLICT` to avoid PostgreSQL restrictions with partial unique indexes in upsert clauses.

## Consequences

**Positive**
- Idempotent: replaying the same event is safe — second call updates the row rather than creating a duplicate.
- Source-system renames (GitHub repo transfer) produce a new row rather than silently overwriting.
- Manually-created services (no `externalId`) are unaffected.

**Negative**
- Repository renames in SCM break the key: the old `externalId` becomes orphaned; the new name creates a new row.
- A service discovered from both SCM and K8s gets two separate rows (different `source` values).
- find-then-update-or-insert introduces a short race window under concurrent consumers; acceptable for a single consumer group.

**Neutral**
- `externalId` is opaque to users and not exposed in the public API response.

## Update — K8s identity and removal (2026-11-18, #234)

- Kubernetes rows do not use `externalId`. Their identity is the triple `(k8s_cluster, k8s_namespace, name)`, and the cluster name is unique in each tenant (ingestion `V006`).
- Discovery events moved to `cartogra.ingestion.service.changed`. A Service that is deleted sends `service.removed`. Each full resync sends `service.resynced` with the set of present Services.
- The registry keeps the row of a Service that is gone. It sets the K8s fields to NULL and the health to `UNKNOWN`. Thus `k8s_cluster IS NOT NULL` means "in the cluster now".
- The registry changes only rows with `updated_at < observedAt`. This prevents a race with a Service that was created after the resync list.

## Update — SCM key on the stable repository id (2026-11-27, roadmap 6.1, planned)

- For SCM sources, `externalId` changes from the repository path to the stable repository id of the provider: the GitHub numeric id, or the Azure DevOps repository GUID. The id does not change when a repository is renamed or moved.
- This removes the negative consequence "Repository renames in SCM break the key". A rename updates the same row and its name.
- Backfill: the first sync after the change finds the row by the old path and writes the id. Rows that no sync finds keep the path.
- SCM removal follows the K8s rules of the update above. A deleted, archived, or deselected repository clears the SCM fields and keeps the row. After each full sync, ingestion sends the set of present repositories, with the `observedAt` guard.
- Reason: Phase 6 handles rename events (ADR-0034). With the path as the key, each rename would make a second service row.
