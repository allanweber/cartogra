# Checklist: Observe the infrastructure dependencies
Plan: [plan.md](./plan.md)

## Tasks
- [x] T1 Resolve a host by its first label, and prefer the host for a DB: the unit tests for S-1 to S-3 pass
- [x] T2 Make a broker edge from a Kafka span: the unit tests for S-4 and S-5 and `OtelSpanWorkerIT` pass
- [x] T3 Add the broker to the Kafka spans: S-8 and the other Kafka ITs pass
- [x] T4 Make JDBC spans: S-6 and the ITs of each service pass, and a `@Scheduled` run makes no span
- [x] T5 Make Valkey spans: S-7 passes
- [x] T6 Stop the exported spans of the span worker: S-9 and the topology Kafka ITs pass
- [x] T7 Skip headless Services in the k8s watch: S-10 and `KubernetesWorkerIT` pass
- [x] T8 Drop the DB spans from Grafana Cloud: `helm lint`, `helm template`, and `otelcol-contrib validate` pass (needs approval)
- [x] T9 Write the Beyla section: `bash -n` passes on each command block
- [ ] T10 Deploy and check on production: AC-2 to AC-7 pass (the user runs them)
- [x] T11 Update the docs: the ADR-0029 amendment, both CONTEXT.md files, and roadmap 8.10

## Acceptance criteria
- [x] AC-1 S-1 to S-11 pass in the tests
- [ ] AC-2 Observed `db` edges to `postgres` from the five services, and `gateway → valkey`
- [ ] AC-3 Observed `kafka` edges to `kafka`, and the blast radius of `kafka` lists them
- [ ] AC-4 No `kafka-headless` in the catalog after one resync
- [ ] AC-5 No span with `db.system` in Grafana Cloud
- [ ] AC-6 The intake rate of span batches is not higher than before the deploy
- [ ] AC-7 No DB edge goes to the service `cartogra`
