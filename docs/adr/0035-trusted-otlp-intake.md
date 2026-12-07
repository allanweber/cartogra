# ADR-0035 — Trusted OTLP intake in the gateway

**Date:** 2026-11-30
**Status:** Accepted (amends [ADR-0029](0029-observed-edges-from-otel-spans.md) point 2)
**Deciders:** Allan Weber

---

## Context

ADR-0029 put the tenant of a span in the resource attribute `cartogra.tenant.id`. Nothing authenticates that attribute. The collector reads it from the span, or inserts `CARTOGRA_TENANT_ID`, and writes each span to Kafka without a check. Thus the collector and Kafka cannot be exposed, and an external customer cannot send spans. The production collector stamps one fixed tenant (Halcyon), which works for one tenant only.

Roadmap 5.5 added API keys with scopes and the API Key Allowlist of the gateway. Roadmap 5.9 uses them for a trusted intake of customer spans.

## Decision

1. **The gateway decodes and produces to Kafka.** The endpoint is `POST /api/otlp/v1/traces`, so that `OTEL_EXPORTER_OTLP_ENDPOINT=<origin>/api/otlp` works with each OTel SDK. It is OTLP/HTTP only, with protobuf or JSON, and gzip or no encoding. No collector and no second service is on the customer path. The gateway already authenticates the key, and one more JVM costs too much on the single-node cluster (ADR-0032).
2. **A `spans:write` API key is necessary.** The path is on the API Key Allowlist with the scope `spans:write`. A JWT alone gets 403. The tenant of each record is the tenant of the key. The gateway removes each `cartogra.tenant.id` in the body and sets the tenant of the key on each resource. It never reads the tenant from a header or the body.
3. **The collector leaves the span path.** The collector configs have no Kafka exporter, no `resource/tenant`, no `filter/no-self`, and no `CARTOGRA_TENANT_ID`. The collector receives only Cartogra's own telemetry. The gateway is the only writer of `cartogra.observability.spans`. Kafka and the collector stay without an Ingress. A NetworkPolicy on the Kafka chart lets only the Cartogra pods reach port 9092. This policy is defense in depth. It is not the trust model: the trust comes from the key (decision 2).
4. **Reject a broken request, drop extra attributes.** A body that is not a valid `ExportTraceServiceRequest`, a bad trace or span ID, a bad kind, a resource without `service.name`, or a bad allowlisted value gives 400. An attribute that is not on the allowlist is dropped, not rejected, because default SDKs add attributes such as `telemetry.sdk.name`. When a key occurs more than once in a resource or a span, the gateway keeps and checks the first value only, and drops the other values. A dropped value is never stored, so it is not checked. The gateway also drops the span name, the times, the status, the events, the links, and the scope data. URLs, SQL, and user data in customer spans are thus not stored.
5. **Memory protection.** The gateway has a 512 MiB limit in production, and login and the UI API use the same process. The intake has these limits:
   - A bounded read of 4 MiB (`gateway.otlp.max-body-bytes`). A `Content-Length` above the limit gives 413 before the read.
   - A bounded gzip output of 8 MiB (`gateway.otlp.max-decoded-bytes`).
   - A maximum of 5000 spans in one request (`gateway.otlp.max-spans`).
   - A maximum of 250,000 attributes in one request (`gateway.otlp.max-attributes`). Dropped attributes count too. The decoder keeps only the allowlisted keys, the first of each key, and only the resources that have spans. It skips the value of each other key and does not decode it. The security audit of 2026-11-30 (F1) showed that a gzip body of 8 KiB with empty attributes held 208 MiB of heap before this rule.
   - A maximum of 4 parallel decodes in the gateway (`gateway.otlp.max-concurrent`), and 2 for each tenant (`gateway.otlp.max-concurrent-per-tenant`). Thus one tenant cannot take all permits. One more request gets 503 with `Retry-After: 1`, and the gateway does not read its body.
   - A read deadline of 10 s for the full body (`gateway.otlp.read-timeout`). A body that arrives slower gives 408 `OTLP_TIMEOUT`.
   - A socket read timeout of 10 s (`server.tomcat.connection-timeout`, `GATEWAY_SOCKET_READ_TIMEOUT`). A body that stops gives 408 `OTLP_TIMEOUT` after 10 s, and the gateway frees the permits of the request. Tomcat cannot set this timeout for one path, so it applies to all paths of the gateway (the default was 60 s). After the timeout, Tomcat dispatches to `/error`. The gateway permits this dispatch, and its `ErrorController` writes the standard error envelope.
   - A keep-alive timeout of 120 s (`server.tomcat.keep-alive-timeout`, `GATEWAY_KEEP_ALIVE_TIMEOUT`). If this value is not set, Tomcat uses the read timeout of 10 s as the keep-alive time. Traefik keeps idle upstream connections for 90 s. Thus Traefik can send a request on a connection that the gateway closes at the same time, and the request gets a 502. The keep-alive time must stay longer than the idle time of Traefik.
   - The JVM stops at an `OutOfMemoryError`, and Kubernetes starts the pod again. `-XX:+ExitOnOutOfMemoryError` is in the shared `x-jvm` options of `values-production.yaml`, so it applies to all JVM services.
6. **Record shape.** The record value is OTLP/JSON in the shape that Topology's `OtlpTraceRequest` already reads: hex IDs in lower case, and `kind` as a number. Topology does not change its parser. A golden file (`shared/test-support/src/main/resources/otlp/gateway-span-record.json`) is the contract between the gateway test and the Topology test. The record key is the tenant ID. A record is split at 512 KiB. The producer uses `acks=all`, and the gateway returns 200 only after the ack of each record.
7. **Libraries.** The gateway decodes the protobuf input by hand with `CodedInputStream` of `protobuf-java`. It drops each attribute that is not on the allowlist during the decode, so a dropped value never goes into the heap. `opentelemetry-proto` is a test dependency only. Jackson streams the JSON input token by token and binds no object, because OTLP/JSON uses hex IDs and the `JsonFormat` of protobuf uses base64. Both inputs map to one model, and one writer makes the record.
8. **Intake Limit for each tenant.** Each tenant has one token bucket (`rate_limit:tenant:<id>:otlp`), and all keys of the tenant share it. The plan gives the values: Free 100/day burst 10, Business 50/s burst 100, Enterprise 100/s burst 200. An operator can set an override for one tenant with SQL. The values come in the same query as the key lookup. The per-key default bucket does not apply on this path. The IP bucket before the key lookup stays.
9. **Retries.** 429 and 503 have `Retry-After`, and the OTel SDKs send the request again. 400, 408, 413, and 415 are final, as the OTLP specification says. A retry after a partial write can give a duplicate span. Topology upserts edges and parks halves by span ID, so a duplicate does not give a wrong edge.

## Consequences

### Positive

- An external customer can send spans with a standard OTel SDK, a header, and an endpoint.
- No unauthenticated path can attribute spans to a tenant. ADR-0029's "spoofable until 5.9" consequence no longer applies.
- Only the attributes that Topology reads go to Kafka.
- More keys do not give more capacity.

### Negative / Trade-offs

- The gateway holds the decode risk. The limits of point 5 keep the memory use bounded, but a decode bug in the gateway can affect login and the UI API.
- The gateway gets a Kafka producer and the protobuf libraries.
- The Halcyon samples need a `spans:write` key that an admin creates after the deploy. Until then, Halcyon sends no spans.

### Neutral

- Topology keeps its tenant checks (`requireAttributedTenant`) and the quarantine metrics as a second guard.
- When the tenant of a batch has no graph node yet, Topology sets `last_span_at` before the quarantine. Thus a new customer sees that spans arrive. The OpenTelemetry card then shows "Spans arrive. Register a service to see edges."
- The perf span producer of `infra/` still writes the topic directly. It is a load tool, not a sender of customer data.

## Alternatives Considered

| Option | Reason rejected |
|--------|----------------|
| The gateway forwards the body to a collector receiver with a shared token | The collector stays a writer to Kafka, and the trust is a shared token plus a NetworkPolicy |
| A separate intake service | It only moves bytes after the gateway auth, and it costs one more JVM on the single-node cluster |
| Reject a request with an attribute that is not on the allowlist | Default SDK settings add such attributes, so each default setup is refused |
| A rate limit or a daily cap for each key | More keys give more capacity; the limit must be for each tenant |

## References

- ADR-0029, ADR-0032
- `docs/roadmap.md` 5.5, 5.9
- `plans/037-trusted-otlp-intake/plan.md`
