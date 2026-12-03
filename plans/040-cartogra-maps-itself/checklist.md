# Checklist: Cartogra maps itself
Plan: [plan.md](./plan.md)

## Tasks
- [ ] T1 Use the instrumented RestClient.Builder (8.9): the four `*.emitsClientSpan` tests pass
- [ ] T2 Turn on the Kafka observation (8.9): `InboundEdgeConsumerIT.producerAndConsumerSpansExist` passes
- [ ] T3 Copy the self-telemetry spans to the Cartogra tenant: `helm lint`, `helm template`, `otelcol-contrib validate`, and `test-self-tenant.sh` pass (containers need approval)
- [ ] T4 Give the k8s watch a reader for the namespace cartogra: the `cluster-setup.yaml` dry run passes
- [ ] T5 Write the self catalog file and its script: `pnpm test` and `pnpm typecheck` in `seed/cartogra-self` pass
- [ ] T6 Run the contract check on Cartogra's own PRs: `actionlint` passes
- [ ] T7 Write the purge script: S-6 passes against the dev Postgres (needs approval)
- [ ] T8 Make the Acme seed static: `pnpm test`, `pnpm typecheck`, and S-7 pass
- [ ] T9 Send the burst each day: `actionlint` passes
- [ ] T10 Remove the Acme workloads from the repo: lint, dry run, and the `rg` search of T10 pass
- [ ] T11 Write the wizard for the operator steps: `bash -n` and `shellcheck` pass
- [ ] T12 Deploy and check on production: AC-2 to AC-5 and AC-7 pass (the user runs them)
- [ ] T13 Update the docs: the `rg` search of T13 passes

## Acceptance criteria
- [ ] AC-1 CLIENT, PRODUCER, and CONSUMER spans exist in the ITs
- [ ] AC-2 The Cartogra tenant shows its services and observed edges
- [ ] AC-3 No `/api/otlp` span is in the Cartogra tenant
- [ ] AC-4 `pnpm acme verify` passes on the static guest tenant
- [ ] AC-5 The daily burst is green, with no false "missing" drift after 8 days
- [ ] AC-6 No Acme namespace and no Acme deploy step
- [ ] AC-7 A breaking spec change blocks a Cartogra PR, and the label allows it
- [ ] AC-8 A second `apply` run makes no write
