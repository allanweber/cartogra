# Checklist: Topic edges: a separate line style, and no blast radius
Plan: [plan.md](./plan.md)

## Tasks
- [x] T1 Add the protocol `topic`: S-5 and the OpenAPI check pass
- [x] T2 The topic join makes `topic` edges: S-1 passes
- [x] T3 Skip topic edges in the blast radius, SPOF, and cycles: S-2, S-3, S-4, and S-9 pass
- [x] T4 Remove the old topic edges at runtime: S-6 and S-7 pass
- [x] T5 Draw topic edges, and add the legend: S-8, lint, typecheck, and the unit tests pass
- [x] T6 E2E: the graph spec passes
- [x] T7 Update the docs: ADR-0029, topology CONTEXT.md, connections.md, the plan 040 table, and roadmap 8.11
- [ ] T8 Deploy and check on production: AC-2 to AC-5 pass (the user runs them)

## Acceptance criteria
- [x] AC-1 S-1 to S-9 pass in the tests
- [ ] AC-2 The audit-topic edges to `registry` are dotted, and the legend shows "Topic (async)"
- [ ] AC-3 The blast radius of `registry` does not list the audit writers
- [ ] AC-4 The edges `→ kafka` stay solid, and the blast radius of `kafka` lists each client
- [ ] AC-5 No new MISSING drift for a declared Kafka edge between Cartogra services

## Verification
- [x] `./gradlew build`
- [x] Frontend lint, typecheck, and unit tests
- [x] Playwright e2e
