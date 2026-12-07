# ADR-0019 — Guest enforcement mechanism

**Status**: Accepted 2026-10-28 (amended for Phase 4 roadmap 4.3 — see Amendment)
**Date**: 2026-05-20
**Deciders**: Allan Weber

---

## Context

ADR-0013 defers guest demo access to Phase 5. Phase 5 task 5.4 says "Enforce guest read-only mode for the Halcyon tenant and sandbox isolation for authenticated demo users" but does not specify the enforcement mechanism. Three viable shapes:

| Mechanism | Description | Cost |
|-----------|-------------|------|
| **(a) Special JWT role** | Gateway issues a short-lived JWT with `roles=["guest"]` and `tid=<halcyon-tenant-id>`. All existing `@PreAuthorize` checks on mutating endpoints require `member` or `admin`, so guest tokens are read-only by virtue of failing every write authorisation. | Zero new auth code path. Requires one audit pass to confirm every write across backend services is guarded. |
| **(b) Anonymous path with header injection** | Gateway accepts unauthenticated requests for a curated set of public read routes, injects synthetic `X-Tenant-Id` + `X-Roles: guest`. | New unauthenticated branch in gateway security config; one wrong route exposes write surface. |
| **(c) Per-route ACL** | A new `route_acls` table; gateway consults it per request. | New table + caching + admin UI. Heavy for a guest-mode-only feature. |

The audit identified this as **dead-end 12** in the phase 1–5 review.

---

## Decision

**Recommend option (a) — special JWT role.**

Implementation shape:

1. **Gateway** issues a guest JWT with payload `{ "sub": "guest-<random-uuid>", "tid": "<halcyon-tenant-id>", "roles": ["guest"], "exp": <now + 60 min> }`. The endpoint that mints it (`POST /auth/guest`) is rate-limited stricter than other `/auth/*` endpoints and requires no credentials.
2. **Backend services** (registry, topology, contract, intelligence) extend their existing `@EnableMethodSecurity` configuration so every mutating use case carries `@PreAuthorize("hasAnyRole('MEMBER','ADMIN')")`. Read-only endpoints either carry `hasAnyRole('VIEWER','MEMBER','ADMIN','GUEST')` or have no explicit role check (already covered by the JWT-required gateway filter).
3. **Halcyon tenant data isolation**: the guest JWT carries `tid=<halcyon-tenant-id>` and the existing tenant-injection filter (task 1.23) already strips client-supplied `X-Tenant-Id`. Tenant boundary enforcement is therefore reused; nothing new.
4. **Sandbox isolation** for authenticated demo users (the second half of 5.4) is a separate concern handled by a per-tenant sandbox flag on `tenants` table or a dedicated demo-tenant pool — outside the scope of this ADR.

Rationale:

1. **Reuses every existing auth path**: tenant injection, rate limiting, RBAC, audit logging all work without modification.
2. **Fail-closed**: a missing `@PreAuthorize` on a write endpoint is already a bug per CLAUDE.md; the guest mode just makes it externally exploitable, which sharpens the audit. The audit becomes a forcing function for tightening write authorisation across all backend services.
3. **No anonymous path**: option (b) creates a class of routes that bypass the gateway's JWT filter — that is exactly the surface area we want to keep zero per ADR-0013's stated Phase 1 risks.

The 5.4 acceptance criteria therefore become:

- `POST /auth/guest` mints a guest JWT (gateway).
- Every mutating endpoint in registry, topology, contract, intelligence carries `@PreAuthorize` requiring at least `MEMBER`.
- A guest token cannot write — proven by an integration test that mints a guest JWT and asserts 403 on every documented write path.
- A guest token can read Halcyon tenant data — proven by a happy-path Playwright test (task 5.20).

---

### Amendment — 2026-10-28 (Phase 4, roadmap 4.3)

Delivered in Phase 4, not Phase 5. Changes to the shape above:

1. **Gateway deny is the primary guard.** A GUEST token on any method other than GET/HEAD/OPTIONS gets 403 at the gateway, before proxying; allowlist `POST /api/auth/guest` and `/api/auth/logout`. Relying only on per-endpoint `@PreAuthorize` means one missed annotation is a public write; the method gate is fail-closed for endpoints that don't exist yet.
2. **`@PreAuthorize` sweep stays**, as the fix for VIEWER (topology had no guards on its writes) and as defence in depth. `TEAM_OWNER` guards are replaced with ADMIN-or-member per ADR-0025.
3. **`sub` is a plain random UUID**, not `guest-<uuid>`: downstream parses `X-User-Id` as a UUID. Guest-ness comes from `roles=["GUEST"]`.
4. **Token**: 60 min, httpOnly cookie, no refresh token; the frontend re-mints silently on 401 in a guest session. Demo tenant from `app.guest.tenant-id`; minting is off when unset.
5. **Rate limits**: per IP on `/api/auth/guest`; guest API calls bucketed per guest `sub`, so one noisy visitor doesn't exhaust the shared demo-tenant bucket.
6. **Entry**: `/demo` mints and lands on the dashboard; write controls render disabled with a "Read-only demo" banner.
7. Sandbox isolation for authenticated demo users is dropped: self-registration is switched off on the public host (`app.signup.enabled=false`).
8. **Reads are redacted, not just writes blocked** (2026-11-04). A guest gets 403 on `GET /api/auth/users` (emails, roles) and `GET /api/auth/tenant` (plan, seat count). The audit feed drops `user`, `invitation`, `oidc_config` and `cluster` events for a guest (their payloads carry emails, OIDC client ids, API server URLs) and never falls back to an actor's email for the display name. Admin-only routes (`/admin/**`, SCM connections, clusters) already exclude GUEST. Responses to a guest carry no user identifiers either: `actorId`, `payload.userId`/`payload.email` (audit), `userId` (team members) and `changedBy` (service history) are null or absent. Redaction happens in the backend only; the frontend renders what it receives and never masks, truncates or hides data as a privacy measure, because anything sent to the browser is readable. A new read endpoint that returns personal data or user ids must redact them for GUEST the same way (`GuestRedactionIT` pattern).
   **Amended 2026-11-10 (Phase 4 gate):** the audit feed's guest view is an allowlist, not a denylist. `AuditKind` (shared/common) lists every audited entity kind with the payload fields a guest may see, top level and inside `changes`; a kind with none (`user`, `invitation`, `oidc_config`, `cluster`) is hidden, and an entity type not in `AuditKind` never reaches a guest. Producers record through an `AuditKind`, so a new kind or payload field stays hidden from guests until someone declares it guest-safe. This also keeps raw `sync_failed` error text away from guests.
9. **Sandbox tenant holds only fabricated data.** The guest tenant must not contain real people or private credentials: its users are seed-created with addresses on the reserved `.invalid` TLD (no mail is ever delivered), nobody is invited into it, and its SCM token is a fine-grained GitHub token limited to public repositories with no permissions beyond read. Guest mode is enabled only on an install that holds no real tenants (the public demo host).
10. **Second key in the database** (2026-11-04). `GUEST_TENANT_ID` alone opens nothing: the tenant must also have `tenants.public_sandbox`. A missing or unflagged tenant means no tokens, `guestEnabled=false` and an error log, so a wrong id fails closed. The flag is set only when the tenant bootstrap creates a tenant with `BOOTSTRAP_TENANT_PUBLIC_SANDBOX=true`, never on an existing tenant, so config cannot turn a real tenant public. Guest tokens already issued stay valid until they expire (60 min).

## Consequences

### Positive

- Zero new auth shape; all existing filters, rate limits, and audit hooks already apply.
- A guest who finds a missing-`@PreAuthorize` bug exposes a write surface that was already broken for every viewer-role user — guest mode just makes the bug louder.
- Sandbox isolation work can stay independent.

### Negative / Trade-offs

- Requires a code audit across all backend services confirming every write is guarded. This is real work, but it is work that should have been done anyway per CLAUDE.md's RBAC rule. The audit is folded into task 5.4's done-definition.
- Guest tokens are bearer tokens — if leaked, an attacker can read Halcyon tenant data until expiry. Acceptable: Halcyon demo tenant is by definition public-curated data.

### Neutral

- ADR-0013's deferral wording is preserved; this ADR specifies the implementation shape that ADR-0013 deliberately left open.

---

## Alternatives Considered

| Option | Reason rejected |
|--------|-----------------|
| (b) Anonymous gateway path | Creates an auth-bypass class of routes; one misconfiguration exposes writes. |
| (c) Per-route ACL table | Heavyweight for a single-tenant, single-mode feature. |
| Hardcoded "guest" Spring Security role with disabled-token semantics | Mixes config and code; harder to reason about than a normal JWT with a constrained role. |

---

## References

- ADR-0013 — Guest demo access deferred to Phase 5 (this ADR specifies the *how*)
- ADR-0010 — Gateway as the sole JWT issuer (guest JWTs follow the same rule)
- Task 5.3a (this ADR), 5.4 (the enforcement implementation)
