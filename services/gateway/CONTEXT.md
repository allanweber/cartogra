# Identity & Access Context — Gateway

**Service**: `services/gateway` · Port `8080` · Phase 0/1 · **Live**

---

## Purpose

The Gateway is Cartogra's single entry point and the sole issuer of identity tokens. It authenticates every request, establishes tenant context, enforces rate limits, and reverse-proxies to downstream domain services. No domain logic lives here — only access control and routing.

---

## Ubiquitous Language

| Term | Meaning in this context |
|---|---|
| **Tenant** | An organisation (company / team) that has signed up; the top-level isolation boundary |
| **User** | A human identity belonging to exactly one Tenant |
| **JWT** | Short-lived (15 min) signed token the Gateway issues; carries `sub`, `tid`, `email`, `roles[]` |
| **Refresh Token** | Long-lived (30 day) opaque token stored httpOnly; exchanged for a new JWT |
| **X-Tenant-Id** | HTTP header the Gateway injects from the validated JWT before proxying; clients never supply it |
| **Rate limit** | Redis token-bucket, scoped per API Key on an allowlisted endpoint (5.5), else per Tenant when a request carries a valid JWT, else per IP; auth routes: 5 req/s burst 10; default: 20 req/s burst 40 (same numeric limits for both scopes — no per-tenant override yet). The OTLP Intake uses the **Intake Limit** of the Tenant in place of the per-key bucket |
| **OTP** | One-time 6-digit email code used to verify a new account (sent via Resend) |
| **OIDC** | Per-tenant SSO config (discovery URI + client credentials) |
| **API Key** | Tenant-scoped secret sent as `X-Cartogra-Api-Key` by CI or automation; never HMAC. Stored by Registry. The gateway reads it only on the endpoints of the **API Key Allowlist**, and ignores it on every other path |
| **API Key Allowlist** | The fixed map of endpoint to required **Key Scope** on which the gateway accepts an API Key; there, a JWT alone gets 403. Today: `POST /api/v1/contracts/check` → `ci:check`, and `POST /api/otlp/v1/traces` → `spans:write` |
| **OTLP Intake** | The only path for customer spans into Cartogra: `POST /api/otlp/v1/traces` with an API Key of scope `spans:write`. The gateway decodes the body, rejects a broken request, keeps only the allowlisted attributes, sets the tenant from the key, and produces the spans to Kafka. The gateway is the only writer of the spans topic (ADR-0035) |
| **Intake Limit** | The token bucket of one Tenant on the OTLP Intake, shared by all its keys. The BillingPlan gives the refill per day and the burst; an operator can override both for one Tenant. Over the limit the gateway returns 429 |
| **Circuit Breaker** | Resilience4j gate on a proxied route; after repeated failures (5xx or exception/timeout) it opens and short-circuits to a fallback instead of calling the downstream. One breaker instance per downstream, named identically to its Spring Cloud Gateway route id (`registry`, `ingestion`) |
| **Downstream Service Name** | The single identifier shared across a route id, its circuit breaker instance name, its fallback path segment, and the value carried on `ServiceUnavailableException` — never diverges per use site |
| **ServiceUnavailableException** | Domain exception thrown by the fallback handler when a breaker is open; carries the Downstream Service Name; mapped by `GlobalExceptionHandler` to HTTP 503 + `ErrorCodes.SERVICE_UNAVAILABLE` |
| **BillingPlan** | One of the 3 fixed tenant tiers — `free`, `business`, `enterprise` — each carrying a fixed set of resource limits (max services, users, API keys, SCM connections, K8s clusters), an SSO entitlement flag, and rate-limit numbers. A Tenant has exactly one BillingPlan at a time |
| **Unlimited (limit sentinel)** | A BillingPlan limit column value of `-1`, meaning no cap. Limit columns are `NOT NULL INT` — `-1` is used instead of `NULL` so limits never need null-handling |
| **Plan-gated feature** | A capability available only from a given BillingPlan tier upward (e.g. SSO/OIDC: business+, K8s cluster sync: business+, free = 0). Distinct from a resource limit, which caps a *count* rather than turning a feature fully on/off |
| **Invitation** | An ADMIN-initiated request for a new User to join the ADMIN's existing Tenant, with a chosen role (and optionally a Team, see Service Catalog context) set up front. Distinct from self-registration (`POST /api/auth/register`), which always creates a brand-new Tenant. Represented as a User row with no `password_hash`, `email_verified = false`, and an opaque URL-safe invite token (7-day TTL, same generation style as Refresh Tokens — unlike the 6-digit OTP used for email verification); counts toward `max_users` from the moment it's sent, not just on acceptance. Accepting attaches Team membership (if any) by writing directly to Registry's `team_members` table over the existing Phase 0 DB access, not a synchronous HTTP call |
| **Self-registration** | A stranger creating a brand-new Tenant, by email/password or by first-time OAuth login. Can be switched off per environment; when off, only Invitations and existing Users get in |
| **Guest** | An anonymous visitor given a short-lived, credential-less, read-only identity bound to the Demo Tenant. A Guest is not a User: no row, no email, cannot write anything |
| **Demo Tenant** | The single curated Tenant (Acme Fintech) that Guests browse. Its data is static: `infra/k8s/guest-demo.sql` writes it, and a daily workflow runs it again to keep the observed edges fresh. It is not real customer data |

---

## Core Responsibilities

1. **Token issuance** — local email/password + OTP, Google OAuth, GitHub OAuth, per-tenant OIDC
2. **Token validation** — JWT filter on every authenticated route
3. **Tenant injection** — strips any client-supplied `X-Tenant-Id`, replaces from JWT `tid` claim
4. **Rate limiting** — Redis Lua token-bucket; returns `429` with `Retry-After` and error envelope
5. **Reverse proxy** — Spring Cloud Gateway routes `/api/v1/**` → Registry (and future services); each route carries a Circuit Breaker that opens on repeated downstream failure and returns an envelope-shaped `SERVICE_UNAVAILABLE` error instead of a raw proxy error
6. **Tracing** — adds `X-Trace-Id` response header; propagates W3C `traceparent` to all proxied requests

---

## Domain Model

```
Tenant ──< User
User ──< RefreshToken
Tenant ──○ TenantOidcConfig   (one optional SSO config per tenant)
```

**Key entities** (all records, Spring Data JDBC):

| Entity | Table | Notes |
|---|---|---|
| `Tenant` | `tenants` | slug UNIQUE; `plan_id` FK → `billing_plans.id` |
| `User` | `users` | email UNIQUE; password_hash NULL for OAuth-only; roles TEXT[] |
| `RefreshToken` | `refresh_tokens` | token_hash (SHA-256, raw never stored); revoked_at soft-revoke |
| `TenantOidcConfig` | `tenant_oidc_configs` | discovery_uri + client_id/secret; one per tenant |
| `BillingPlan` | `billing_plans` | 3 seeded rows: free/business/enterprise; explicit `max_*` limit columns (`-1` = unlimited), `sso_enabled`, `rate_limit_replenish`, `rate_limit_burst` |

**No Flyway migrations** — reads the Registry service's database tables directly (Phase 0 compromise, ADR-0010). This includes `billing_plans`: its migration lives under `services/registry/.../db/migration/` alongside `tenants`, even though the `BillingPlan` Java domain code lives in gateway next to `Tenant`.

---

## Inbound Ports (API)

All responses use the standard `ApiResponse<T>` / `ApiErrorResponse` envelope except OAuth callbacks (redirects).

| Method | Path | Description |
|---|---|---|
| POST | `/api/auth/register` | Register new user; sends OTP email |
| POST | `/api/auth/verify` | Verify email OTP; activates account |
| POST | `/api/auth/resend-verification` | Resend OTP |
| POST | `/api/auth/login` | Local login; sets httpOnly JWT + refresh cookies |
| POST | `/api/auth/refresh` | Exchange refresh token for new JWT |
| POST | `/api/auth/logout` | Revoke refresh token; clear cookies |
| POST | `/api/auth/forgot-password` | Send password reset email |
| POST | `/api/auth/reset-password` | Apply reset token |
| GET | `/api/auth/userinfo` | Return current user info (requires JWT) |
| GET/POST | `/api/auth/oauth/{provider}/start` | Initiate OAuth (google/github) |
| GET | `/api/auth/oauth/{provider}/callback` | OAuth callback |
| POST | `/api/auth/admin/oidc` | Configure per-tenant OIDC (ADMIN role) |
| `/**` | `/api/v1/**` → Registry | Reverse-proxy all domain API traffic |

**Principal of a machine endpoint.** A user endpoint takes `@AuthenticationPrincipal Actor`. The OTLP Intake is a machine endpoint: its controller and service take the `ApiKey` principal, not `Actor`. The intake needs the tenant and the Intake Limit of the key, and `Actor` does not carry them. This is an accepted exception to the Actor rule of `AGENTS.md` (plan 037).

---

## Outbound Ports (Dependencies)

| Dependency | Type | Purpose |
|---|---|---|
| PostgreSQL (registry DB) | Spring Data JDBC | Read users, tenants, refresh_tokens, tenant_oidc_configs |
| Redis (Valkey) | Lua script via `RedisTemplate` | Rate-limit token buckets; keyed `rate_limit:apikey:{keyId}:default` (API key, 5.5), `rate_limit:tenant:{tenantId}:otlp` (Intake Limit, 5.9), `rate_limit:tenant:{tenantId}:{auth\|default}` (JWT present) or `rate_limit:ip:{ip}:{auth\|default}` (no JWT) |
| Resend API | REST (HTTP) | Send OTP and password-reset emails |
| Google / GitHub OAuth | REST (HTTP) | OAuth2 authorization code exchange |
| Registry service | Spring Cloud Gateway proxy | Forward `/api/v1/**` |

---

## Filter Chain (order)

1. `JwtAuthenticationFilter` — validates JWT; populates `SecurityContext`
2. `ApiKeyAuthenticationFilter` (5.5) — on the API Key Allowlist only: replaces the authentication with the key (looked up by SHA-256 in `api_keys`, no cache), or gives 401/403; elsewhere does nothing
3. `OtlpIntakeFilter` (5.9) — on `POST /api/otlp/v1/traces` only: consumes the Intake Limit of the tenant of the key (429), then takes one of `gateway.otlp.max-concurrent-per-tenant` permits of the tenant and one of `gateway.otlp.max-concurrent` permits of the gateway (503 with `Retry-After: 1`), before the body is read
4. `RateLimitFilter` — Redis token-bucket; short-circuits 429 on exhaustion; skips the per-key bucket on the OTLP path
5. `GuestWriteDenyFilter` — refuses guest writes
6. `TenantInjectionFilter` — strips/injects `X-Tenant-Id` and `X-User-Id`; for a key, signs the internal token with subject `apikey:<id>` and the key's scope roles, and strips `X-Cartogra-Api-Key`
7. `ProxyRequestLoggingFilter` — structured log per proxied request

**Socket read timeout.** `server.tomcat.connection-timeout` is 10 s (`GATEWAY_SOCKET_READ_TIMEOUT`) for all paths, because Tomcat cannot set it for one path. A request body that stops for 10 s fails, and the OTLP Intake then gives 408 `OTLP_TIMEOUT`. The ERROR dispatch to `/error` is permitted, and the gateway `ErrorController` writes the standard error envelope (ADR-0035). `server.tomcat.keep-alive-timeout` is 120 s (`GATEWAY_KEEP_ALIVE_TIMEOUT`). Without it, Tomcat uses the read timeout as the keep-alive time and closes idle connections after 10 s. Traefik keeps idle upstream connections for 90 s, so the keep-alive time must be longer, or a POST can get a 502.

---

## Kafka

| Topic | Direction | Purpose |
|---|---|---|
| `cartogra.observability.spans` | Produces | OTLP Intake (5.9, ADR-0035): minimised OTLP/JSON, record key = tenant ID, `acks=all`. The gateway is the only writer. 200 only after the ack of each record; a send error or timeout gives 503 with `Retry-After` |

The Gateway consumes no Kafka topic.

---

## Context Relationships

| Neighbour | Relationship | Notes |
|---|---|---|
| Service Catalog (Registry) | Open Host Service → Conformist | Gateway proxies all `/api/v1/**` to Registry; injects validated tenant context |
| Topology, Contract, Intelligence | Open Host Service → Conformist | Same proxy pattern (Phase 2/3/4) |
| Shared Kernel (`shared:common`) | Shared Kernel | Uses `ApiResponse`, `ApiError`, `ApiErrorResponse`, `ErrorCodes` |

---

## Key Files

| Path | Role |
|---|---|
| `src/main/java/.../config/SecurityConfig.java` | Spring Security filter chain + RBAC |
| `src/main/java/.../config/JwtConfig.java` | HS256 key config, token TTL |
| `src/main/java/.../config/RateLimitProperties.java` | Rate limit config props |
| `src/main/java/.../config/OAuthConfig.java` | Google + GitHub OAuth properties |
| `src/main/resources/application.yml` | All runtime config (JWT secret env var, OAuth keys, Resend key, Redis URL) |
| `src/test/resources/db/test-schema.sql` | In-memory schema for integration tests |

---

## ADRs

- ADR-0010 — Gateway is the sole JWT issuer (no separate auth microservice)
- ADR-0011 — httpOnly cookie + Bearer dual-auth strategy
- ADR-0012 — Servlet stack (Spring MVC) chosen over reactive (Spring WebFlux)
- ADR-0013 — Guest demo access deferred to Phase 5
- ADR-0019 — Guest enforcement via gateway-issued guest JWT + gateway method deny (Phase 4, amended 2026-10-28)
