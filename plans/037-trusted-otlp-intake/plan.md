# Trusted OTLP intake
Issue: #193  ·  Branch: `feat/5.9-trusted-otlp-intake`

## Linked issue
Issue #193, `[5.9] Trusted OTLP intake`, is open in `allanweber/cartogra`. The user confirmed this issue. The issue text has an old path, old status fields, and a per-key idea. This plan follows the interview and the redesign of 2026-11-30, and T29 corrects the roadmap.

## Branch name
Use `feat/5.9-trusted-otlp-intake`. This follows the repo strategy `feat/<story>-<name>`.

## Problem
Today the tenant on a span is not authenticated (ADR-0029). The collector reads `cartogra.tenant.id` from the span, or inserts `CARTOGRA_TENANT_ID`, and writes each span to Kafka without a check. The collector and Kafka are not exposed, so an external customer cannot send spans at all. The OpenTelemetry card in Settings → Connections is an inactive placeholder. The production collector stamps one fixed tenant (Halcyon), which works for one tenant only.

## Solution
A customer creates a `spans:write` API key in Settings → Connections → OpenTelemetry. Then the customer points a standard OTel SDK (or their own collector) at `https://cartogra.dev/api/otlp`, with the key in `X-Cartogra-Api-Key`. The gateway does all the work in one place:

1. It authenticates the key and applies the Intake Limit of the tenant.
2. It reads the body with hard limits on size, decompresses it, and decodes the OTLP protobuf or JSON.
3. It rejects a broken request with 400.
4. It keeps only the attributes that Topology reads, and sets the tenant of the key on each resource.
5. It produces the result to the Kafka topic `cartogra.observability.spans`, and returns 200 after the Kafka ack.

The collector leaves the span path. It keeps only Cartogra's own telemetry, and it has no Kafka exporter. The gateway is the only writer of the spans topic. The Halcyon samples send through the gateway with a key, as a customer does. The card shows the endpoint, a copy-paste snippet, the last span time, the observed edge count, the unknown service names, and the limit of the plan.

## User stories
1. As an admin, I want to create a `spans:write` key on the OpenTelemetry card, so that my services can send spans.
2. As an admin, I want to see the key one time only, so that the key does not stay visible in the UI.
3. As an admin, I want many `spans:write` keys, for example one for each service or environment, so that I can revoke one without a change to the others.
4. As an admin, I want a revoke to work on the next request, so that a leaked key stops at once.
5. As an admin, I want a copy-paste snippet with the endpoint, the header, and sampling, so that I can set up a service in a few minutes.
6. As a platform engineer, I want to use the standard `OTEL_EXPORTER_OTLP_ENDPOINT`, so that each OTel SDK and collector works without code.
7. As a platform engineer, I want to send OTLP/HTTP with protobuf or JSON, with or without gzip, so that I can keep the default SDK settings.
8. As a platform engineer, I want the default SDK attributes to be accepted and removed, so that I do not have to change the SDK config.
9. As a platform engineer, I want a clear 400 for a broken request, so that I can find the fault in my setup.
10. As a customer, I want my spans to go only to my tenant, so that no other tenant sees my services.
11. As a customer, I want Cartogra to keep only the attributes that it needs, so that URLs, SQL, and user data in my spans are not stored.
12. As a customer, I want a leaked `spans:write` key to be unable to read my catalog, so that the risk of a leak stays small.
13. As a customer, I want my pods to continue to run when Cartogra refuses a batch, so that the intake has no effect on my service.
14. As a member, I want to see when the last span came in, so that I know that the setup works.
15. As a member, I want to see the number of observed edges and the number of unknown service names, so that I know what the spans gave.
16. As a member, I want to see the Intake Limit of my plan, so that I know how much I can send.
17. As the operator, I want a limit for each tenant that comes from the plan, so that a free tenant cannot flood Kafka.
18. As the operator, I want to set a different limit for one tenant with SQL, so that a paying customer can get more.
19. As the operator, I want all keys of a tenant to share one limit, so that more keys do not give more capacity.
20. As the operator, I want the gateway to be the only writer of the spans topic, so that no span reaches Topology without a key check.
21. As the operator, I want limits on the body size, the decompressed size, the span count, and the parallel requests, so that the intake cannot stop login and the UI API with an OOM.
22. As the operator, I want the Halcyon samples to send through the gateway with a key, so that the production setup uses the customer path.
23. As a platform engineer, I want the two halves of one call to join when they arrive hours apart, so that services that send a few times a day still give edges.
24. As a developer, I want the e2e tests to send spans through the gateway, so that the tests prove the real path.

## Business rules
- **BR-1**: Only the gateway writes the Kafka topic `cartogra.observability.spans`. No collector config has a Kafka exporter. The collector receives only Cartogra's own telemetry. Its traces go to Tempo in dev, and to `nop` in the deployable config.
- **BR-2**: `POST /api/otlp/v1/traces` is on the API Key Allowlist with the scope `spans:write`. No key gives 401. A key that is not valid, revoked, or expired gives 401. A JWT without a key gives 403. A key without `spans:write` gives 403. One trailing slash is ignored.
- **BR-3**: The gateway accepts `Content-Type` `application/x-protobuf` or `application/json`, and `Content-Encoding` `gzip` or none. Other values give 415. The gateway counts the bytes while it reads. More than `gateway.otlp.max-body-bytes` (default 4 MiB) gives 413. When `Content-Length` is above the limit, the gateway gives 413 before it reads. More than `gateway.otlp.max-decoded-bytes` (default 8 MiB) after decompression gives 413. More than `gateway.otlp.max-spans` (default 5000) spans in one request gives 413. More than `gateway.otlp.max-attributes` (default 250,000) attributes in one request gives 413; dropped attributes count too. A body that does not arrive in `gateway.otlp.read-timeout` (default 10 s) gives 408 `OTLP_TIMEOUT` (security audit F1, F2).
- **BR-4**: The gateway rejects a broken request with 400 and an error that names the first fault. These are faults:
  - The body is not a valid `ExportTraceServiceRequest` in its content type.
  - A `traceId` is not 16 bytes, or is all zero. A `spanId` is not 8 bytes, or is all zero. A `parentSpanId` is not empty and is not 8 bytes.
  - A span `kind` is not 0 to 5.
  - A resource has spans and has no `service.name`, or a blank `service.name`.
  - An allowlisted attribute has the wrong type: `messaging.destination.temporary` must be a bool, and each other allowlisted attribute must be a string.
  - An allowlisted string value is longer than 256 characters, or has a control character.

  A request with no spans gives 200 and writes no record.
- **BR-5**: The gateway drops each attribute that is not on the allowlist. That is not a fault. The allowlist is the resource attribute `service.name`, and the span attributes `peer.service`, `server.address`, `db.system`, `db.namespace`, `db.name`, `rpc.system`, `http.request.method`, `http.method`, `messaging.system`, `messaging.destination.name`, and `messaging.destination.temporary`. The gateway also drops the span name, the times, the status, the events, the links, and the scope data. It removes each `cartogra.tenant.id` in the body, and sets the tenant of the key on each resource.
- **BR-6**: The gateway writes the result as OTLP/JSON in the shape that Topology's `OtlpTraceRequest` reads: hex IDs in lower case, and `kind` as a number. The record key is the tenant ID. The gateway starts a new record when the JSON of the current record passes 512 KiB. The producer uses `acks=all`. The gateway returns 200 only after the ack of each record. A Kafka error or a timeout (default 10 s) gives 503 with `Retry-After`. The OTel SDK then sends the request again.
- **BR-7**: A maximum of `gateway.otlp.max-concurrent` (default 4) intake requests are decoded at the same time in one gateway, and a maximum of `gateway.otlp.max-concurrent-per-tenant` (default 2) for each tenant (security audit F2). One more request gives 503 with `Retry-After: 1`, and the gateway does not read its body.
- **BR-8**: The response to a success is 200 with an empty `ExportTraceServiceResponse` in the content type of the request: an empty protobuf body, or `{}` for JSON. An error uses the gateway error envelope (JSON). The success response does not use the envelope, as for webhook receivers, because OTel SDKs expect the OTLP response.
- **BR-9**: Each tenant has one Intake Limit bucket (`rate_limit:tenant:<id>:otlp`). All keys of the tenant share it. The refill is `requests_per_day / 86400` tokens each second, and the capacity is the burst. The values come from the tenant override when it is set, else from the plan: Free 100/day burst 10, Business 50/s burst 100, Enterprise 100/s burst 200. An empty bucket gives 429 with `Retry-After`, before the gateway reads the body. The per-key default bucket of `RateLimitFilter` does not apply on this path. The IP bucket before the key lookup stays. On a Redis error the bucket fails open, as the default routes do.
- **BR-10**: Registry accepts the scope `spans:write` on key create. The existing rules stay: ADMIN only, plan `max_api_keys`, SHA-256 hash, the key shown one time, and audited create and revoke. A tenant can have many `spans:write` keys. The key name is a label only: a key can send spans for any service of its tenant.
- **BR-11**: `GET /api-keys?scope=<scope>` returns only the keys that have that scope, in the shared `PageResult`. An unknown scope gives 400.
- **BR-12**: Topology keeps one `span_intake_stats` row for each tenant. Each ingested batch of the tenant sets `last_span_at`, but only when the stored value is more than one minute old. A batch with only skipped spans also counts.
- **BR-13**: `GET /span-intake/status` (Topology) returns `lastSpanAt` (null when no span came in), `observedEdgeCount` (live observed edges), and `unresolvedServiceCount` (unresolved span services that are open). It needs an authenticated user of the tenant, guests included. It runs a fixed number of queries.
- **BR-14**: The default of `topology.span-links.ttl` is 24 h. A CLIENT or SERVER half waits up to 24 h for its partner.
- **BR-15**: The tenant response (`GET /api/auth/tenant`) gives the effective Intake Limit as `plan.otlpRequestsPerDay` and `plan.otlpBurst`, with the tenant override applied.
- **BR-16**: The OpenTelemetry card is active. It lists the `spans:write` keys (name, prefix, created, last used). An ADMIN can create a key with a name and a fixed `spans:write` scope, and can revoke a key. A new key shows one time with a snippet: `OTEL_EXPORTER_OTLP_ENDPOINT=<origin>/api/otlp`, `OTEL_EXPORTER_OTLP_PROTOCOL=http/protobuf`, `OTEL_EXPORTER_OTLP_HEADERS=X-Cartogra-Api-Key=<key>`, `OTEL_TRACES_SAMPLER=parentbased_traceidratio`, and `OTEL_TRACES_SAMPLER_ARG=0.01`. The card shows the status of BR-13 and the limit of BR-15, as "100/day" or "50/s".
- **BR-17**: No config stamps a tenant from the environment. `CARTOGRA_TENANT_ID`, `resource/tenant`, `filter/no-self`, and `kafka/spans` go away from compose, Helm, and `values-production.yaml`.
- **BR-18**: The Halcyon samples send to the gateway (`/api/otlp`) with `HALCYON_OTLP_API_KEY`. Without the key, a pod starts, sends no spans, and logs one warning.
- **BR-19**: ADR-0035 records the trusted intake and amends ADR-0029. The roadmap, the runbooks, the Helm README, the CONTEXT files, and the OpenAPI documents describe the new path.

## Scenarios
### S-1: No collector config writes to Kafka (BR-1, BR-17)
```gherkin
Given the collector configs of compose and Helm
When a reader searches them for kafka, CARTOGRA_TENANT_ID, and no-self
Then there is no match
```

### S-2: A valid key writes a minimised record with its tenant (BR-2, BR-5, BR-6, BR-8)
```gherkin
Given an active spans:write key of tenant A
When the client posts a gzip protobuf body with cartogra.tenant.id of tenant B, http.url, db.statement, an event, a link, and a name
Then the client gets 200 with an empty protobuf body
And one record with key A is on cartogra.observability.spans
And the record has tenant A, only the allowlisted attributes, no event, no link, and no name
```

### S-3: JSON input gives the same record (BR-3, BR-6)
```gherkin
Given an active spans:write key
When the client posts the same spans as OTLP/JSON without gzip
Then the client gets 200 with {} and the record is equal to the record of S-2
```

### S-4: Wrong credentials are refused (BR-2)
```gherkin
Given a revoked key, a ci:check key, and a signed-in user without a key
When each one posts to /api/otlp/v1/traces
Then the revoked key gets 401, the ci:check key gets 403, the user gets 403, and no record is written
```

### S-5: The size limits are checked (BR-3)
```gherkin
Given an active spans:write key
When the client posts 5 MiB, a gzip body that decompresses to 9 MiB, or 5001 spans
Then the gateway returns 413 and no record is written
And a body with Content-Type text/plain or Content-Encoding br gets 415
```

### S-6: A broken request is rejected (BR-4)
```gherkin
Given an active spans:write key
When the client posts a span with a traceId of 15 bytes
Then the gateway returns 400, the error names the traceId fault, and no record is written
And the same is true for a zero spanId, kind 9, a resource without service.name, a peer.service of 300 characters, and a body that is not OTLP
```

### S-7: Extra attributes are dropped, not rejected (BR-5)
```gherkin
Given an active spans:write key
When the client posts a span with telemetry.sdk.name, process.pid, and peer.service
Then the gateway returns 200 and the record has peer.service only
```

### S-8: Topology reads the record of the gateway (BR-6)
```gherkin
Given the golden record that the gateway writes for the fixture
When Topology's OtlpSpanParser reads it
Then it gives the tenant of the key and the same observations as the collector record of today
```

### S-9: A Kafka failure gives 503 (BR-6)
```gherkin
Given the Kafka producer cannot send
When the client posts a valid request
Then the gateway returns 503 with Retry-After after the send timeout
```

### S-10: Parallel decodes are limited (BR-7)
```gherkin
Given 4 intake requests are decoded at this time
When a fifth request arrives
Then the gateway returns 503 with Retry-After 1 and does not read the body
```

### S-11: All keys share one Intake Limit (BR-9)
```gherkin
Given a Free tenant with burst 10 and two spans:write keys
When the two keys send 6 requests each
Then 10 requests are accepted, 2 get 429 with Retry-After, and the per-key default bucket is not used
```

### S-12: A tenant override wins over the plan (BR-9, BR-15)
```gherkin
Given an Enterprise tenant with otlp_requests_per_day_override 43200000 and otlp_burst_override 1000
When the gateway looks up a key of that tenant
Then the Intake Limit is 500/s with burst 1000, and the tenant response shows the same values
```

### S-13: An admin creates a spans:write key (BR-10)
```gherkin
Given an admin of a Business tenant with 3 keys
When the admin creates a key named ledger-service with scope spans:write
Then the key is stored hashed, returned one time, and one audit event is written
```

### S-14: A non-admin cannot create a key (BR-10)
```gherkin
Given a member is signed in
When the member creates a spans:write key
Then the API returns 403
```

### S-15: The key list filters by scope (BR-11)
```gherkin
Given a tenant has one ci:check key and two spans:write keys
When the UI lists keys with scope=spans:write
Then the response has the two spans:write keys only
And scope=unknown gives 400
```

### S-16: The last span time is throttled (BR-12)
```gherkin
Given span_intake_stats has last_span_at 30 seconds ago
When a new batch of the tenant is ingested
Then last_span_at does not change
And when last_span_at is 2 minutes old, the next batch sets it to now
```

### S-17: The status endpoint returns the counts (BR-13)
```gherkin
Given a tenant has 3 live observed edges, 1 deleted observed edge, 2 open and 1 dismissed unresolved names, and a last span
When a member reads /span-intake/status
Then the response has lastSpanAt, observedEdgeCount 3, and unresolvedServiceCount 2
And for a tenant with no spans, lastSpanAt is null and both counts are 0
```

### S-18: Halves join after hours (BR-14)
```gherkin
Given the default configuration
When a CLIENT half is parked
Then its expires_at is 24 hours later
```

### S-19: The card creates a key and shows the snippet (BR-16)
```gherkin
Given an admin opens Settings → Connections → OpenTelemetry
When the admin creates a key named e2e-otel
Then the key shows one time with a snippet that has <origin>/api/otlp, the header, and the sampler
And the key list shows e2e-otel
```

### S-20: The card shows status and limit (BR-13, BR-15, BR-16)
```gherkin
Given the status endpoint returns a last span 2 hours ago, 34 edges, and 3 unknown names, and the plan has 100 requests/day
When the card renders
Then it shows "2 hours ago", 34, 3, and "100/day"
```

### S-21: The full path works and a revoked key stops at once (BR-2, BR-5, BR-16)
```gherkin
Given an admin created e2e-otel on the card
When the e2e test posts the fixture with a random tenant in the body through localhost:8080/api/otlp/v1/traces
Then the observed edge appears in the e2e tenant and the card shows the last span
And after the admin revokes e2e-otel, the next post gets 401
```

### S-22: Halcyon samples send through the gateway (BR-18)
```gherkin
Given HALCYON_OTLP_API_KEY is set
When an Halcyon pod starts tracing
Then the exporter posts to <HALCYON_OTLP_ENDPOINT>/v1/traces with X-Cartogra-Api-Key
And when HALCYON_OTLP_API_KEY is empty, the pod starts, makes no exporter, and logs one warning
```

### S-23: The docs describe the trusted path (BR-19)
```gherkin
Given this story is done
When a reader opens ADR-0035, ADR-0029, and roadmap 5.9
Then they describe /api/otlp/v1/traces, spans:write, the gateway as the only writer, the Intake Limit, and no unauthenticated tenant
```

## Data model
### Registry: `V022__otlp_intake_limits.sql`
`billing_plans` gets two columns. The migration fills the three plans.

| Column | Type | Constraint | free | business | enterprise |
|---|---|---|---|---|---|
| `otlp_requests_per_day` | `BIGINT` | `NOT NULL`, `> 0` | 100 | 4320000 (50/s) | 8640000 (100/s) |
| `otlp_burst` | `INT` | `NOT NULL`, `> 0` | 10 | 100 | 200 |

`tenants` gets two nullable columns. Null means "use the plan". An operator sets them with SQL. There is no UI and no API.

| Column | Type | Constraint |
|---|---|---|
| `otlp_requests_per_day_override` | `BIGINT` | Nullable, `> 0` |
| `otlp_burst_override` | `INT` | Nullable, `> 0` |

The `api_keys.scopes` column has no value check, so `spans:write` needs no migration. Existing data does not change.

### Topology: `V019__create_span_intake_stats.sql`
| Column | Type | Constraint |
|---|---|---|
| `tenant_id` | `UUID` | Primary key |
| `last_span_at` | `TIMESTAMPTZ` | `NOT NULL` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL`, default `now()` |

Enable and force RLS with the tenant policy of `V015__activate_rls.sql`. Grant the app role as `V018__grant_app_role_on_owner_tables.sql` does. The upsert is `INSERT … ON CONFLICT (tenant_id) DO UPDATE … WHERE span_intake_stats.last_span_at < excluded.last_span_at - interval '1 minute'`.

### Kafka record of the gateway
The topic and its consumer do not change. The value is OTLP/JSON with only these fields:

```json
{"resourceSpans":[{"resource":{"attributes":[
    {"key":"service.name","value":{"stringValue":"ledger"}},
    {"key":"cartogra.tenant.id","value":{"stringValue":"<tenant of the key>"}}]},
  "scopeSpans":[{"spans":[{"traceId":"<32 hex>","spanId":"<16 hex>","parentSpanId":"<16 hex or absent>","kind":3,
    "attributes":[{"key":"peer.service","value":{"stringValue":"payments"}}]}]}]}]}
```

`messaging.destination.temporary` is written as `{"boolValue":true}`.

## Decisions
1. Plan number 037, issue #193, branch `feat/5.9-trusted-otlp-intake`.
2. **The gateway decodes and produces to Kafka.** There is no collector and no second service on the customer path. The gateway already authenticates the key, so a second service would only move bytes, and it costs one more JVM on the single-node cluster (ADR-0032). The plan of 2026-11-29, in which the gateway forwards the body to a token-gated collector receiver, is rejected: the collector stayed a writer to Kafka, and the trust was a shared token plus a NetworkPolicy.
3. **The collector leaves the span path.** Remove `kafka/spans`, `traces/spans`, `resource/tenant`, `filter/no-self`, and `CARTOGRA_TENANT_ID`. Kafka and the collector stay without an Ingress. Kafka ACLs and SASL are out of scope: the threat is external senders, and they cannot reach Kafka.
4. **Reject a broken request, drop extra attributes** (user decision, 2026-11-30). Default OTel SDKs add attributes such as `telemetry.sdk.name` and `process.pid`. A reject on those would refuse every default setup.
5. **Memory protection** for the gateway (512 MiB limit in production): a bounded read of 4 MiB, a bounded gzip output of 8 MiB, 5000 spans, and 4 parallel decodes (BR-3, BR-7). The protobuf parse uses `CodedInputStream` with the recursion limit of the library and a size limit equal to the decoded limit. The rate limit and the parallel limit run before the gateway reads the body.
6. **Libraries:** `io.opentelemetry.proto:opentelemetry-proto` and `com.google.protobuf:protobuf-java` for the protobuf input. The JSON input uses Jackson with a small record model in the gateway, because OTLP/JSON uses hex IDs and `JsonFormat` of protobuf uses base64. Both inputs map to one model, and one writer makes the record. `spring-boot-starter-kafka` for the producer, with a config as `services/ingestion/.../KafkaConfig.java` and `StringSerializer` for the key and the value.
7. **Record shape** (BR-6): the shape that `OtlpTraceRequest` of Topology reads, so Topology does not change its parser. The topic carries raw OTLP, not the `EventEnvelope`, as ADR-0029 already says. A golden file `shared/test-support/src/main/resources/otlp/gateway-span-record.json` is the contract: the gateway test writes it, and the Topology test reads it.
8. **Endpoint** `POST /api/otlp/v1/traces`, so that `OTEL_EXPORTER_OTLP_ENDPOINT=<origin>/api/otlp` works. The roadmap path `/v1/otlp/traces` is not correct. OTLP/HTTP only, no gRPC. The ingress already routes `/api` to the gateway. The endpoint is a controller in the gateway, not a proxied route.
9. **The controller takes `@AuthenticationPrincipal ApiKey`** (the principal of `ApiKeyAuthentication`), and gives the `ApiKey` to the service. It does not call `SecurityContextHolder`.
10. **Intake Limit for each tenant, from the plan**, with SQL overrides on `tenants` (BR-9). The limit is not for each key. More keys must not give more capacity. The tenant and plan values come in the same query as the key lookup (one query for each request).
11. **No limit of request rate for each key** and no daily cap for each key. These were replaced by decision 10. The IP bucket before the key lookup stays.
12. **Retries:** 429 and 503 have `Retry-After`, and the OTel SDKs send the request again. 400, 413, and 415 are final, as the OTLP specification says. A retry after a partial write can give a duplicate span. Topology upserts edges and parks halves by span ID, so a duplicate does not give a wrong edge.
13. **Client guidance, not enforcement:** the snippet sets 1% parent-based sampling. Parent-based sampling keeps both halves of a trace together. Topology needs few spans, because edges change rarely.
14. **Join wait** `topology.span-links.ttl` changes from 5 min to 24 h (BR-14), because customers can send a few times a day.
15. **Status fields:** last span, observed edge count, unresolved name count, and the plan limit. There is no quarantine count. A batch of a tenant with no graph node is quarantined (`TENANT_UNKNOWN`), but it still sets `last_span_at` first (T36), and the card tells the user to register a service. Only `last_span_at` is stored. The counts are queries on existing tables.
16. **Topology keeps its tenant checks** (`requireAttributedTenant`) as a second guard. The quarantine metrics stay.
17. **Keys:** many `spans:write` keys for each tenant (plan `max_api_keys`). The name is a label and does not bind the key to a service.
18. **Halcyon samples:** they send to `http://gateway.cartogra.svc.cluster.local:8080/api/otlp` with `HALCYON_OTLP_API_KEY` from a Secret in the namespace of the Halcyon pods, `optional: true`. An admin creates the key in the UI after the deploy. The samples can be recreated, so this needs no other design.
19. **ApiKeyCreateDialog** gets a `fixedScope` prop. The card opens it with `spans:write`. The API keys page also offers the `spans:write` scope.
20. **ADR-0035** "Trusted OTLP intake in the gateway" amends ADR-0029 point 2 and its "spoofable until 5.9" consequence.

## Test seams
- Gateway: `ApiKeyAllowlistTest` (unit). `JdbcApiKeyRepositoryIT` (existing seam for the key lookup). `OtlpRequestDecoderTest`, `OtlpSpanSanitizerTest`, and `OtlpSpanRecordWriterTest` (unit, no container). A new `OtlpIntakeIT` with Postgres, Redis, and `KafkaTestSupport` of `shared:test-support`. It reads the records from the topic. It is the highest seam for BR-2 to BR-9. `TenantControllerIT` for the tenant response.
- Registry: `ApiKeyServiceTest` (unit), `ApiKeyControllerIT`, and a migration IT for the plan columns. `WriteAuthorizationIT` keeps the guest 403 sweep.
- Topology: `OtlpSpanParserTest` reads the golden record (S-8). `RowLevelSecurityIT` (existing sweep), `SpanIntakeStatsRepositoryIT`, `SpanIntakeStatusControllerIT`, and `SpanLinkPropertiesTest`.
- Collector: no Java seam. A search of the config files (S-1).
- Seed: `tracing.test.ts` (unit, vitest) for the exporter headers.
- Frontend: vitest with `apiFetch` and `apiMutate` mocks for the card and the dialog. Playwright for the full flow.

## E2E coverage
- New `frontend/e2e/otel-intake.spec.ts`: an admin creates a key on the card, sees the snippet, posts the fixture through `http://localhost:8080/api/otlp/v1/traces` with a random tenant in the body, sees the last span and the edge in the status, revokes the key, and gets 401 on the next post (S-19, S-21).
- Changed `frontend/e2e/demo-flow.spec.ts`: the test creates a `spans:write` key through the API and posts through the gateway. The default of `E2E_OTLP_TRACES_URL` becomes `http://localhost:8080/api/otlp/v1/traces`.
- Before an e2e run, check what runs on port 8080 (AGENTS.md). The user starts the compose stack. Do not start containers.

## Tasks
### T1: Add the Intake Limit columns
- Implements: BR-9, BR-15, S-12
- Module: `services/registry`
- Files: `services/registry/src/main/resources/db/migration/V022__otlp_intake_limits.sql`, `services/registry/src/test/java/io/cartogra/registry/OtlpIntakeLimitMigrationIT.java`
- Depends on: none
- Change: Add `otlp_requests_per_day` and `otlp_burst` to `billing_plans` with the values of the data model. Add the two nullable override columns to `tenants`. Add the `> 0` checks.
- Test: `OtlpIntakeLimitMigrationIT.plansHaveIntakeLimitsAndOverridesAreNullable` (integration)
- Done when: Flyway applies V022, the three plans have the values, and an override of 0 is refused.

### T2: Accept the spans:write scope
- Implements: BR-10, S-13, S-14
- Module: `services/registry`
- Files: `services/registry/src/main/java/io/cartogra/registry/domain/ApiKeyScope.java`, `services/registry/src/test/java/io/cartogra/registry/domain/ApiKeyServiceTest.java`, `services/registry/src/test/java/io/cartogra/registry/api/ApiKeyControllerIT.java`
- Depends on: none
- Change: Add `SPANS_WRITE("spans:write")`. Change nothing in the create rules.
- Test: `ApiKeyServiceTest.createsSpansWriteKey` (unit) and `ApiKeyControllerIT.memberCannotCreateSpansWriteKey` (integration)
- Done when: An admin creates a `spans:write` key with one audit event, and a member gets 403.

### T3: Filter the key list by scope
- Implements: BR-11, S-15
- Module: `services/registry`
- Files: `services/registry/src/main/java/io/cartogra/registry/api/ApiKeyController.java`, `services/registry/src/main/java/io/cartogra/registry/domain/ApiKeyService.java`, `services/registry/src/main/java/io/cartogra/registry/repository/ApiKeyRepository.java`, `services/registry/src/main/java/io/cartogra/registry/infrastructure/jdbc/JdbcApiKeyRepository.java`, `services/registry/src/test/java/io/cartogra/registry/api/ApiKeyControllerIT.java`
- Depends on: T2
- Change: Add an optional `scope` query parameter. Parse it with `ApiKeyScope.parse` (400 when unknown). Filter in SQL with `:scope = ANY(scopes)`. Keep `PageResult`.
- Test: `ApiKeyControllerIT.listFiltersByScope` (integration)
- Done when: `scope=spans:write` returns only those keys, the total is correct, and `scope=unknown` gives 400.

### T4: Put the OTLP endpoint on the allowlist
- Implements: BR-2, S-4
- Module: `services/gateway`
- Files: `services/gateway/src/main/java/io/cartogra/gateway/config/ApiKeyAllowlist.java`, `services/gateway/src/test/java/io/cartogra/gateway/config/ApiKeyAllowlistTest.java`
- Depends on: none
- Change: Add `POST /api/otlp/v1/traces` → `spans:write`. Add a constant for the path, for T6 and T10.
- Test: `ApiKeyAllowlistTest.otlpTracesNeedsSpansWrite` (unit)
- Done when: The POST and the trailing-slash form return `spans:write`, and GET returns empty.

### T5: Read the Intake Limit with the key
- Implements: BR-9, S-12
- Module: `services/gateway`
- Files: `services/gateway/src/main/java/io/cartogra/gateway/domain/ApiKey.java`, `services/gateway/src/main/java/io/cartogra/gateway/domain/IntakeLimit.java`, `services/gateway/src/main/java/io/cartogra/gateway/infrastructure/jdbc/JdbcApiKeyRepository.java`, `services/gateway/src/test/java/io/cartogra/gateway/infrastructure/jdbc/JdbcApiKeyRepositoryIT.java`
- Depends on: T1
- Change: `findActiveByHash` joins `tenants` and `billing_plans` in the same query. It returns `IntakeLimit(requestsPerDay, burst)` with `COALESCE(override, plan value)`. Add the limit to the `ApiKey` record.
- Test: `JdbcApiKeyRepositoryIT.findActiveByHashReturnsIntakeLimitWithOverride` (integration)
- Done when: A Business key gives 4320000/100, and a tenant with overrides gives the override values, in one query.

### T6: Apply the Intake Limit and the parallel limit
- Implements: BR-7, BR-9, S-10, S-11
- Module: `services/gateway`
- Files: `services/gateway/src/main/java/io/cartogra/gateway/config/OtlpIntakeFilter.java`, `services/gateway/src/main/java/io/cartogra/gateway/config/OtlpIntakeProperties.java`, `services/gateway/src/main/java/io/cartogra/gateway/config/RateLimitFilter.java`, `services/gateway/src/main/java/io/cartogra/gateway/config/SecurityFilterRegistrationConfig.java`, `services/gateway/src/main/resources/application.yml`, `services/gateway/src/test/java/io/cartogra/gateway/config/OtlpIntakeFilterTest.java`
- Depends on: T4, T5
- Change: Add `OtlpIntakeProperties` (`gateway.otlp.*`: `max-body-bytes` 4194304, `max-decoded-bytes` 8388608, `max-spans` 5000, `max-concurrent` 4, `send-timeout` 10s, `record-max-bytes` 524288). A filter after `ApiKeyAuthenticationFilter`, on the OTLP path only. It consumes `RateLimiter.consume("tenant:<id>", "otlp", requestsPerDay / 86400.0, burst, false)`. An empty bucket gives 429 with `Retry-After`. Then it takes a permit of a `Semaphore(max-concurrent)` without a wait. No permit gives 503 with `Retry-After: 1`. The filter gives the permit back in `finally`. `RateLimitFilter` skips its per-key default bucket on the OTLP path.
- Test: `OtlpIntakeFilterTest.appliesTenantBucketAndParallelLimit` (unit)
- Done when: 429 and 503 are written as specified, two keys of one tenant use one bucket name, the default bucket is not called, and a permit is given back after an exception.

### T7: Decode the OTLP body
- Implements: BR-3, BR-4, S-3, S-5, S-6
- Module: `services/gateway`
- Files: `services/gateway/build.gradle.kts`, `services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpRequestDecoder.java`, `services/gateway/src/main/java/io/cartogra/gateway/domain/IntakeBatch.java`, `services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpJsonRequest.java`, `services/gateway/src/main/java/io/cartogra/gateway/domain/exception/OtlpIntakeException.java`, `shared/common/src/main/java/io/cartogra/common/api/ErrorCodes.java`, `services/gateway/src/test/java/io/cartogra/gateway/domain/OtlpRequestDecoderTest.java`
- Depends on: none
- Change: Add `io.opentelemetry.proto:opentelemetry-proto` and `com.google.protobuf:protobuf-java`. The decoder takes the content type, the content encoding, the `Content-Length`, and the `InputStream`. It does a bounded read, a bounded gzip, and a protobuf parse (`CodedInputStream`) or a JSON parse (`OtlpJsonRequest` records), as BR-3 and decision 5 say. It maps both inputs to `IntakeBatch`: resources with all their attributes, and spans with ID bytes, kind, and attributes. Each fault throws `OtlpIntakeException(status, errorCode, message)`. Add the error codes `OTLP_MALFORMED`, `OTLP_TOO_LARGE`, and `OTLP_UNSUPPORTED_MEDIA_TYPE`.
- Test: `OtlpRequestDecoderTest` (unit): protobuf, JSON, and gzip give the same `IntakeBatch`; 4 MiB + 1 byte, a gzip bomb of 9 MiB, `text/plain`, `br`, and garbage bytes give the specified errors.
- Done when: The test passes, and the gzip bomb test never holds more than the limit in memory (the read stops at the limit).

### T8: Validate and minimise the spans
- Implements: BR-4, BR-5, S-2, S-6, S-7
- Module: `services/gateway`
- Files: `services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpSpanSanitizer.java`, `services/gateway/src/main/java/io/cartogra/gateway/domain/SanitizedBatch.java`, `services/gateway/src/test/java/io/cartogra/gateway/domain/OtlpSpanSanitizerTest.java`
- Depends on: T7
- Change: `sanitize(IntakeBatch, UUID tenantId)` checks the span count of BR-3 and the faults of BR-4, in order, and throws `OtlpIntakeException` on the first fault. It keeps only the allowlist of BR-5 and sets `cartogra.tenant.id` to the tenant of the key on each resource. It drops the resources that have no spans.
- Test: `OtlpSpanSanitizerTest` (unit): each fault of BR-4 gives 400 with its message; 5001 spans give 413; `telemetry.sdk.name` and `http.url` are dropped; a body tenant is replaced.
- Done when: The test passes.

### T9: Write the Kafka records
- Implements: BR-6, S-2, S-8, S-9
- Module: `services/gateway`
- Files: `services/gateway/build.gradle.kts`, `services/gateway/src/main/java/io/cartogra/gateway/config/KafkaConfig.java`, `services/gateway/src/main/java/io/cartogra/gateway/infrastructure/kafka/OtlpSpanRecordWriter.java`, `services/gateway/src/main/resources/application.yml`, `shared/test-support/src/main/resources/otlp/gateway-span-record.json`, `services/gateway/src/test/java/io/cartogra/gateway/infrastructure/kafka/OtlpSpanRecordWriterTest.java`
- Depends on: T8
- Change: Add `spring-boot-starter-kafka`. Add a producer config with `acks=all`, `StringSerializer` for the key and the value, and `delivery.timeout.ms` from `send-timeout`. Set `spring.kafka.bootstrap-servers` to `${SPRING_KAFKA_BOOTSTRAP_SERVERS:localhost:9092}`. The writer turns a `SanitizedBatch` into the JSON of the data model, starts a new record at `record-max-bytes`, sends each record with the tenant ID as the key and the `traceparent` header, and waits for all acks. A send error or a timeout throws `ServiceUnavailableException`, with `Retry-After`.
- Test: `OtlpSpanRecordWriterTest` (unit, with a mock `KafkaTemplate`): the record of the fixture is equal to `gateway-span-record.json`; a large batch gives more than one record and each record is below the limit; a failed future gives 503.
- Done when: The test passes.

### T10: Add the intake endpoint
- Implements: BR-2, BR-3, BR-5, BR-6, BR-8, BR-9, S-2, S-3, S-4, S-5, S-6, S-7, S-9, S-11
- Module: `services/gateway`
- Files: `services/gateway/src/main/java/io/cartogra/gateway/api/OtlpIntakeController.java`, `services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpIntakeService.java`, `services/gateway/src/main/java/io/cartogra/gateway/api/GlobalExceptionHandler.java`, `services/gateway/src/main/java/io/cartogra/gateway/config/SecurityConfig.java`, `services/gateway/src/test/java/io/cartogra/gateway/OtlpIntakeIT.java`, `services/gateway/build.gradle.kts`
- Depends on: T6, T9
- Change: `POST /api/otlp/v1/traces` takes `@AuthenticationPrincipal ApiKey` and the raw `InputStream`. The service calls the decoder, the sanitizer, and the writer. The response follows BR-8. `GlobalExceptionHandler` maps `OtlpIntakeException` to its status and the envelope. Confirm that the security config sends this path only through API key auth, and that the gateway proxy routes do not match it. Add `testcontainers-kafka` to the test dependencies if `KafkaTestSupport` needs it.
- Test: `OtlpIntakeIT.writesMinimisedRecordWithKeyTenant`, `OtlpIntakeIT.jsonAndProtobufGiveSameRecord`, `OtlpIntakeIT.refusesWrongCredentials`, `OtlpIntakeIT.refusesOversizeAndBrokenRequests`, `OtlpIntakeIT.tenantBucketIsSharedByKeys` (integration, Kafka Testcontainers)
- Done when: S-2 to S-7 and S-11 pass against the real topic, and no record is written for a refused request.

### T11: Show the effective Intake Limit in the tenant response
- Implements: BR-15, S-12
- Module: `services/gateway`
- Files: `services/gateway/src/main/java/io/cartogra/gateway/domain/BillingPlan.java`, `services/gateway/src/main/java/io/cartogra/gateway/infrastructure/jdbc/JdbcBillingPlanRepository.java`, `services/gateway/src/main/java/io/cartogra/gateway/api/dto/PlanResponse.java`, `services/gateway/src/main/java/io/cartogra/gateway/api/TenantController.java`, `services/gateway/src/main/java/io/cartogra/gateway/domain/Tenant.java`, `services/gateway/src/test/java/io/cartogra/gateway/api/TenantControllerIT.java`
- Depends on: T1
- Change: Read the two plan columns and the two tenant overrides. `PlanResponse` gets `otlpRequestsPerDay` and `otlpBurst`, with the override applied for the tenant of the request.
- Test: `TenantControllerIT.tenantShowsEffectiveIntakeLimit` (integration)
- Done when: A Free tenant shows 100/10, and a tenant with overrides shows the override values.

### T12: Read the record of the gateway in Topology
- Implements: BR-6, S-8
- Module: `services/topology`
- Files: `services/topology/src/test/java/io/cartogra/topology/infrastructure/otel/OtlpSpanParserTest.java`, `services/topology/src/main/java/io/cartogra/topology/config/SpanLinkConfig.java`, `services/topology/src/main/java/io/cartogra/topology/infrastructure/kafka/OtelSpanWorker.java`
- Depends on: T9
- Change: Add a test that reads `otlp/gateway-span-record.json` from the classpath and maps it. Change the comments that say "written by the collector" to "written by the gateway". Change no parser code, unless the test fails.
- Test: `OtlpSpanParserTest.readsGatewayRecord` (unit)
- Done when: The test gives the tenant and the observations of the fixture.

### T13: Store the last span time for each tenant
- Implements: BR-12, S-16
- Module: `services/topology`
- Files: `services/topology/src/main/resources/db/migration/V019__create_span_intake_stats.sql`, `services/topology/src/main/java/io/cartogra/topology/repository/SpanIntakeStatsRepository.java`, `services/topology/src/main/java/io/cartogra/topology/infrastructure/jdbc/JdbcSpanIntakeStatsRepository.java`, `services/topology/src/test/java/io/cartogra/topology/infrastructure/jdbc/SpanIntakeStatsRepositoryIT.java`, `services/topology/src/test/java/io/cartogra/topology/RowLevelSecurityIT.java`
- Depends on: none
- Change: Create the table of the data model with RLS and grants. Add `touch(tenantId, now)` with the throttled upsert and `find(tenantId)`.
- Test: `SpanIntakeStatsRepositoryIT.touchIsThrottledToOneMinute` (integration) and `RowLevelSecurityIT` (integration)
- Done when: A touch 30 s after the last one changes nothing, a touch 2 min after it sets the value, and RLS isolates tenants.

### T14: Record the last span on each batch
- Implements: BR-12, S-16
- Module: `services/topology`
- Files: `services/topology/src/main/java/io/cartogra/topology/domain/ObservedDependencyService.java`, `services/topology/src/test/java/io/cartogra/topology/domain/ObservedDependencyServiceTest.java`
- Depends on: T13
- Change: `ingest` calls `SpanIntakeStatsRepository.touch(tenantId, now)` one time for each batch, also when all spans are skipped.
- Test: `ObservedDependencyServiceTest.ingestTouchesIntakeStatsOncePerBatch` (unit)
- Done when: One batch with only skipped spans calls `touch` one time.

### T15: Return the intake status
- Implements: BR-13, S-17
- Module: `services/topology`
- Files: `services/topology/src/main/java/io/cartogra/topology/api/SpanIntakeStatusController.java`, `services/topology/src/main/java/io/cartogra/topology/api/dto/SpanIntakeStatusResponse.java`, `services/topology/src/main/java/io/cartogra/topology/domain/SpanIntakeStatusService.java`, `services/topology/src/main/java/io/cartogra/topology/repository/DependencyRepository.java`, `services/topology/src/main/java/io/cartogra/topology/infrastructure/jdbc/JdbcDependencyRepository.java`, `services/topology/src/test/java/io/cartogra/topology/api/SpanIntakeStatusControllerIT.java`
- Depends on: T13
- Change: `GET /span-intake/status` returns `lastSpanAt`, `observedEdgeCount`, and `unresolvedServiceCount`, with three fixed queries. Reuse the count of open unresolved names if one exists, else add one.
- Test: `SpanIntakeStatusControllerIT.returnsLastSpanAndCounts` (integration)
- Done when: S-17 passes for a tenant with data and for a tenant with no data.

### T16: Wait 24 hours for the other half
- Implements: BR-14, S-18
- Module: `services/topology`
- Files: `services/topology/src/main/resources/application.yml`, `services/topology/src/main/java/io/cartogra/topology/config/SpanLinkProperties.java`, `services/topology/src/test/java/io/cartogra/topology/config/SpanLinkPropertiesTest.java`
- Depends on: none
- Change: Change the default of `TOPOLOGY_SPAN_LINKS_TTL` from `PT5M` to `PT24H`, and the Java default if there is one. Update the tests that expect 5 minutes.
- Test: `SpanLinkPropertiesTest.defaultTtlIsTwentyFourHours` (unit)
- Done when: The bound default is 24 h and the topology tests pass.

### T17: Remove the Kafka path from the Helm collector
- Implements: BR-1, BR-17, S-1
- Module: `infra/helm`
- Files: `infra/helm/cartogra/charts/collector/files/otel-collector.yml`, `infra/helm/cartogra/charts/collector/values.yaml`, `infra/helm/cartogra/charts/collector/Chart.yaml`, `infra/helm/cartogra/values-production.yaml`, `infra/helm/cartogra/README.md`
- Depends on: none
- Change: In the collector config, remove `kafka/spans`, the `traces/spans` pipeline, `resource/tenant`, and `filter/no-self`. Add a `traces` pipeline from `otlp` to `nop`. Remove `KAFKA_BROKERS` and `CARTOGRA_TENANT_ID` from the collector values and from `values-production.yaml`. Change the header comments, the chart description, and the README: the collector receives only Cartogra's own telemetry, and the gateway writes the spans topic.
- Test: Check `helm lint infra/helm/cartogra`, `! rg -n 'kafka|CARTOGRA_TENANT_ID|no-self' infra/helm/cartogra/charts/collector`, and that the `collector:` block of `values-production.yaml` has no `CARTOGRA_TENANT_ID` or Kafka setting.
- Done when: Lint passes and the search has no match.

### T18: Remove the Kafka path from the compose collectors
- Implements: BR-1, BR-17, S-1
- Module: `infra/docker-compose`
- Files: `infra/docker-compose/otel-collector.yml`, `infra/docker-compose/docker-compose.dev.yml`, `infra/docker-compose/docker-compose.yml`
- Depends on: T17
- Change: In the dev config, remove `kafka/spans`, `traces/spans`, `resource/tenant`, and `filter/no-self`. Keep the Tempo, metrics, and logs pipelines. Remove `CARTOGRA_TENANT_ID` and the Kafka settings of the collector from both compose files. Remove the collector `depends_on: kafka` if it has one. The gateway already has `SPRING_KAFKA_BOOTSTRAP_SERVERS` in `docker-compose.yml`. In dev, the gateway uses the default `localhost:9092`.
- Test: Check `docker compose -f infra/docker-compose/docker-compose.dev.yml config -q` and the same for `docker-compose.yml`, and `! rg -n 'kafka|CARTOGRA_TENANT_ID|no-self' infra/docker-compose/otel-collector.yml`. The check starts no container.
- Done when: Both configs are valid and the search has no match.

### T19: Send Halcyon spans with an API key
- Implements: BR-18, S-22
- Module: `seed/halcyon-pay`
- Files: `seed/halcyon-pay/app/tracing.ts`, `seed/halcyon-pay/app/server.ts`, `seed/halcyon-pay/test/tracing.test.ts`
- Depends on: none
- Change: Read `HALCYON_OTLP_API_KEY`. When it is set, the exporter sends `X-Cartogra-Api-Key`. When it is empty, make no exporter and log one warning. Remove the `cartogra.tenant.id` resource attribute.
- Test: `tracing.test.ts › sends the API key header and skips the exporter without a key` (unit)
- Done when: The test passes and `cd seed/halcyon-pay && pnpm typecheck && pnpm test` passes.

### T20: Point the Halcyon chart at the gateway
- Implements: BR-18, S-22
- Module: `infra/helm`
- Files: `infra/helm/halcyon/values.yaml`, `infra/helm/halcyon/templates/services.yaml`
- Depends on: T19
- Change: `otlpEndpoint: http://gateway.cartogra.svc.cluster.local:8080/api/otlp`. Add `HALCYON_OTLP_API_KEY` from a Secret in the namespace of the Halcyon pods (value `otlpKeySecretName`, key `HALCYON_OTLP_API_KEY`), `optional: true`.
- Test: Check `helm lint infra/helm/halcyon --set image.tag=x` and `helm template infra/helm/halcyon --set image.tag=x | rg HALCYON_OTLP_API_KEY`.
- Done when: Lint passes and each Halcyon Deployment has the optional Secret reference.

### T21: Let the create dialog fix the scope
- Implements: BR-10, BR-11, BR-16, S-19
- Module: `frontend`
- Files: `frontend/src/components/ApiKeyCreateDialog.tsx`, `frontend/src/hooks/useApiKeys.ts`, `frontend/src/test/components/ApiKeyCreateDialog.test.tsx`
- Depends on: T3
- Change: Add a `fixedScope` prop. When it is set, hide the scope choice and send that scope. Without it, offer `ci:check` and `spans:write`. `useApiKeys` takes an optional scope and sends `?scope=`.
- Test: `ApiKeyCreateDialog.test.tsx › sends the fixed scope` (unit)
- Done when: With `fixedScope="spans:write"`, the request body has `scopes: ["spans:write"]` and no scope control.

### T22: Activate the OpenTelemetry card
- Implements: BR-16, S-19, S-21
- Module: `frontend`
- Files: `frontend/src/routes/_authenticated/settings.connections.tsx`, `frontend/src/components/OtelIntakeDialog.tsx`, `frontend/src/components/OtelIntakeSnippet.tsx`, `frontend/src/test/components/OtelIntakeDialog.test.tsx`
- Depends on: T21
- Change: Set `active: true`. A click opens `OtelIntakeDialog`. It lists `spans:write` keys, gives an ADMIN create and revoke, and shows the new key one time with the snippet of BR-16 (origin from `window.location.origin`). Use `ApiKeyRevealDialog` if it fits. Follow `DESIGN.md`.
- Test: `OtelIntakeDialog.test.tsx › lists keys, creates one, and shows the snippet once` (unit)
- Done when: The snippet has `<origin>/api/otlp`, the header with the key, and the sampler, and a member sees no create or revoke control.

### T23: Show the intake status and limit
- Implements: BR-13, BR-15, BR-16, S-20
- Module: `frontend`
- Files: `frontend/src/components/OtelIntakeStatus.tsx`, `frontend/src/components/OtelIntakeDialog.tsx`, `frontend/src/lib/registry-types.ts`, `frontend/src/test/components/OtelIntakeStatus.test.tsx`
- Depends on: T22
- Change: Read `/v1/topology/span-intake/status` and `plan.otlpRequestsPerDay` and `plan.otlpBurst` from `/auth/tenant`. Show the relative last span time ("No spans yet" when null), the edge count, the unknown name count, and the limit: "N/s" when the value divides by 86400, else "N/day".
- Test: `OtelIntakeStatus.test.tsx › shows last span, counts, and limit` (unit)
- Done when: S-20 renders as specified, and Business shows "50/s".

### T24: Open the dialog from the Connections page
- Implements: BR-16, S-19
- Module: `frontend`
- Files: `frontend/src/test/routes/settings.connections.test.tsx`
- Depends on: T22
- Change: Add a route test: the OpenTelemetry card is active, and a click opens `OtelIntakeDialog`. Add the test file if it is not there.
- Test: `settings.connections.test.tsx › opens the OpenTelemetry dialog` (unit)
- Done when: `pnpm test` passes.

### T25: Test the card flow end to end
- Implements: BR-2, BR-5, BR-16, S-19, S-21
- Module: `frontend`
- Files: `frontend/e2e/otel-intake.spec.ts`, `frontend/e2e/fixtures/client-peer-service.json`
- Depends on: T10, T15, T18, T23
- Change: The e2e flow of the section "E2E coverage". The fixture tenant is a random UUID, to prove the overwrite.
- Test: `otel-intake.spec.ts` (e2e)
- Done when: The spec passes against the local stack on 8080.

### T26: Send the demo-flow span through the gateway
- Implements: BR-2, BR-5, S-21
- Module: `frontend`
- Files: `frontend/e2e/demo-flow.spec.ts`
- Depends on: T10, T18
- Change: Create a `spans:write` key through the API, post with `X-Cartogra-Api-Key`, and change the default `E2E_OTLP_TRACES_URL`. Update the comment that says the collector `insert` keeps the tenant.
- Test: `demo-flow.spec.ts` (e2e)
- Done when: The observed edge appears as before.

### T27: Document the API
- Implements: BR-2, BR-3, BR-4, BR-8, BR-9, BR-11, BR-13, BR-15, BR-19, S-23
- Module: `docs/api`
- Files: `docs/api/gateway.openapi.yaml`, `docs/api/gateway-errors.openapi.yaml`, `docs/api/registry.openapi.yaml`, `docs/api/topology.openapi.yaml`
- Depends on: T3, T10, T11, T15
- Change: Gateway: `POST /api/otlp/v1/traces` (API key security, protobuf and JSON bodies, 200, 400, 401, 403, 413, 415, 429, 503), the new error codes, and the plan fields. Registry: the `spans:write` scope and the `scope` parameter. Topology: `/span-intake/status`.
- Test: The OpenAPI contract tests of each service that has one (for example `ContractEnvelopeContractTest`), or `npx @redocly/cli lint` on the files.
- Done when: The contract tests or the lint pass.

### T28: Record ADR-0035
- Implements: BR-19, S-23
- Module: `docs`
- Files: `docs/adr/0035-trusted-otlp-intake.md`, `docs/adr/0029-observed-edges-from-otel-spans.md`, `docs/adr/README.md`
- Depends on: none
- Change: Write ADR-0035 with decisions 2 to 7, 10, and 12. Record the rejected options: a token-gated collector receiver behind the gateway, a separate intake service, a reject of extra attributes, and limits for each key. Record the consequences: the gateway holds the decode risk, with the limits of decision 5. In ADR-0029, mark point 2 and the "spoofable until 5.9" consequence as amended by ADR-0035.
- Test: Check `rg -q 'ADR-0035' docs/adr/0029-observed-edges-from-otel-spans.md docs/adr/README.md`.
- Done when: The check passes.

### T29: Update the context files, the roadmap, and the runbooks
- Implements: BR-19, S-23
- Module: `docs`
- Files: `services/gateway/CONTEXT.md`, `services/topology/CONTEXT.md`, `CONTEXT-MAP.md`, `docs/roadmap.md`, `docs/runbooks/local-development.md`, `docs/runbooks/deployment.md`
- Depends on: T10, T18
- Change: Gateway context: the allowlist line adds `spans:write`, and the rate limit line adds the Intake Limit. The terms "OTLP Intake" and "Intake Limit" are already there. Topology context: the gateway writes the spans topic, the 24 h TTL, `span_intake_stats`, and the status endpoint. Context map: the path customer → gateway → Kafka → Topology. Roadmap 5.9: the path `/api/otlp/v1/traces`, the Intake Limit for each tenant, the status fields, and the Halcyon key step. Local runbook: create a key, then send to `localhost:8080/api/otlp`. Remove `CARTOGRA_TENANT_ID` and the "unauthenticated" limitation. Deployment runbook: the manual `HALCYON_OTLP_API_KEY` step, the override SQL, and the collector without Kafka.
- Test: Check `rg -q 'spans:write' services/gateway/CONTEXT.md && rg -q '24 h' services/topology/CONTEXT.md && ! rg -n 'CARTOGRA_TENANT_ID' docs/runbooks && rg -q '/api/otlp/v1/traces' docs/roadmap.md`.
- Done when: The check passes.

### T30: Give 408 for a stalled body and free the permits
- Implements: BR-3, BR-7, review N-1
- Module: `services/gateway`
- Files: `services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpRequestDecoder.java`, `services/gateway/src/main/resources/application.yml`, `services/gateway/src/test/java/io/cartogra/gateway/OtlpIntakeIT.java`, `services/gateway/src/test/java/io/cartogra/gateway/domain/OtlpRequestDecoderTest.java`
- Depends on: none
- Change: Bound each socket read of the intake body to `gateway.otlp.read-timeout`. `DeadlineInputStream` checks the deadline only between reads, so a read that blocks waits 60 s. Map a `SocketTimeoutException` and a passed deadline to 408 `OTLP_TIMEOUT`, not 400. The tenant permit and the gateway permit must be free after the 408. The socket read timeout is `server.tomcat.connection-timeout: ${GATEWAY_SOCKET_READ_TIMEOUT:10s}`, for the whole gateway. After the timeout, Tomcat sends an ERROR dispatch to `/error`: `SecurityConfig` permits the ERROR dispatch, and a gateway `ErrorController` writes the standard error envelope (408 on the OTLP path gives `OTLP_TIMEOUT`).
- Test: `OtlpIntakeIT.stalledBodyGives408AndFreesPermits` (integration): send the headers with `Content-Length: 100` and no body; assert 408 in less than 12 s; then a new request of the same tenant gets 200.
- Done when: The test passes, and `slowBodyGives408AfterTheReadTimeout` still passes.

### T31: Reject a body with the wrong shape
- Implements: BR-4, S-6, review N-3
- Module: `services/gateway`
- Files: `services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpRequestDecoder.java`, `services/gateway/src/test/java/io/cartogra/gateway/domain/OtlpRequestDecoderTest.java`
- Depends on: none
- Change: In JSON, accept only an array or `null` for `resourceSpans`, `scopeSpans`, `spans`, and `attributes`, and only an object or `null` for `resource` and `scope`. Each other token gives 400 `OTLP_MALFORMED`. In protobuf, a known field number with the wrong wire type gives 400. Unknown field numbers are still skipped.
- Test: `OtlpRequestDecoderTest.wrongShapeJsonGives400` and `OtlpRequestDecoderTest.knownFieldWithWrongWireTypeGives400` (unit)
- Done when: `{"resourceSpans": {}}`, `{"resourceSpans":[{"resource":[]}]}`, `"scopeSpans": {}`, and `"spans": {}` give 400, and the existing decoder tests pass.

### T32: Test the HTTP 503 of a Kafka failure
- Implements: S-9, AC-8, review F-3
- Module: `services/gateway`
- Files: `services/gateway/src/test/java/io/cartogra/gateway/OtlpIntakeIT.java`
- Depends on: none
- Change: Add a case where the record writer fails (a `@MockitoBean` or a stopped producer). Assert the HTTP status, the error envelope, and the `Retry-After` header.
- Test: `OtlpIntakeIT.kafkaFailureGives503WithRetryAfter` (integration)
- Done when: The test gives 503 with `Retry-After: 5` and the envelope of `GlobalExceptionHandler`.

### T33: Make the "no record" check read the topic
- Implements: S-4, S-5, S-6, review F-4
- Module: `services/gateway`
- Files: `services/gateway/src/test/java/io/cartogra/gateway/OtlpIntakeIT.java`
- Depends on: none
- Change: In `assertNoRecord`, poll until `consumer.assignment()` is not empty, then read to `endOffsets` before the assertion. Fail the test if the assignment does not come in 15 s.
- Test: `OtlpIntakeIT` (integration), all cases
- Done when: `assertNoRecord` cannot return before the consumer has read to the end offset.

### T34: Test the 24 h join wait from the configuration
- Implements: BR-14, S-18, review F-5
- Module: `services/topology`
- Files: `services/topology/src/test/java/io/cartogra/topology/config/SpanLinkPropertiesTest.java`, `services/topology/src/test/java/io/cartogra/topology/domain/ObservedDependencyServiceTest.java`
- Depends on: none
- Change: Bind the properties from `application.yml` (not only the Java default), and add a test that parks a CLIENT half and asserts its `expires_at` is 24 h later.
- Test: `SpanLinkPropertiesTest.applicationYmlDefaultIsTwentyFourHours` and `ObservedDependencyServiceTest.parkedHalfExpiresAfterTwentyFourHours` (unit)
- Done when: Both tests pass.

### T35: Remove idle tenant permits
- Implements: BR-7, code review (Spec c)
- Module: `services/gateway`
- Files: `services/gateway/src/main/java/io/cartogra/gateway/config/OtlpIntakeFilter.java`, `services/gateway/src/test/java/io/cartogra/gateway/config/OtlpIntakeFilterTest.java`
- Depends on: none
- Change: The map of tenant semaphores grows by one entry for each tenant and is never cleaned. Remove the entry when the last permit of the tenant returns, without a race (for example `computeIfPresent` with a use count).
- Test: `OtlpIntakeFilterTest.tenantPermitEntryIsRemovedWhenIdle` and `OtlpIntakeFilterTest.parallelLimitHoldsUnderConcurrency` (unit)
- Done when: After all requests of a tenant end, the map has no entry for it, and the parallel limit still holds.

### T36: Record the last span before the tenant check, and show a hint
- Implements: BR-12, BR-13, BR-16, decision 15, review F-2
- Module: `services/topology`, `frontend`
- Files: `services/topology/src/main/java/io/cartogra/topology/domain/ObservedDependencyService.java`, `services/topology/src/main/java/io/cartogra/topology/infrastructure/kafka/OtelSpanWorker.java`, `services/topology/src/test/java/io/cartogra/topology/domain/ObservedDependencyServiceTest.java`, `services/topology/src/test/java/io/cartogra/topology/infrastructure/kafka/OtelSpanWorkerIT.java`, `frontend/src/components/OtelIntakeStatus.tsx`, `frontend/src/test/components/OtelIntakeStatus.test.tsx`
- Depends on: none
- Change: When the tenant of a batch is a valid UUID but has no graph node (`TENANT_UNKNOWN`), call `touch(tenantId, now)` first, then quarantine as today. A missing or malformed tenant does not touch. On the card, when `lastSpanAt` is set and `observedEdgeCount` is 0, show "Spans arrive. Register a service to see edges."
- Test: `ObservedDependencyServiceTest.unknownTenantTouchesLastSpanThenQuarantines` (unit), `OtelSpanWorkerIT` existing `TENANT_UNKNOWN` case asserts `last_span_at` (integration), `OtelIntakeStatus.test.tsx › shows the register hint when spans arrive with no edges` (unit)
- Done when: The three tests pass, and the quarantine metrics and the DLQ do not change.

### T37: Obey the gateway standards
- Implements: code review (Standards 1), review F-7
- Module: `services/gateway`
- Files: `services/gateway/src/main/java/io/cartogra/gateway/config/RateLimitFilter.java`, `services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpRequestDecoder.java`, `services/gateway/src/test/java/io/cartogra/gateway/OtlpIntakeIT.java`, `services/gateway/build.gradle.kts`
- Depends on: T30, T31, T33
- Change: Remove each inline `//` comment of the diff (`.claude/rules/backend.md`). Put needed text in Javadoc, or a method name. Remove `spring-kafka-test` if no test uses it.
- Test: Check `git diff HEAD -U0 -- services/gateway | rg '^\+\s*//'` has no match, and `./gradlew :services:gateway:test` passes.
- Done when: The check has no match and the tests pass.

### T38: Use TanStack Table for the key list of the card
- Implements: BR-16, code review (Standards 2)
- Module: `frontend`
- Files: `frontend/src/components/OtelIntakeDialog.tsx`, `frontend/src/test/components/OtelIntakeDialog.test.tsx`
- Depends on: none
- Change: Replace the hand-built `<table>` with `useReactTable`, as in `settings.api-keys.tsx` (`.claude/rules/frontend.md`, Tables). Follow `DESIGN.md`.
- Test: `OtelIntakeDialog.test.tsx › lists keys, creates one, and shows the snippet once` (unit), e2e `otel-intake.spec.ts`
- Done when: The tests pass and `OtelIntakeDialog.tsx` has no raw `<table>`.

### T39: Correct the stale docs and record the exceptions
- Implements: BR-19, review F-6, N-2, code review (Standards 3)
- Module: `docs`
- Files: `docs/adr/0029-observed-edges-from-otel-spans.md`, `docs/adr/0035-trusted-otlp-intake.md`, `docs/roadmap.md`, `services/gateway/CONTEXT.md`
- Depends on: T30, T36
- Change:
  - ADR-0029:23: the TTL is 24 h, not 5 min.
  - Roadmap 5.9: remove the `HALCYON_OTLP_HEADERS` step; the Halcyon key is read from the Secret file.
  - ADR-0035: the gateway limit is 512 MiB, not 768 MiB. Decision 7: the gateway decodes protobuf by hand with `CodedInputStream` and drops non-allowlisted attributes during the decode; `opentelemetry-proto` is a test dependency only. Add the Kafka NetworkPolicy as defense in depth (not the trust model) and `-XX:+ExitOnOutOfMemoryError` for all JVMs. Add the 408 of a stalled body (T30) and the hint of T36.
  - Gateway CONTEXT.md: a machine endpoint (the OTLP intake) takes the `ApiKey` principal, not `Actor`, because it needs the tenant and the Intake Limit of the key.
- Test: Check `! rg -n 'TTL 5 min' docs/adr/0029-observed-edges-from-otel-spans.md && ! rg -n 'HALCYON_OTLP_HEADERS' docs/roadmap.md && ! rg -n '768 MiB' docs/adr/0035-trusted-otlp-intake.md && rg -q 'NetworkPolicy' docs/adr/0035-trusted-otlp-intake.md && rg -q 'ApiKey' services/gateway/CONTEXT.md`.
- Done when: The check passes.

## Acceptance criteria
- [ ] AC-1 Plan 037 uses issue #193 and branch `feat/5.9-trusted-otlp-intake`.
- [ ] AC-2 `POST /api/otlp/v1/traces` accepts only a `spans:write` key: 401 without a valid key, 403 for a JWT or another scope.
- [ ] AC-3 A tenant in the span body is always replaced by the tenant of the key.
- [ ] AC-4 The gateway is the only writer of `cartogra.observability.spans`. No collector config has a Kafka exporter, and no config stamps a tenant from the environment.
- [ ] AC-5 A broken request gives 400 and writes nothing. An attribute that is not on the allowlist is dropped, not rejected.
- [ ] AC-6 Kafka records have only the allowlisted attributes, with no events, no links, no name, and the tenant of the key.
- [ ] AC-7 A body above 4 MiB, a decoded body above 8 MiB, or more than 5000 spans gives 413. A wrong media type or encoding gives 415.
- [ ] AC-8 More than 4 parallel decodes give 503 with `Retry-After`. A Kafka failure gives 503.
- [ ] AC-9 The Intake Limit is for each tenant, from the plan or the tenant override, and is shared by all keys. Over the limit gives 429 with `Retry-After`.
- [ ] AC-10 Topology reads the record of the gateway without a parser change (golden file test).
- [ ] AC-11 The OpenTelemetry card creates, shows one time, lists, and revokes `spans:write` keys, and shows the snippet, the status, and the limit.
- [ ] AC-12 The default join wait is 24 h.
- [ ] AC-13 Halcyon samples send through the gateway with `HALCYON_OTLP_API_KEY`, and start without it.
- [ ] AC-14 ADR-0035, the roadmap, the runbooks, the CONTEXT files, and the OpenAPI documents describe the trusted path.
- [ ] AC-15 `./gradlew build` passes.
- [ ] AC-16 `cd frontend && pnpm lint && pnpm typecheck && pnpm test && pnpm build` passes.
- [ ] AC-17 `cd seed/halcyon-pay && pnpm typecheck && pnpm test` passes.
- [ ] AC-18 `cd frontend && pnpm test:e2e` passes, with `otel-intake.spec.ts` and the changed `demo-flow.spec.ts`.
- [ ] AC-19 `helm lint infra/helm/cartogra` and `helm lint infra/helm/halcyon --set image.tag=x` pass.
- [ ] AC-20 `/code-review` finds no open correctness finding.
- [ ] AC-21 `/security-review` finds no open finding above informational, or the PR records an accepted risk with its compensating control.

## Out of scope
- gRPC intake (4317) through the gateway.
- Metrics and logs intake for customers.
- A key bound to one service.
- A UI or API to set the tenant override. An operator uses SQL.
- Per-plan limits for the other routes. The unused `rate_limit_replenish` and `rate_limit_burst` plan columns stay unused.
- Kafka ACLs and SASL. Kafka is not exposed.
- The perf span producer of `infra/` (a load tool that writes the topic directly). It is not a sender of customer data.
- Automatic creation of the Halcyon key.
- Build-in-public content.

## Notes
- **Manual production step (the user does it, after merge, not the agent):** after the deploy, create a `spans:write` key for Halcyon in the UI and put it as `HALCYON_OTLP_API_KEY` in the Secret of the Halcyon pods. Until then, Halcyon sends no spans and the observed edges of Halcyon get old. Do not run anything against cartogra.dev or the production cluster.
- Deploy the gateway before or with the collector change. If the collector change goes first, no spans reach Kafka until the gateway is live. That is acceptable for a short time.
- Use the newest release of `opentelemetry-proto` that has Java classes, and use the `protobuf-java` version that it needs. Check that Trivy finds no HIGH or CRITICAL CVE in them.
- OTLP/JSON: `traceId` and `spanId` are hex strings, not base64. `kind` can be a number or the enum name (`SPAN_KIND_CLIENT`). Both forms must decode. `intValue` can be a string.
- `RateLimiter.consume` takes the refill as a double, so 100/day gives about 0.00116 tokens each second. `retryAfterSeconds` then gives 864 s for Free.
- `ApiKeyAuthenticator.authenticate` already does one query and a throttled `touchLastUsed`. T5 adds a join to the same query, not a second query. User-request paths must not have a query in a loop. The intake path does no database query after the key lookup.
- The `ApiKeyAuthenticationFilter` IP bucket ("apikey-lookup") stays before the key lookup.
- `TenantInjectionFilter` strips `X-Tenant-Id` from the client. The intake takes the tenant from the `ApiKey` principal only, never from a header or the body.
- Before e2e, check what runs on port 8080 (AGENTS.md). The user starts the compose stack. Do not start containers.

## Changes during execution
- 2026-11-30: The design changed before any code was kept. The gateway decodes, validates, minimises, and produces to Kafka. The collector leaves the span path. Reason: the user rejected the collector as a writer to Kafka. Not-allowed attributes are dropped, and broken requests are rejected (user decision).
- 2026-11-30: The T17 search now covers the `collector:` block of `values-production.yaml` only. Reason: the `kafka:` block of the Kafka broker must stay, so a search of the full file always matches.
- 2026-11-30: T20 mounts the optional Secret `halcyon-otlp` as a volume, and the pod reads the key from `HALCYON_OTLP_API_KEY_FILE`. `HALCYON_OTLP_API_KEY` as an env var still works locally. Reason: `.claude/rules/infra.md` forbids Secrets as env vars.
- 2026-11-30: `OtelIntakeStatus` reloads the status on each open and every 10 s while open (`staleTime: 0`). Reason: the global `staleTime` of 5 minutes showed "No spans yet" after the first span; the e2e test found it.
- 2026-12-01: The gateway decodes protobuf by hand with `CodedInputStream`, and streams JSON with Jackson tokens. It keeps only the allowlisted attributes during the decode and counts each attribute (`gateway.otlp.max-attributes`). `opentelemetry-proto` is a test dependency only, and no `OtlpJsonRequest` record model exists. `LimitedInputStream` bounds the bytes in place of `setSizeLimit`. Reason: the library decode kept all attributes in the heap, and a body of 8 KiB used 208 MiB (review round 1, F-1). User decision: keep the hand decoder.
- 2026-12-01: A Kafka failure throws `OtlpIntakeException.unavailable(...)`, not `ServiceUnavailableException`. The result is the same: 503 with `Retry-After: 5`. Reason: one exception type carries all intake faults.
- 2026-12-01: The security audit added `gateway.otlp.max-attributes`, `max-concurrent-per-tenant`, `read-timeout` with 408 `OTLP_TIMEOUT`, and `OtlpAttributeAllowlist`. Reason: security audit findings F1 and F2.
- 2026-12-01: The Kafka chart has a NetworkPolicy: only the Cartogra pods (kafka, gateway, registry, topology, contract, ingestion) reach port 9092. It is defense in depth, not the trust model of decision 2. User decision: keep it.
- 2026-12-01: `-XX:+ExitOnOutOfMemoryError` is in the shared `x-jvm` javaOpts, for all JVM services. Reason: a JVM after an OOM restarts and does not stay alive in a broken state. User decision: keep it for all JVMs.
- 2026-12-01: The OTLP controller and service take the `ApiKey` principal, not `Actor`. Reason: the intake needs the tenant and the Intake Limit of the key, and `Actor` does not carry them. User decision: accept as an exception, recorded in the gateway CONTEXT.md (T39).
- 2026-12-01: Decision 15 changed. A batch of a tenant with no graph node sets `last_span_at` before the quarantine, and the card shows a hint (T36). Reason: a new customer saw "No spans yet" after a 200 (review F-2). User decision.
- 2026-12-01: AC-19 uses `helm lint infra/helm/halcyon --set image.tag=x`. Reason: the Halcyon chart requires `image.tag`, also on `main`. User decision: change the command, keep the required tag.
- 2026-12-01: T30 to T39 added from review round 2 (`review.md`). The user requires each item to be PASS before the story moves on.
- 2026-12-01: T30 uses the Tomcat `connection-timeout` of 10 s for the whole gateway (`GATEWAY_SOCKET_READ_TIMEOUT`), because Tomcat cannot set it for one path. After the timeout, Tomcat dispatches to `/error`, and the login rule gave 401. Fix: permit the ERROR dispatch, and add a gateway `ErrorController` that writes the standard envelope. User decision.
- 2026-12-01: Review round 3 fixes. M-1: `server.tomcat.keep-alive-timeout: ${GATEWAY_KEEP_ALIVE_TIMEOUT:120s}`, because without it Tomcat uses the 10 s read timeout as the keep-alive time, and Traefik keeps idle connections for 90 s (502 risk). `KeepAliveIT` proves it. M-2: `kafkaFailureGives503WithRetryAfter` checks `SERVICE_UNAVAILABLE`. M-3: OTLP/JSON with content after the top object gives 400 `OTLP_MALFORMED`. User decision.
