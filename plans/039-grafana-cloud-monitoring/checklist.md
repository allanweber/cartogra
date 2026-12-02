# Checklist: Grafana Cloud monitoring
Plan: [plan.md](./plan.md)

## Tasks
- [ ] T1 Add the shared redaction fragment: `infra/grafana-cloud/test-redaction.sh` prints `PASS` (needs approval to start containers)
- [ ] T2 Add the Grafana Cloud config to the collector chart: `helm lint`, `helm template` (S-3), `docker compose config -q` (S-2), and `otelcol-contrib validate` pass
- [ ] T3 Collect the cluster metrics: `helm lint`, `helm template`, and `kubectl apply --dry-run=client -f infra/k8s/cluster-setup.yaml` pass
- [ ] T4 Collect the Postgres, Kafka, and Valkey metrics: `helm lint`, `otelcol-contrib validate`, and two runs of `bootstrap-roles.sql` pass
- [ ] T5 Add the log agent: `helm lint`, `helm template`, and the `cluster-setup.yaml` dry run pass; `rg -n 'runAsUser: 0' infra/helm` gives one match; no workflow names `log-agent`
- [ ] T6 Write the dashboards and the alert rules: `apply.sh --dry-run` passes, and the 8 expressions match `rules.yml`
- [ ] T7 Apply the files from CI: `actionlint .github/workflows/grafana-cloud.yml` passes
- [ ] T8 Write the wizard for the manual steps: `bash -n` and `shellcheck` pass
- [ ] T9 Deploy and check on production: AC-1 to AC-5 pass (the user runs them)
- [ ] T10 Remove the in-cluster alerting: `helm lint`, `helm template`, and the `rg` search of T10 pass
- [ ] T11 Record ADR-0036: `rg -q 'ADR-0036'` over ADR-0008, ADR-0032, and the ADR index passes
- [ ] T12 Update the roadmap, the issue, the rules, and the context files: the `rg` search passes, and the user approved the text of #153

## Acceptance criteria
- [ ] AC-1 A gateway → registry trace opens its logs
- [ ] AC-2 Node, pod, Kafka, and Postgres metrics show, with fewer than 8,000 series
- [ ] AC-3 Kafka pod logs show, with no duplicate service lines
- [ ] AC-4 The compose test proves the redaction
- [ ] AC-5 The no-data alert sends an email
- [ ] AC-6 All 10 rules exist, and the `alerting` chart is removed
