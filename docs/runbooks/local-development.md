# Runbook: Local Development

Docker Compose (`infra/docker-compose/docker-compose.dev.yml`) is the local stack. `docker-compose.yml` is the
deployable stack, not for local work. Kubernetes is optional: see [§11](#11-kubernetes-optional).

## Prerequisites

| Tool | Version | Install |
|------|---------|---------|
| JDK | 25 | [Eclipse Temurin](https://adoptium.net/) |
| Gradle | 9.5 | Bundled via `./gradlew` wrapper |
| Docker | Engine or Desktop | [docker.com](https://www.docker.com/) |
| Node.js | 22 LTS | [nodejs.org](https://nodejs.org/) |
| pnpm | 12 | `corepack enable` (version pinned in `frontend/package.json`) |

---

## 1. Clone and bootstrap

```bash
git clone https://github.com/allanweber/cartogra.git
cd cartogra
cp .env.example .env          # fill in secrets (see §2)
```

---

## 2. Environment variables (`.env`)

`.env.example` lists all variables with comments. The defaults work for local, except these:

| Variable | Description |
|----------|-------------|
| `JWT_SECRET` | Gateway JWT signing key, at least 32 random bytes (`openssl rand -base64 48`). The gateway does not start with the placeholder. |
| `INTERNAL_TOKEN_KEY` | Signs internal tokens. All JVM services need the same value. Not the same as `JWT_SECRET`. |
| `CLUSTER_CREDENTIALS_KEY` | Ingestion AES key for SCM and cluster credentials (`openssl rand -base64 32`). Required. |
| `RESEND_API_KEY` | Resend key for emails. Set `RESEND_TEST_MODE=true` to not send. |
| `CLAUDE_API_KEY` | Anthropic key. Only for the intelligence service. |

SCM tokens (GitHub, Azure DevOps) are not env vars: you add them as a connection in the UI, stored encrypted in
`ingestion.scm_connections`.

**Never commit `.env`** — it is in `.gitignore`.

---

## 3. Start infrastructure

```bash
docker compose -f infra/docker-compose/docker-compose.dev.yml up -d \
  postgres valkey kafka tempo loki prometheus otel-collector grafana
```

Wait for healthy status:

```bash
docker compose -f infra/docker-compose/docker-compose.dev.yml ps
```

Expected: all containers `(healthy)` or `Up`. Kafka may take 20–30 seconds on first start. Tempo and Loki must be healthy before `otel-collector` starts.

---

## 4. Database migrations

Flyway runs on service startup. Each service migrates its own schema. There is no separate Gradle migrate task.

---

## 5. Start backend services

Run all services with `./gradlew bootRun`, or one terminal per service:

```bash
# Terminal 1 — Gateway (port 8080)
./gradlew :services:gateway:bootRun

# Terminal 2 — Registry (port 8081)
./gradlew :services:registry:bootRun

# Terminal 3 — Topology (port 8082)
./gradlew :services:topology:bootRun

# Terminal 4 — Contract (port 8083)
./gradlew :services:contract:bootRun

# Terminal 5 — Ingestion (port 8085)
./gradlew :services:ingestion:bootRun
```

Each service logs `Started <Name>Application` when ready.

---

## 6. Start the frontend

```bash
cd frontend
pnpm install
pnpm dev          # http://localhost:3006
```

The TanStack Start dev server proxies `/api/*` to `http://localhost:8080`.

---

## 7. Seed data

The only seed is the guest demo "Acme Fintech" (21 services, 5 teams, owners, edges, and contracts), one SQL file
(plan 040). It writes the fixed guest tenant `a0000000-0000-4000-8000-00000000ac3e`. Set `GUEST_TENANT_ID` to that id
to browse it as a guest. Run it against the dev Postgres:

```bash
cd ~/developer/cartogra && docker exec -i cartogra-postgres sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -f -' < infra/k8s/guest-demo.sql
```

---

## 8. Useful local URLs

| URL | Purpose |
|-----|---------|
| `http://localhost:3006` | Frontend |
| `http://localhost:3001` | Grafana (traces + logs + metrics) |
| `http://localhost:8080/actuator/health` | Gateway health |
| `http://localhost:8081/actuator/health` | Registry health |
| `localhost:5436` | PostgreSQL (user and database from `.env`) |
| `localhost:6380` | Valkey (`redis-cli -p 6380`) |
| `localhost:9092` | Kafka bootstrap |
| `http://localhost:9090` | Prometheus (direct query) |
| `http://localhost:3200` | Tempo HTTP API |
| `http://localhost:8086` | Kafka UI |
| `http://localhost:8087` | Valkey UI |

---

## 9. Running tests

```bash
# All tests (unit + integration via Testcontainers)
./gradlew test

# Single service
./gradlew :services:registry:test

# Frontend
cd frontend && pnpm test
```

Testcontainers starts temporary Postgres and Kafka containers. Docker must be running.

---

## 10. Common issues

### Port already in use

```bash
# Find and kill the process using the port (e.g., 8081)
lsof -ti:8081 | xargs kill -9   # macOS/Linux
netstat -ano | findstr :8081     # Windows (then taskkill /PID <PID> /F)
```

### Kafka consumer lag not clearing

```bash
docker compose -f infra/docker-compose/docker-compose.dev.yml restart kafka
# Wait 15 seconds, then restart the consumer service
./gradlew :services:topology:bootRun
```

### Migration checksum mismatch

Never edit a committed Flyway migration. If you need to fix a mistake, create a new migration (`V00N__fix_...`). If on a local-only branch, drop and recreate the database:

```bash
docker compose -f infra/docker-compose/docker-compose.dev.yml down -v postgres
docker compose -f infra/docker-compose/docker-compose.dev.yml up -d postgres
./gradlew :services:registry:bootRun   # Flyway migrates on startup
```

### Flyway error: non-empty schema but no schema history table

Symptom:
- `Found non-empty schema(s) "public" but no schema history table`

Cause:
- Service points Flyway at shared `public` while using independent startup migrations.

Required setup per DB-backed service:
- JDBC URL uses `currentSchema=<service_schema>`
- Flyway sets `schemas=<service_schema>` and `default-schema=<service_schema>`
- Flyway history table is `flyway_schema_history` in that service schema

Example (`registry`):

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5436/cartogra?currentSchema=registry
  flyway:
    create-schemas: true
    schemas: registry
    default-schema: registry
    table: flyway_schema_history
```

### OTel traces not appearing in Grafana/Tempo

Check `OTEL_EXPORTER_OTLP_ENDPOINT` in your shell (default: `http://localhost:4317`). Verify the observability stack is running and healthy:

```bash
docker compose -f infra/docker-compose/docker-compose.dev.yml ps
# tempo, loki, prometheus, otel-collector, grafana should all be (healthy)
```

Query Tempo directly to confirm traces are arriving:

```bash
curl "http://localhost:3200/api/search?limit=5"
```

Query Loki directly to confirm logs are arriving:

```bash
curl -G "http://localhost:3100/loki/api/v1/query" \
  --data-urlencode 'query={service_name="gateway"}' \
  --data-urlencode 'limit=5'
```

Query Prometheus to confirm metrics are arriving:

```bash
curl "http://localhost:9090/api/v1/query?query=cartogra_jvm_memory_used_bytes"
```

Open `http://localhost:3001` → Explore → Tempo Search to browse traces. Click any span to navigate to correlated Loki logs and RED metrics panels.

## Testing observed edges (OTel spans)

Observed edges (`dependency_type = 'observed'`, [ADR-0029](../adr/0029-observed-edges-from-otel-spans.md)) are built from OpenTelemetry spans. A service sends spans to the OTLP Intake of the gateway with a `spans:write` API key ([ADR-0035](../adr/0035-trusted-otlp-intake.md)). Create the key in Settings → Connections → OpenTelemetry.

### How it flows

```
instrumented service ──OTLP/HTTP + X-Cartogra-Api-Key──▶ gateway /api/otlp/v1/traces ──▶ Kafka cartogra.observability.spans ──▶ Topology OtelSpanWorker
                                                         (tenant from the key,                                                   │ resolves CLIENT spans to catalog services
                                                          allowlisted attributes only)                                           ▼
                                              topology.dependencies (observed) ──▶ dependency_graph_view ──▶ /graph?type=OBSERVED
```

- The gateway is the only writer of `cartogra.observability.spans`. It removes each `cartogra.tenant.id` in the body and sets the tenant of the key. It keeps only the attributes that Topology reads, and drops the others.
- The dev collector (`otel-collector`, ports 4317/4318) receives only Cartogra's own telemetry (Tempo, Prometheus, Loki). It has no Kafka exporter. Spans sent to `localhost:4318` never become edges.
- **CLIENT** spans with `http.request.method` / `http.method` (→ `http`) or `rpc.system=grpc` (→ `grpc`) become edges.
- **PRODUCER/CONSUMER** spans with `messaging.system=kafka` and `messaging.destination.name` (→ `kafka`) are joined on the topic name: each producer of a topic gets an edge to each consumer of it. No shared trace is needed. Each (topic, producer/consumer, service) is one row in `topology.pending_span_links`, kept for `topology.span-links.messaging-ttl` after the last span.
- **CLIENT** spans with `db.system` (→ `db`) become an edge only when `peer.service`, `db.namespace` (or `db.name`) or the `server.address` host matches a catalog service; otherwise they are dropped, not listed as unresolved.
- Everything else (INTERNAL, other messaging systems) is skipped.
- Source = the span's `service.name`. Target = `peer.service`, else the host of `server.address` (port stripped). Both are matched against catalog service names, case-insensitively.
- If the target is an IP or unknown host, Topology waits for the matching SERVER span (same trace, `parentSpanId` = the client's `spanId`) and takes the target from that span's `service.name`. Unmatched halves are kept in `topology.pending_span_links` for 24 hours.

### Configuration reference

| Setting | Where | Default | Meaning |
|---------|-------|---------|---------|
| `OTEL_EXPORTER_OTLP_ENDPOINT` | the customer service | — | `http://localhost:8080/api/otlp` locally. The SDK adds `/v1/traces`. |
| `OTEL_EXPORTER_OTLP_HEADERS` | the customer service | — | `X-Cartogra-Api-Key=<spans:write key>`. |
| `gateway.otlp.max-body-bytes` | gateway `application.yml` | `4194304` | Body limit (413). |
| `gateway.otlp.max-decoded-bytes` | same | `8388608` | Limit after gzip (413). |
| `gateway.otlp.max-spans` | same | `5000` | Spans in one request (413). |
| `gateway.otlp.max-concurrent` | same | `4` | Parallel decodes in one gateway (503 with `Retry-After: 1`). |
| `gateway.otlp.send-timeout` | same | `10s` | Kafka ack wait (503 with `Retry-After`). |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | gateway and Topology | `localhost:9092` | The Kafka of the spans topic (`kafka:29092` inside the compose network). |
| `topology.span-links.ttl` | Topology `application.yml` (`TOPOLOGY_SPAN_LINKS_TTL`) | `PT24H` | How long an unmatched CLIENT/SERVER half waits for its partner. |
| `topology.span-links.messaging-ttl` | same | `PT24H` | How long a topic's producer/consumer row lives without a new span. A producer and consumer only join if both were seen within this window. |
| `topology.span-links.reap-interval` | same | `PT1M` | How often expired rows are deleted. |
| `topology.span-links.max-unresolved-per-tenant` | same | `1000` | Cap on distinct unknown peer names recorded per tenant. |
| `topology.span-topics.retention` | same (`TOPOLOGY_SPAN_TOPICS_RETENTION`) | `PT1H` | Kafka retention of `cartogra.observability.spans`. Topology reads records within seconds. |
| `topology.span-topics.dlq-retention` | same (`TOPOLOGY_SPAN_TOPICS_DLQ_RETENTION`) | `P3D` | Kafka retention of `cartogra.observability.spans.dlq`. |

Topology creates `cartogra.observability.spans` and `.dlq` at startup with the retentions above, and fixes the retention in place if the broker auto-created them first (`spring.kafka.admin.modify-topic-configs`).

The Intake Limit of the tenant comes from the plan (Free 100/day burst 10, Business 50/s burst 100, Enterprise 100/s burst 200). All keys of a tenant share it. An operator can set an override with SQL:

```sql
update registry.tenants
set otlp_requests_per_day_override = 43200000, otlp_burst_override = 1000
where tenant_id = '<tenant-uuid>';
```

Set both columns to `null` to use the plan again. The change applies on the next request.

### Procedure

1. **Start the infrastructure, the gateway, and Topology.** Restart them after a pull so that Flyway applies the new migrations.
2. **Register two services** in the UI (Catalog), for example `checkout` and `payments`.
3. **Create a key.** As an admin, open Settings → Connections → OpenTelemetry, and create a key. Copy the key. It shows one time only.
4. **Send a test span.** The fixture `services/topology/src/test/resources/otel/client-peer-service.json` is an OTLP/JSON body with placeholders: `__SOURCE__` (caller `service.name`), `__TARGET__` (`peer.service`), `__TENANT__`, `__TRACE__` (32 hex), `__CLIENT_SPAN__` (16 hex). The gateway replaces `__TENANT__` with the tenant of the key, so any value works.
   ```bash
   export CARTOGRA_SPANS_KEY=<spans:write key>
   sed -e "s/__TENANT__/$(uuidgen)/" -e "s/__SOURCE__/checkout/" -e "s/__TARGET__/payments/" \
       -e "s/__TRACE__/$(openssl rand -hex 16)/" -e "s/__CLIENT_SPAN__/$(openssl rand -hex 8)/" \
       services/topology/src/test/resources/otel/client-peer-service.json \
     | curl -s -i -X POST localhost:8080/api/otlp/v1/traces \
         -H 'Content-Type: application/json' -H "X-Cartogra-Api-Key: $CARTOGRA_SPANS_KEY" -d @-
   ```
   `200` with `{}` means the gateway wrote the record to Kafka.
5. **Verify.** Wait about 5 s (graph view refresh), then open `/graph?type=OBSERVED`: one `checkout → payments` edge. The OpenTelemetry card shows the last span and the edge count. Blast radius and SPOF analysis include observed edges.
   ```sql
   select d.dependency_type, d.protocol, d.last_seen_at
   from topology.dependencies d where d.dependency_type = 'observed' and d.deleted_at is null;
   ```

### Other scenarios

| Scenario | How | Expected |
|----------|-----|----------|
| Unknown target | `__TARGET__` = a name not in the catalog | no edge; row in `topology.unresolved_span_services` (`seen_count` grows) |
| IP target + SERVER half | send `client-ip-target.json` (`__SOURCE__`, `__TENANT__`, `__TRACE__`, `__CLIENT_SPAN__`), then `server-child.json` (`__TARGET__` = the server's `service.name`, `__SERVER_SPAN__` 16 hex, **same** `__TRACE__`/`__CLIENT_SPAN__` values) | edge created; `topology.pending_span_links` empty again |
| Kafka edge | send `messaging-endpoint.json` twice with the same `__DESTINATION__` (e.g. `orders.paid`) and `__SYSTEM__=kafka`: once `__KIND__=4` (producer, `__SOURCE__=checkout`), once `__KIND__=5` (consumer, `__SOURCE__=payments`); any order, separate traces | `checkout → payments` edge with protocol `kafka`; 2 rows stay in `topology.pending_span_links` |
| DB edge | register a service named after the DB (e.g. `ledger-db`), send `db-client.json` with `__TARGET__=ledger-db` (the `db.namespace`) | `__SOURCE__ → ledger-db` edge with protocol `db`; an unmatched `__TARGET__` creates nothing |
| No key, or a revoked key | send without `X-Cartogra-Api-Key`, or after a revoke on the card | `401`; nothing on `cartogra.observability.spans` |
| Broken request | for example a `traceId` of 30 hex characters | `400` that names the fault; nothing on the topic |
| Real traffic | set `OTEL_EXPORTER_OTLP_ENDPOINT` and `OTEL_EXPORTER_OTLP_HEADERS` on your own instrumented services (the card shows the snippet) | edges for each CLIENT span whose peer is in the catalog |

### Inspecting each hop

| What | How |
|------|-----|
| The gateway accepted the request | HTTP `200` from `curl`; else the error envelope names the fault |
| Span reached Kafka | Kafka UI `http://localhost:8086` → topic `cartogra.observability.spans` (key = tenant ID) |
| Span was rejected by Topology | Kafka UI → `cartogra.observability.spans.dlq`; header `kafka_dlt-exception-message` holds the reason |
| Topology outcome | counters (below) via Prometheus `http://localhost:9090`; tables `dependencies`, `unresolved_span_services`, `pending_span_links`, `span_intake_stats` |

Counters: `cartogra_spans_edges_total{result}` (created/updated/unchanged), `cartogra_spans_skipped_total{reason}` (unsupported_protocol, unresolved_source, unresolved_target, unresolved_db, self), `cartogra_spans_fallback_matched_total`, `cartogra_spans_messaging_matched_total`, `cartogra_spans_quarantined_total{reason}`.

### Troubleshooting

| Symptom | Cause / fix |
|---------|-------------|
| `401` | No key, or the key is not valid, revoked, or expired. Create a new key on the card. |
| `403` | The key has no `spans:write` scope, or the request has a JWT and no key. |
| `413` / `415` | The body is too large, has more than 5000 spans, or has a wrong `Content-Type` or `Content-Encoding`. Use `application/x-protobuf` or `application/json`, with `gzip` or no encoding. |
| `429` | The Intake Limit of the tenant is empty. Wait for `Retry-After`, or set an override (above). |
| `503` | Kafka did not ack in time, or more than 4 requests were decoded at the same time. The SDK sends the request again. Check that Kafka is healthy. |
| `TENANT_MALFORMED` / `TENANT_UNKNOWN` in the Topology log | A record that did not come from the gateway (for example the perf span producer, or a direct write to Kafka). |
| `200` from curl but no edge | Check Kafka UI for the message. Then `unresolved_span_services` (name not in catalog), then `cartogra_spans_skipped_total` (kind/protocol/self). Source and target must differ and both be live catalog services. |
| Edge in the DB but not in the graph | The view refreshes at most every 5 s; check `dependency_graph_view` and that the UI is on the **Observed** tab. |
| IP-target edge never appears | The SERVER span must share the trace id and have `parentSpanId` = the client's `spanId`, and arrive within 24 hours. |

### Cleanup

Test edges persist in the dev database. Soft-delete them:

```sql
update topology.dependencies set deleted_at = now()
where dependency_type = 'observed' and deleted_at is null;
delete from topology.pending_span_links;
update topology.unresolved_span_services set deleted_at = now() where deleted_at is null;
```

`demo-flow.spec.ts` and `otel-intake.spec.ts` (Playwright) write to this same database. They create a `spans:write` key and post spans to `localhost:8080/api/otlp/v1/traces`, so the gateway on port 8080 and Kafka must be up.

### Limitations

- OTLP/HTTP only. There is no gRPC intake through the gateway.
- Only traces. Metrics and logs of customers are not accepted.
- A key is not bound to one service. A key can send spans for each service of its tenant.
- Cartogra's own services mostly emit no CLIENT spans yet (roadmap 8.9), so the dev stack won't produce edges by itself; use the fixtures or your own instrumented services.

## To remove the database container + volume and recreate it

```bash
# Run from repo root
docker compose -f infra/docker-compose/docker-compose.dev.yml stop postgres
docker compose -f infra/docker-compose/docker-compose.dev.yml rm -f postgres
docker volume rm cartogra-dev_postgres-data
docker compose -f infra/docker-compose/docker-compose.dev.yml up -d postgres
```

## 11. Kubernetes (optional)

Two separate paths:

- **Test discovery** (ingestion `KubernetesWorker`, SCM sync, drift): a kind cluster per
  [`seed/install-kind-kubectl.md`](../../seed/install-kind-kubectl.md). Label a namespace with
  `cartogra.io/tenant-id=<tenant id>`, and register the cluster per
  [`connections.md`](connections.md#local-kind).
- **Run Cartogra itself on Kubernetes**: production only. See [`deployment.md`](deployment.md).
