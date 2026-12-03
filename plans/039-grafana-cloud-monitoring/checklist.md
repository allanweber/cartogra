# Checklist: Grafana Cloud monitoring
Plan: [plan.md](./plan.md)

## Tasks
- [x] T1 Add the shared redaction fragment: the user runs the S-1 commands, and Loki shows `[email]` and keeps the user UUID
- [x] T2 Add the Grafana Cloud config to the collector chart: `helm lint`, `helm template` (S-3), `docker compose config -q` (S-2), and `otelcol-contrib validate` pass
- [x] T3 Collect the cluster metrics: `helm lint`, `helm template`, and `kubectl apply --dry-run=client -f infra/k8s/cluster-setup.yaml` pass
- [x] T4 Collect the Postgres, Kafka, and Valkey metrics: `helm lint`, `otelcol-contrib validate`, and two runs of `bootstrap-roles.sql` pass
- [x] T5 Add the log agent: `helm lint`, `helm template`, and the `cluster-setup.yaml` dry run pass; `rg -n 'runAsUser: 0' infra/helm` gives one match; no workflow names `log-agent`
- [x] T6 Write the dashboards and the alert rules: `jq empty` passes on each file, and the 8 expressions match `rules.yml`
- [x] T8 Write the manual steps as commands in `deployment.md`: the user approves the section
- [x] T9 Deploy and check on production: AC-1 to AC-5 pass (the user runs them)
- [x] T10 Remove the in-cluster alerting: `helm lint`, `helm template`, and the `rg` search of T10 pass
- [x] T11 Record ADR-0036: `rg -q 'ADR-0036'` over ADR-0008, ADR-0032, and the ADR index passes
- [ ] T12 Update the roadmap, the issue, the rules, and the context files: the `rg` search passes, and the user approved the text of #153

## Acceptance criteria
- [x] AC-1 A gateway → registry trace opens its logs
- [x] AC-2 Node, pod, Kafka, and Postgres metrics show, with fewer than 8,000 series
- [x] AC-3 Kafka pod logs show, with no duplicate service lines
- [x] AC-4 The compose test proves the redaction of the email, and the user ID stays
- [x] AC-5 The no-data alert sends an email
- [ ] AC-6 All 10 rules exist, and the `alerting` chart is removed
