# Topic edges: a separate line style, and no blast radius
Issue: none  ·  Branch: `feat/topic-edges`

## Linked issue
None, by the same decision as plan 041. T9 adds roadmap item 8.11.

## Branch name
`feat/topic-edges`, from `main`.

## Problem
After plan 041, production shows each Cartogra service with an observed `kafka` edge to `registry`. The cause is the topic join of ADR-0029: each producer of a topic gets a `kafka` edge to each consumer of the topic. Each service writes `cartogra.platform.audit.recorded` (`shared/web/.../audit/KafkaAuditEventAdapter.java:25`), and registry reads it.

The graph draws these edges as direct calls, so they give the wrong impression:
- The services do not call registry. They write to Kafka and continue. If registry stops, they do not fail.
- The blast radius of registry lists all services as impacted. That is false.
- A topic edge and a broker edge (`service → kafka`, plan 041) have the same protocol `kafka`. The graph, the blast radius, and SPOF cannot tell them apart.

The topic edge is useful data ("who reads my topic"). The user wants to keep it, with a different look and a legend.

## Solution
- A new protocol `topic` marks a `producer → consumer` edge. The broker edge keeps `kafka`.
- The graph draws a `topic` edge with a dotted line in a separate color. A legend tells what each line means.
- The blast radius, SPOF (fan-in), and cycles skip `topic` edges.
- At runtime, the topic join removes the old observed `kafka` edge of the same pair. Production is clean a few minutes after the deploy.

## User stories
1. As an operator, I want the blast radius of a service to list only the services that fail with it, so that I trust it.
2. As a developer, I want to see in the graph which services read the topics of my service, and to see that this is not a direct call.
3. As a reader of the graph, I want a legend, so that I know what each line style means.

## Business rules
- **BR-1**: `DependencyProtocol` gets the value `TOPIC` (db value `topic`). A migration adds `topic` to `dependencies_protocol_check`. `VARCHAR(10)` is long enough.
- **BR-2**: The topic join of ADR-0029 makes edges with the protocol `topic`, not `kafka`. The join rule, the topic rows, and the TTL do not change. The broker edge of plan 041 BR-3 keeps `kafka`.
- **BR-3**: The blast radius (both directions), the SPOF query (fan-in), and the cycle query skip each edge with the protocol `topic`, declared or observed. The filter is in the SQL of `JdbcDependencyGraphViewRepository`. Also, the blast-radius `via` badges do not list `topic`.
- **BR-4**: The graph, the dependencies lists, and the drift page still show `topic` edges. Drift compares pairs and ignores the protocol, so a declared `kafka` edge `registry → topology` matches an observed `topic` edge. Drift does not change.
- **BR-5**: A user can declare a `topic` edge. The protocol list of the dependency dialog has `TOPIC` with the label "Topic (async)". The OpenAPI enum of topology has `TOPIC`.
- **BR-6**: The graph draws a `topic` edge with a dotted line (`stroke-dasharray: 2 4`) in the color `var(--chart-3)`. A drift color has priority over the topic color, but the line stays dotted, so a topic edge with drift is still a topic edge.
- **BR-7**: The graph page shows one legend, `GraphLegend`, in place of `DriftLegend`. It shows "Direct call" (solid gray) and "Topic (async)" (dotted). It shows "Undeclared" and "Missing" only when the graph has a drift edge, as today. It shows "Topic (async)" only when the graph has a `topic` edge.
- **BR-8**: When the topic join makes or refreshes a `topic` edge `A → B`, it soft-deletes the live observed `kafka` edge `A → B` of the same tenant, if one exists. It uses the normal remove path, so the outbox gets a `dependency.removed` event. A broker edge `A → kafka` has a different pair, so it does not change. A declared edge does not change. No migration changes the old edges.
- **BR-9**: The removal runs in the span worker (a background job), in the same transaction as the join. A repeated join finds no `kafka` edge, so it writes no event.
- **BR-10**: Contract reads edges only with the protocols of its allowlist (`JdbcInboundEdgeRepository.java:27`), so `topic` edges are not consumers. Contract needs no change. T3 confirms this with a test.

## Scenarios
### S-1: A topic gives a `topic` edge (BR-2)
- Given the catalog services `registry`, `topology`, and `kafka`
- When a PRODUCER span from `registry` and a CONSUMER span from `topology` have the destination `cartogra.registry.service.changed` and `server.address = kafka:9092`
- Then the edge `registry → topology` has the protocol `topic`
- And the edges `registry → kafka` and `topology → kafka` have the protocol `kafka`

### S-2: The blast radius skips topic edges (BR-3)
- Given the edges of S-1
- When a user reads the blast radius of `topology`
- Then "impacted" does not list `registry`
- And the blast radius of `kafka` lists `registry` and `topology`

### S-3: SPOF and cycles skip topic edges (BR-3)
- Given five services with a `topic` edge to `registry`, and no other edge to `registry`
- Then the SPOF list does not have `registry`
- Given the `topic` edges `a → b` and `b → a`
- Then the cycle list is empty

### S-4: Drift matches a declared Kafka edge (BR-4)
- Given a declared `kafka` edge `registry → topology`, created 8 days ago, and the observed `topic` edge of S-1
- When the drift sweep runs
- Then no MISSING drift exists for `registry → topology`

### S-5: Declare a topic edge (BR-5)
- When a user declares `a → b` with the protocol `TOPIC`
- Then the API returns 201, and the edge has the protocol `TOPIC`

### S-6: The join removes the old Kafka edge (BR-8)
- Given the observed `kafka` edges `gateway → registry` and `gateway → kafka`
- When a PRODUCER span from `gateway` and a CONSUMER span from `registry` have the destination `cartogra.platform.audit.recorded`
- Then `gateway → registry` has a live `topic` edge
- And the old `kafka` edge `gateway → registry` has `deleted_at`, and the outbox has a `dependency.removed` event for it
- And `gateway → kafka` keeps `kafka`

### S-7: A repeated join writes no event (BR-9)
- Given the result of S-6
- When the same spans come again
- Then the outbox has no new `dependency.removed` event

### S-8: The graph draws a topic edge (BR-6, BR-7)
- Given a graph with one `topic` edge and one `http` edge
- Then the `topic` line has `stroke-dasharray` `2 4`, and the `http` line is solid
- And the legend shows "Direct call" and "Topic (async)", and no drift items

### S-9: Contract ignores topic edges (BR-10)
- Given a `dependency.observed` event with the protocol `topic` to the service of a contract
- Then the consumer list of the contract does not have the source service

## Decisions
- **A new protocol, not a flag.** The unique index has the protocol, so a `topic` edge and a direct edge of the same pair are two rows. The blast radius filter is one `protocol <> 'topic'` clause. A flag column needs a change of the materialized view and of each query, for the same result.
- **The name `topic`.** It is short and fits `VARCHAR(10)`. It tells "through a topic", and it is not specific to Kafka.
- **The join removes the old edges, not a migration.** The join knows that `A → B` goes through a topic. A migration must guess this from the topic rows, and a Java migration imports the application classes. Cartogra sends spans all the time, so each old edge goes a few minutes after the deploy.
- **Declared `kafka` edges do not change.** A user declared them, and drift still matches them (BR-4). But they still count in the blast radius. T8 tells the operator to change the declared topic edges of the Cartogra tenant to `TOPIC`.

## Test seams
- Topology unit: `ObservedDependencyServiceTest` (S-1, S-6), `BlastRadiusServiceTest` (the `via` filter). S-4 has no unit seam, because drift ignores the protocol; an IT covers it.
- Topology IT: `OtelSpanWorkerIT` (S-1), `JdbcDependencyGraphViewRepositoryIT` (S-2, S-3), `DependencyControllerIT` (S-5), `OtelSpanWorkerIT` (S-6, S-7), `DriftControllerIT` or the drift sweep IT (S-4).
- Contract IT: `DependencyEventConsumerIT` (S-9).
- Frontend unit: `DependencyGraph.test.tsx` (S-8 line styles), a new `GraphLegend.test.tsx`.

## E2E coverage
Extend `frontend/e2e/graph.ts` or the graph spec. It declares a `TOPIC` edge between two new services through the API, opens `/graph`, and checks that the legend shows "Topic (async)". It opens the blast radius of the target and checks that the source is not listed. The e2e stack sends no Kafka spans, so a declared edge is the test seam.

## Tasks
### T1: Add the protocol `topic`
- Module: `services/topology`
- Files: `domain/DependencyProtocol.java`, a new `db/migration/V020__add_topic_protocol.sql`, `docs/api/topology.openapi.yaml`, `DependencyControllerIT`
- Change: BR-1 and BR-5 (backend part).
- Done when: S-5 passes, and the OpenAPI check passes.

### T2: The topic join makes `topic` edges
- Module: `services/topology`
- Depends on: T1
- Files: `domain/ObservedDependencyService.java` (`joinMessaging`), `domain/ObservedDependencyServiceTest.java`, `infrastructure/kafka/OtelSpanWorkerIT.java`
- Change: BR-2.
- Done when: S-1 passes.

### T3: Skip topic edges in the blast radius, SPOF, and cycles
- Module: `services/topology`, `services/contract` (a test only)
- Depends on: T1
- Files: `infrastructure/jdbc/JdbcDependencyGraphViewRepository.java` (`findBlastRadius`, `findCycles`, `findFanIn`, and the edges of `connectionsFromPreviousHop`), `domain/BlastRadiusService.java`, their tests, contract `DependencyEventConsumerIT`
- Change: BR-3 and BR-10. Use a SQL clause, not a filter in Java, for the traversal queries.
- Done when: S-2, S-3, S-4, and S-9 pass.

### T4: Remove the old topic edges at runtime
- Module: `services/topology`
- Depends on: T2
- Files: `domain/ObservedDependencyService.java` (`joinMessaging`), the repository of the dependencies if a method is necessary, `ObservedDependencyServiceTest`, `OtelSpanWorkerIT`
- Change: BR-8 and BR-9. No Flyway migration.
- Done when: S-6 and S-7 pass.

### T5: Draw topic edges, and add the legend
- Module: `frontend`
- Depends on: T1
- Files: `src/lib/topology-types.ts`, `src/components/DependencyGraph.tsx`, `DependencyGraph.test.tsx`, a new `src/components/GraphLegend.tsx` and its test, `src/components/DriftLegend.tsx` (remove), `src/routes/_authenticated/graph.tsx`, `src/components/DependencyDialog.tsx`
- Change: BR-5 (the dialog), BR-6, and BR-7. Read `DESIGN.md` first. Check that `--chart-4` has a contrast of 3:1 or more on the graph background, in light and dark. If not, pick a different chart token, and write the token in the plan.
- Done when: S-8 passes, and lint, typecheck, and the unit tests pass.

### T6: E2E
- Module: `frontend`
- Depends on: T3, T5
- Files: the graph spec in `frontend/e2e/`
- Change: see "E2E coverage". Check what runs on port 8080 first.
- Done when: the spec passes.

### T7: Update the docs
- Module: docs
- Files: `docs/adr/0029-observed-edges-from-otel-spans.md` (amend point 6 "Kafka": the protocol `topic`, not in the blast radius), `services/topology/CONTEXT.md` (line 34, a new term "Topic edge"), `docs/runbooks/connections.md` (line 359: the protocol `topic`), the table of declared dependencies of plan 040 BR-8 in its runbook (the topic edges get `TOPIC`), `docs/roadmap.md` (new item 8.11)
- Done when: `rg -n "producer of a topic gets a \`kafka\` edge" docs` gives no line, and 8.11 is in the roadmap.

### T8: Deploy and check on production
- Module: none (the user runs it)
- Change: merge and deploy. Change the declared topic edges of the Cartogra tenant to `TOPIC` on the screen. After 10 minutes, look at the graph and the blast radius of `registry`.
- Done when: AC-2 to AC-5 pass.

## Acceptance criteria
- **AC-1**: S-1 to S-9 pass in the tests.
- **AC-2**: The edges from the services to `registry` through the audit topic are dotted in the graph, and the legend shows "Topic (async)".
- **AC-3**: The blast radius of `registry` does not list the services that only write audit events.
- **AC-4**: The edges `→ kafka` stay solid, and the blast radius of `kafka` lists each Kafka client.
- **AC-5**: The drift page has no new MISSING drift for a declared Kafka edge between Cartogra services.

## Out of scope
- A "Topics" tab on the service page.
- Topic names on the edge. The graph tooltip shows the protocol and the metadata, as today.
- Other messaging systems than Kafka.

## Notes
- Risk: after the deploy, each old edge gets one `dependency.removed` event when its next span comes. Production has a small number of edges, so the relay sends them in one or two runs (relay interval 30 s).
- Risk: an e2e or a customer script that expects `kafka` for a `producer → consumer` edge breaks. The ADR amendment tells this.

## Changes during execution
- 2026-12-08: T5 uses `--chart-3`, not `--chart-4`. On `--card`, `--chart-4` gives 2.24:1 in light (fails). `--chart-3` gives 3.99:1 light, 6.42:1 dark.
- 2026-12-08: T4 has no `V021` migration. The topic join removes the old `kafka` twin at runtime (BR-8, BR-9, S-6, S-7). Reason: the user rejected a Java migration that imports the application classes. Observed edges have no TTL, so the old edges need a removal.
- 2026-12-08: S-4 moves to an IT. Drift ignores the protocol, so a unit test with mocks cannot tell `kafka` from `topic`.
