# Checklist: Cartogra maps itself
Plan: [plan.md](./plan.md)

## Tasks
- [x] T1 Use the instrumented RestClient.Builder (8.9): the four `*.emitsClientSpan` tests pass
- [x] T2 Turn on the Kafka observation (8.9): `DependencyEventConsumerIT.producerAndConsumerSpansExist` passes
- [x] T3 Copy the self-telemetry spans to the Cartogra tenant: `helm lint`, `helm template`, and `otelcol-contrib validate` pass (needs approval)
- [x] T4 Give the k8s watch a reader for the namespace cartogra: `kubeconform -strict` on `cluster-setup.yaml` passes
- [x] T5 Write the runbook for the Cartogra tenant as a customer: `bash -n` passes, and section 16 has no SQL
- [x] T6 Run the contract check on Cartogra's own PRs: `actionlint` passes
- [x] T7 (removed: no purge file, see BR-10)
- [x] T8 Write the guest demo SQL and delete the Halcyon seed: S-7 passes on the dev Postgres (needs approval)
- [x] T9 Run the guest demo SQL each day: `actionlint` passes
- [x] T10 Remove the Halcyon workloads from the repo: lint, `kubeconform`, and the `rg` search of T10 pass
- [x] T11 Write the runbook commands for the operator steps: only `guest-demo.sql` is named as a file, and `bash -n` passes on each command block
- [ ] T12 Deploy and check on production: AC-2 to AC-5 and AC-7 pass (the user runs them)
- [x] T13 Update the docs: the `rg` search of T13 passes
- [x] T14 Label the OAuth buttons for login only when signup is off: the two `login.test.tsx` tests, lint, and typecheck pass
- [x] T16 Discover the services of a monorepo in Ingestion: the unit tests, `MonorepoServiceControllerIT`, `SyncWorkerIT › a monorepo emits one service, owner, and spec per folder`, and the ingestion build pass
- [x] T17 (removed: Contract does not change, see BR-26)
- [x] T18 Add the Monorepo services card to Settings → SCM: the two `MonorepoServicesCard.test.tsx` tests, the e2e of S-9, lint, and typecheck pass

## Acceptance criteria
- [x] AC-1 CLIENT, PRODUCER, and CONSUMER spans exist in the ITs
- [ ] AC-2 The Cartogra tenant shows its services and observed edges
- [ ] AC-3 No `/api/otlp` span is in the Cartogra tenant
- [ ] AC-4 The guest demo shows the static Halcyon data after `guest-demo.sql`
- [ ] AC-5 The daily `guest-demo.yml` is green, with no false "missing" drift after 8 days
- [ ] AC-6 No Halcyon namespace and no Halcyon deploy step
- [ ] AC-7 A breaking spec change blocks a Cartogra PR, and the label allows it
- [ ] AC-8 The monorepo rows give the six Cartogra services with owners, and the five contracts from discovery
