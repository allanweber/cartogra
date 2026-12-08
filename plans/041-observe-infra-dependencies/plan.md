# Observe the infrastructure dependencies
Issue: none  ·  Branch: `feat/observe-infra-dependencies`

## Linked issue
None, by the user's decision. T11 adds roadmap item 8.10.

## Branch name
`feat/observe-infra-dependencies`, from `main`.

## Problem
The graph of the Cartogra tenant shows `postgres`, `valkey`, `kafka`, and `kafka-headless` with no edges. So SPOF and blast radius tell that the two largest SPOFs of Cartogra affect nothing. There are four causes:

1. Cartogra makes no JDBC or Redis spans. The `db` rule of ADR-0029 never gets data.
2. `NameResolver` matches the full host only. `postgres.cartogra.svc.cluster.local` does not match the service `postgres`. Most customer configs use the FQDN.
3. `handleDb` tries `db.namespace` before `server.address`. The database `cartogra` matches the SCM service `cartogra` (the repository), so a JDBC span gives `registry → cartogra`, not `registry → postgres`.
4. A Kafka edge goes from the producer to the consumer only. No edge goes to the broker.

Also, the k8s watch makes the headless Service `kafka-headless` a catalog service. It is only the DNS name of the StatefulSet.

## Solution
- Topology resolves a host by the full name first, then by its first DNS label. A DB target uses `server.address` before `db.namespace`.
- A PRODUCER or CONSUMER span of Kafka with a `server.address` gives an edge from the service to the broker, with the protocol `kafka`.
- Each Cartogra service makes JDBC spans. The gateway makes Valkey spans. The Kafka spans carry `server.address`.
- The span worker of topology makes no exported spans, so its DB work does not come back as new spans.
- The k8s watch skips headless Services.
- The collector removes the DB and Redis spans from the Grafana Cloud pipeline only.
- A section in `connections.md` tells customers how to get the same edges with Grafana Beyla, with no code change.

## User stories
1. As an operator, I want observed edges to `postgres` and `valkey`, so that drift can confirm the declared edges.
2. As an operator, I want observed edges from each Kafka client to the broker, so that the blast radius of `kafka` shows each service that stops when it stops.
3. As a customer, I want an FQDN in `server.address` to match my catalog service, so that I do not set `peer.service` on each client.
4. As an operator, I want no `kafka-headless` service, so that the catalog shows only real services.
5. As an operator, I want the DB spans to stay out of Grafana Cloud, so that the free trace quota is not used up.

## Business rules
- **BR-1**: A host resolves to a catalog service by `lower(host)`. If no service matches, and the host has a dot and is not an IP literal (IPv4 or IPv6), it resolves by `lower` of the first DNS label. Example: `postgres.cartogra.svc.cluster.local` → `postgres`. The rule applies to each use of `server.address`: CLIENT, DB, and broker.
- **BR-2**: A DB target is the first match of `peer.service`, then `server.address` (with BR-1), then `db.namespace` (legacy `db.name`). `peer.service` stays first because the client sets it on purpose.
- **BR-3**: A PRODUCER or CONSUMER span with `messaging.system=kafka` and a `server.address` gives an edge from the span service to the resolved host, with the protocol `kafka`. If the host does not resolve, Topology drops the broker edge and increments `cartogra.spans.skipped{reason=unresolved_broker}`. Topology does not park or record the host (as for a DB, ADR-0029 rule 6). The producer-to-consumer join of the topic does not change.
- **BR-4**: A broker edge uses the protocol `kafka`, not a new protocol. The target node is the broker, so the edge does not collide with a producer-to-consumer edge in the unique index. The column `protocol` is `VARCHAR(10)`, and the API, frontend, and contract already know `kafka`. Contract already ignores `kafka` edges as consumers (5.4).
- **BR-5**: Each service that uses JDBC (gateway, registry, topology, contract, ingestion) makes a CLIENT span for each statement, with `db.system=postgresql`, `server.address` from the JDBC URL, and `db.namespace`. The code for this is in `shared/web`, with one switch `cartogra.tracing.jdbc.enabled` (default `true`).
- **BR-6**: The gateway makes a CLIENT span for each Valkey command, with `db.system=redis` and `server.address`.
- **BR-7**: Each Kafka PRODUCER and CONSUMER span has `server.address`, from the first host of `spring.kafka.bootstrap-servers`. The convention is in `shared/web`, next to `DestinationNameListenerObservationConvention`.
- **BR-8**: A JDBC or Redis span starts only when a sampled parent span exists. A statement with no request or listener around it (Flyway, a scheduler) makes no span. `shared/web` turns off the Spring observation of `@Scheduled` runs, so a scheduler has no trace.
- **BR-9**: The listener `otelSpanWorker` has no observation, and it runs its work in the trace of the intake with the sampled flag off. Its child spans (JDBC, HTTP, Kafka) are not exported. The logs keep the trace id. The worker then sends no spans back to the intake, so the loop of plan 040 (Changes, 2026-12-07) stops.
- **BR-10**: The k8s watch skips a Service with `spec.clusterIP = None`, in the watch events and in the resync. The resync does not add it to the list of present Services. So the next resync removes a headless service that was already in the catalog.
- **BR-11**: The traces pipeline of `grafana-cloud.yml` drops each span with the attribute `db.system`. The pipeline of `self-tenant.yml` keeps them.
- **BR-12**: The declared edges of plan 040 BR-8 stay. The observed edges confirm them, and drift shows a declared edge that is not observed.

## Scenarios
### S-1: An FQDN resolves by its first label (BR-1)
- Given the catalog service `postgres`, and no service `postgres.cartogra.svc.cluster.local`
- When a DB span from `registry` has `server.address = postgres.cartogra.svc.cluster.local:5432`
- Then a `db` edge `registry → postgres` exists

### S-2: An IP never resolves by a label (BR-1)
- Given the catalog service `10`
- When a CLIENT span has `server.address = 10.0.0.5`
- Then no edge goes to `10`

### S-3: The host wins over the database name (BR-2)
- Given the catalog services `postgres` and `cartogra`
- When a DB span has `server.address = postgres` and `db.namespace = cartogra`
- Then the edge goes to `postgres`, and no edge goes to `cartogra`

### S-4: A Kafka client gets an edge to the broker (BR-3, BR-4)
- Given the catalog services `registry` and `kafka`
- When a PRODUCER span from `registry` has `messaging.system = kafka`, `messaging.destination.name = t1`, and `server.address = kafka:9092`
- Then a `kafka` edge `registry → kafka` exists
- And the producer endpoint of `t1` is still stored for the join

### S-5: An unknown broker is dropped (BR-3)
- When a CONSUMER span has `server.address = broker-x`, and no service matches
- Then no broker edge exists, `unresolved_broker` goes up by one, and `unresolved_span_services` does not change

### S-6: A statement in a request makes a JDBC span (BR-5, BR-8)
- Given a registry IT with Postgres and an in-memory span exporter
- When a request reads a service
- Then a CLIENT span has `db.system = postgresql`, `server.address`, and `db.namespace`
- And the Flyway migration at start made no span

### S-7: A rate-limit check makes a Valkey span (BR-6)
- Given a gateway IT with Valkey and an in-memory span exporter
- When a request goes through the rate limiter
- Then a CLIENT span has `db.system = redis` and `server.address`

### S-8: Kafka spans carry the broker (BR-7)
- Given the Kafka IT of contract
- When a record is sent and received
- Then the PRODUCER and the CONSUMER spans have `server.address`

### S-9: The span worker exports no spans (BR-9)
- Given `OtelSpanWorkerIT` with an in-memory span exporter
- When the worker handles a span batch that has a `traceparent` header
- Then the exporter has no span from the worker, and the edges are written

### S-10: A headless Service is skipped (BR-10)
- Given a namespace with the Services `kafka` and `kafka-headless` (`clusterIP: None`)
- When the resync runs
- Then only `kafka` is in the list of present Services, and no event names `kafka-headless`

### S-11: Grafana gets no DB spans (BR-11)
- Given the collector config with Grafana Cloud and the self tenant on
- When `otelcol-contrib validate` runs
- Then it passes, and the Grafana traces pipeline has the `db.system` filter

## Decisions
- **Reuse the protocol `kafka` for broker edges.** This changes my first proposal (a new protocol `kafka-broker`). A new value needs a migration (`VARCHAR(10)` is too short), an OpenAPI enum, and frontend changes, but gives no new data: the target node already tells "broker".
- **The OTel JDBC library or `datasource-micrometer`: T4 chooses.** The parser needs `db.system` and `server.address`. T4 starts with a test on these attributes. It uses the library that gives them, or it adds a convention. The code is in `shared/web`, so each service gets it with one dependency.
- **The first DNS label, not a namespace-aware match.** The k8s watch names a service by its Service name. A label match is enough. Two namespaces with the same Service name are already one name in the catalog, so this rule adds no new conflict.
- **Beyla is documentation only.** Its spans are OTLP with `db.system` and `server.address`, so the intake takes them with no change.

## Test seams
- Topology: unit tests in `ObservedDependencyServiceTest` and `OtlpSpanParserTest` for S-1 to S-5. `OtelSpanWorkerIT` for S-4 end to end and for S-9.
- `shared/web`: unit tests for the JDBC wrapper and the Kafka convention.
- The services: ITs with Testcontainers and an in-memory span exporter (S-6 to S-8). Testcontainers ITs do not need approval.
- Ingestion: `KubernetesWorkerRemovalTest` or a new unit test with a mock client (S-10).
- The collector: `otelcol-contrib validate`, with approval (S-11).

## E2E coverage
No e2e. No UI changes: the protocol `kafka` already shows in the graph and in the lists. The edges come from spans, and the e2e stack sends no spans.

## Tasks
### T1: Resolve a host by its first label, and prefer the host for a DB
- Module: `services/topology`
- Files: `domain/ObservedDependencyService.java` (`NameResolver`, `handleDb`), `domain/ObservedDependencyServiceTest.java`
- Change: BR-1 and BR-2. The label fallback is in `NameResolver`, so CLIENT, DB, and broker use one rule. Preload the labels with the full hosts in one query. Do not run a query for each span.
- Done when: the unit tests for S-1, S-2, and S-3 pass, and the old tests still pass.

### T2: Make a broker edge from a Kafka span
- Module: `services/topology`
- Files: `infrastructure/otel/OtlpSpanParser.java`, `domain/SpanObservation.java`, `domain/ObservedDependencyService.java`, their tests, `infrastructure/kafka/OtelSpanWorkerIT.java`
- Change: BR-3 and BR-4. Keep `server.address` on PRODUCER and CONSUMER observations. Add the broker edge in the batch. Keep the topic join as it is.
- Done when: the unit tests for S-4 and S-5 pass, and `OtelSpanWorkerIT` shows `registry → kafka` from a fixture.

### T3: Add the broker to the Kafka spans
- Module: `shared/web`, and each service with Kafka
- Files: a new `shared/web/.../kafka/ServerAddressTemplateObservationConvention.java`, `DestinationNameListenerObservationConvention.java`, the `KafkaConfig.java` of each service
- Change: BR-7. First check whether Spring Kafka already sets `server.address`. If it does, only a test is necessary.
- Done when: S-8 passes, and the other Kafka ITs still pass.

### T4: Make JDBC spans
- Module: `shared/web`, and the five services
- Files: a new auto-configuration in `shared/web/.../tracing/`, its test, `build.gradle.kts` of `shared/web`
- Change: BR-5 and BR-8. Wrap the `DataSource` with a `BeanPostProcessor`. Start with a test on the attributes, and then choose the library (see Decisions).
- Done when: S-6 passes in registry, and the ITs of each service still pass.

### T5: Make Valkey spans
- Module: `services/gateway`
- Files: `config/RateLimitConfig.java` or a new `config/RedisTracingConfig.java`, a gateway IT
- Change: BR-6 and BR-8. First check whether Spring Boot 4 already traces Lettuce. If it does not, add a `ClientResourcesBuilderCustomizer` with Lettuce `MicrometerTracing`, and a convention for `server.address` if it is missing.
- Done when: S-7 passes.

### T6: Stop the exported spans of the span worker
- Module: `services/topology`
- Files: `infrastructure/kafka/OtelSpanWorker.java`, `config/KafkaConfig.java`, `OtelSpanWorkerIT.java`
- Change: BR-9. Turn off the observation for the container `otelSpanWorker` only. Make the extracted context not sampled before `makeCurrent`.
- Done when: S-9 passes, and the other topology Kafka ITs still pass.

### T7: Skip headless Services in the k8s watch
- Module: `services/ingestion`
- Files: `infrastructure/k8s/KubernetesWorker.java`, a unit test
- Change: BR-10. Check `clusterIP` before `present.add` in `resync()`, and at the start of the watch event path.
- Done when: S-10 passes, and `KubernetesWorkerIT` still passes.

### T8: Drop the DB spans from Grafana Cloud
- Module: `infra`
- Files: `infra/helm/cartogra/charts/collector/files/grafana-cloud.yml`
- Change: BR-11. Add `filter/no-db-spans` to the traces pipeline of Grafana Cloud only.
- Done when: `helm lint`, `helm template`, and `otelcol-contrib validate` pass (S-11, needs approval).

### T9: Write the Beyla section
- Module: docs
- Files: `docs/runbooks/connections.md`
- Change: a new section "Traces without code changes (Grafana Beyla)". Give whole commands: the Helm install of Beyla, the OTLP endpoint of the intake, the `spans:write` key, and the attributes that make `db` and `kafka` edges. Tell the reader that Beyla needs a privileged DaemonSet.
- Done when: the section has no shell script file, and each command block passes `bash -n`.

### T10: Deploy and check on production
- Module: none (the user runs it)
- Change: deploy the branch. After 10 minutes, look at the graph of the Cartogra tenant and at the intake rate in Grafana.
- Done when: AC-2 to AC-7 pass.

### T11: Update the docs
- Module: docs
- Files: `docs/adr/0029-observed-edges-from-otel-spans.md` (an amendment for BR-1 to BR-4), `services/topology/CONTEXT.md`, `services/ingestion/CONTEXT.md`, `docs/roadmap.md` (new item 8.10)
- Done when: `rg "db.namespace\` \(legacy" docs/adr/0029*` shows the new order, and 8.10 is in the roadmap.

## Acceptance criteria
- **AC-1**: S-1 to S-11 pass in the tests.
- **AC-2**: The Cartogra tenant shows observed `db` edges from each of the five services to `postgres`, and `gateway → valkey`.
- **AC-3**: The Cartogra tenant shows observed `kafka` edges from each Kafka client to `kafka`. The blast radius of `kafka` lists these services.
- **AC-4**: `kafka-headless` is not in the catalog after one resync.
- **AC-5**: Grafana Cloud has no span with `db.system`.
- **AC-6**: The rate of span batches on the intake is not higher than before the deploy. If it is higher, BR-9 did not work.
- **AC-7**: No edge goes to the service `cartogra` from a DB span.

## Out of scope
- Edges to `collector` and `frontend`. They stay declared-only, because no span shows these calls.
- Observed edges from network flows (eBPF in Cartogra, or a service mesh).
- Edges from config (env values such as `DB_URL`). That would be a third edge type, "inferred".
- A namespace-aware name match.
- Other messaging systems than Kafka.

## Notes
- Risk: the JDBC spans add load on the intake and on the topology worker. Each statement in a request is a span. AC-6 and the Grafana dashboard of the intake show it. If the load is too high, add a sampler for DB spans on the self-tenant pipeline. Drift needs only one span in 7 days.
- Risk: the node of production has little free memory (plan 040). Look at the memory of topology after T10.
- If T3 shows that a customer library sends the real broker host (`kafka-0.kafka-headless...`), BR-1 gives `kafka-0`, which does not match. That is a limit of the label rule. Write it in the Beyla section.

## Changes during execution
- 2026-12-08: BR-8 now turns off the Spring observation of `@Scheduled` runs in `shared/web` (T4). Reason: Spring made a sampled root span for each scheduled run, so the scheduler SQL made JDBC spans without end (topology outbox relay every 1 s). The user chose this fix.
- 2026-12-08: the default interval of the topology outbox relay (`TOPOLOGY_OUTBOX_RELAY_INTERVAL`) changes from `PT1S` to `PT30S`. Reason: the user decided that a poll each second is not necessary. Contract sees an edge change up to 30 s later.
