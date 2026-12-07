# Grafana Cloud monitoring
Issue: #153  ·  Branch: `feat/8.6-grafana-cloud-monitoring`

## Linked issue
Issue #153, `[8.6] Grafana dashboards + alerts`, is open in `allanweber/cartogra`. This plan moves 8.6 earlier from Phase 8 and changes its scope to Grafana Cloud. T12 updates the roadmap line and the issue text.

## Branch name
Use `feat/8.6-grafana-cloud-monitoring`. This follows the repo strategy `feat/<story>-<name>`.

## Problem
On production (cartogra.dev), nobody can see a trace or a log. The collector sends traces and logs to `nop`. The only monitoring is the in-cluster `alerting` chart (Prometheus and Alertmanager) with 8 rules and email. There are no dashboards. If the node dies, the alerts die with it. The node has about 1.6 GiB of memory that is not requested (5868 Mi of 7.5 GiB requested on 2026-12-02), so a self-hosted LGTM stack (about 1 GiB) does not fit.

## Solution
Send the self-telemetry of Cartogra and its cluster to Grafana Cloud (Free plan, EU region). See ADR-0036 and the terms in `CONTEXT-MAP.md`, "Telemetry Terms".

1. The current collector gets a second config file. The Helm chart loads it only when `grafanaCloud.enabled` is true. The file adds an OTLP export to Grafana Cloud, a kubelet cAdvisor scrape, the `k8s_cluster` receiver, and receivers for Postgres, Kafka, and Valkey.
2. A shared redaction fragment removes emails, API keys, and tokens before each export. User IDs stay.
3. A one-pod log agent (DaemonSet, collector image, root, read-only) reads `/var/log/pods` for the pods that are not Java services. It sends to the collector.
4. Dashboards and alert rules are files in `infra/grafana-cloud/`. A CI job applies them with the Grafana provisioning HTTP API.
5. When the new alerts work on production, the `alerting` chart is removed.

The Java services do not change. They already send traces, metrics, and logs over OTLP to the collector.

## User stories
1. As the operator, I want to open a trace of a production request and see its logs, so that I can find the cause of an error.
2. As the operator, I want node, pod, and container metrics, so that I can see memory pressure before an OOM kill.
3. As the operator, I want Kafka consumer lag, so that I can see a stuck projection.
4. As the operator, I want Postgres and Valkey metrics, so that I can see connection and memory problems.
5. As the operator, I want the logs of Kafka, Postgres, Valkey, traefik, and the k3s system pods, so that I can see errors outside the Java services.
6. As the operator, I want an email when no data comes from the cluster for 5 minutes, so that I know when the node is dead.
7. As the operator, I want the 8 current alerts in Grafana Cloud, so that I keep the same protection.
8. As the operator, I want an email at 80% of the free trace quota, so that I can act before data is dropped.
9. As the operator, I want dashboards and alert rules as files with review, so that each change has a history.
10. As a customer, I want no tenant span to leave Cartogra, so that my data stays with Cartogra.
11. As a user, I want my email removed from the logs before they leave Cartogra, so that a third party cannot identify me.
12. As a developer, I want local dev to work without a Grafana Cloud account, so that I can run the stack offline.

## Business rules
- **BR-1**: Only self-telemetry goes to Grafana Cloud. No collector pipeline reads the Kafka topic `cartogra.observability.spans` or receives tenant spans. The gateway intake (ADR-0035) does not change.
- **BR-2**: The Grafana Cloud parts are in `infra/helm/cartogra/charts/collector/files/grafana-cloud.yml`. The chart adds `--config=` for that file only when `grafanaCloud.enabled` is true. The default is false. `values-production.yaml` sets it to true. `docker-compose.yml` and `docker-compose.dev.yml` do not load the file.
- **BR-3**: The collector reads the secrets from files: `${file:/etc/cartogra/secrets/<key>}`. The secrets are in the sealed Secret `collector`, mounted as a volume. The keys are `grafana-cloud-otlp-endpoint`, `grafana-cloud-instance-id`, `grafana-cloud-token`, and `postgres-monitor-password`. No secret is an environment variable.
- **BR-4**: Each pipeline that exports outside the cluster has the processor `transform/redact` from the shared file `files/redaction.yml`. It replaces these values in log bodies, log attributes, and span attributes:
  - email addresses with `[email]`
  - the values of the headers and attributes `X-Cartogra-Api-Key`, `Authorization`, and `Cookie` with `[redacted]`
  - strings that match the API key prefix of Cartogra or a JWT (`eyJ…\.…\.…`) with `[redacted]`
  
  User IDs (random UUIDs), tenant IDs, tenant service names, and repository names stay.
- **BR-5**: The dev collector (`infra/docker-compose/otel-collector.yml`) also loads `files/redaction.yml`, so that the local Loki shows the same redaction.
- **BR-6**: Trace sampling stays at `probability: 1.0` in all services.
- **BR-7**: The cluster metrics come from a `prometheus` receiver that scrapes the kubelet `/metrics/cadvisor` endpoint. It uses the same `metric_relabel_configs` as the current `alerting` chart, so the metric names of the 8 rules do not change. The `k8s_cluster` receiver adds the pod phase, the restarts, and the reason of the last termination (for example `OOMKilled`).
- **BR-8**: The collector reads Postgres with the role `cartogra_monitor`. The role has `LOGIN` and `pg_monitor` only. It has no access to the tables of a service. `bootstrap-roles.sql` creates it with the variable `monitor_password`.
- **BR-9**: The Kafka NetworkPolicy allows the label `app: collector`. The `kafkametrics` receiver reads only the broker, topic, and consumer group metrics.
- **BR-10**: The total of active metric series stays below 8,000 (80% of the free limit). Each receiver has an allowlist of metrics.
- **BR-11**: The log agent is the chart `infra/helm/log-agent` (not a subchart of the umbrella). It runs in its own namespace `log-agent`, with the Pod Security label `enforce: privileged`, because the `baseline` level of the namespace `cartogra` blocks `hostPath`. The operator installs and upgrades it with the admin kubeconfig. CI never deploys it, and the `deployer` ServiceAccount has no rights in that namespace, so a stolen CI token cannot make a root pod. It is a DaemonSet with one container. It runs as `runAsUser: 0` with `readOnlyRootFilesystem: true`, `allowPrivilegeEscalation: false`, and `capabilities.drop: [ALL]`. It mounts `/var/log/pods` read-only with `hostPath`. It reads the files of all pods, except the pods with the label `app` set to `gateway`, `registry`, `ingestion`, `topology`, or `contract`. It sends OTLP to `collector.cartogra.svc:4317`. Its memory is 64 Mi (request = limit). The values file has a comment that names ADR-0036 as the reason for the root user.
- **BR-12**: The collector memory is 320 Mi (request = limit), with `memory_limiter` at `limit_mib: 256` and `spike_limit_mib: 64`.
- **BR-13**: The Grafana Cloud alert rules are these:
  - the 8 rules of `charts/alerting/files/rules.yml`, with the same expressions, `for` durations, and severities
  - `ClusterDataMissing`: no `machine_memory_bytes` series for 5 minutes, with "no data" set to alerting
  - `TraceQuotaHigh`: trace usage of the month above 80% of the free limit, from the usage data source of the stack
  
  All rules send email to `ALERT_EMAIL` through one contact point and one notification policy.
- **BR-14**: The dashboards are these:
  - **Platform**: request rate, error rate, and max and average latency for each service, from the `http.server.requests` metrics of the services
  - **Cluster**: node and container CPU, memory, restarts, and OOM kills
  - **Datastores**: Kafka consumer lag, Postgres connections and database size, and Valkey memory
- **BR-15**: Each dashboard and each rule has a fixed `uid`. The commands of the section "Grafana Cloud" in `docs/runbooks/deployment.md` create or replace each object by its `uid` with `curl`. A second run makes no change.
- **BR-16**: No CI job and no script applies the files. After a change to `infra/grafana-cloud/**` is merged, the user runs the numbered `curl` commands of the runbook. The commands read `GRAFANA_CLOUD_URL`, `GRAFANA_CLOUD_API_TOKEN`, and `ALERT_EMAIL` from the shell of the user.
- **BR-17**: The `alerting` chart is removed only after check AC-5 passes on production. The removal includes the umbrella entry, the values, the ClusterRoleBinding for the ServiceAccount `alerting`, and the deploy settings for SMTP that only the chart uses.
- **BR-18**: The backup heartbeats on healthchecks.io (ADR-0032) do not change.

## Scenarios
### S-1: The redaction removes PII and secrets (BR-4, BR-5)
- Given the dev stack with the dev collector
- When a test sends an OTLP log with the body `sync failed for halcyon/ledger-service, user a@b.com` and the attribute `user.id = <uuid>`
- Then the line in the local Loki shows `sync failed for halcyon/ledger-service, user [email]` and `user.id = <uuid>` (not changed)

### S-2: Compose does not need Grafana Cloud (BR-2, BR-12)
- Given `docker-compose.yml` with no Grafana Cloud secret
- When `docker compose config -q` runs
- Then it passes, and the collector command has one `--config` only

### S-3: The production chart loads the Grafana Cloud file (BR-2, BR-3)
- Given `values-production.yaml`
- When `helm template` renders the collector
- Then the container has two `--config` arguments, the Secret `collector` is a volume, and no env value has a token

### S-4: A trace links to its logs (BR-1, BR-4)
- Given production after the deploy
- When the operator opens a `gateway → registry` trace in Tempo
- Then "Logs for this span" shows the log lines of that trace in Loki

### S-5: Cluster and datastore metrics arrive (BR-7, BR-8, BR-9, BR-10)
- Given production after the deploy
- When the operator opens the Cluster and Datastores dashboards
- Then each panel has data, and the series count of the stack is below 8,000

### S-6: Kafka logs arrive from the log agent (BR-11)
- Given production after the deploy
- When the operator queries `{k8s_pod_name=~"kafka.*"}` in Loki
- Then lines from the Kafka broker show
- And a query for `{k8s_pod_name=~"registry.*"}` shows each line one time only

### S-7: A dead collector fires the no-data alert (BR-13)
- Given production, with the operator's approval for this run
- When the operator scales the collector to 0 for up to 15 minutes (the email came after approximately 12 minutes: 5 minutes of lookback, `for: 5m`, and the group wait)
- Then `ClusterDataMissing` sends an email to `ALERT_EMAIL`
- And after the scale back to 1, the alert resolves

### S-8: The apply script is idempotent (BR-15, BR-16)
- Given the files in `infra/grafana-cloud/`
- When the user runs the apply commands two times
- Then the second run reports no change

## Decisions
- **Second config file, not a template.** The collector merges more than one `--config`. Compose keeps the shared base file, and the chart adds the Grafana Cloud file. Note: the merge replaces lists, so the Grafana Cloud file restates each complete `service.pipelines` entry that it changes.
- **cAdvisor scrape, not `kubeletstats`.** The cAdvisor metric names are the names that the 8 rules use now. The rules move with no change to their expressions.
- **Service RED metrics from `http.server.requests`, not a `spanmetrics` connector.** The services already export these metrics. A connector adds memory and series.
- **The provisioning HTTP API with `curl`, not Terraform.** No state file and no new tool. The user runs the commands by hand; no CI job and no script.
- **One sealed Secret `collector` for all collector secrets.** One wizard step seals it.

## Test seams
- `jq empty` validates each dashboard and each alert file. I run it locally. It sends nothing.
- The redaction check of S-1 is a list of numbered commands in `docs/runbooks/deployment.md`. The user runs them against the dev compose stack. No script file.
- `otelcol-contrib validate --config=...` checks each collector config. Run it in the collector image. This also needs approval, because it starts a container.

## E2E coverage
Plan A has no UI change, so it has no Playwright e2e. The production checks AC-1 to AC-5 replace it. The user runs them with whole commands from T9.

## Tasks
### T1: Add the shared redaction fragment
- Implements: BR-4, BR-5, S-1
- Module: `infra/helm`, `infra/docker-compose`
- Files: `infra/helm/cartogra/charts/collector/files/redaction.yml`, `infra/docker-compose/otel-collector.yml`, `infra/docker-compose/docker-compose.dev.yml`, `docs/runbooks/deployment.md`
- Depends on: none
- Change: Write `transform/redact` with the OTTL statements of BR-4 for logs and traces. Mount the file in the dev collector and add a second `--config`. Add `transform/redact` to the dev logs and traces pipelines. Write the S-1 check as numbered commands in `deployment.md`.
- Test: The user starts the dev stack and runs the S-1 commands.
- Done when: The Loki line shows `[email]` and no raw email, and `user.id` keeps its UUID.

### T2: Add the Grafana Cloud config to the collector chart
- Implements: BR-2, BR-3, BR-12, S-2, S-3
- Module: `infra/helm`
- Files: `infra/helm/cartogra/charts/collector/files/grafana-cloud.yml`, `infra/helm/cartogra/charts/collector/templates/app.yaml`, `infra/helm/cartogra/charts/collector/values.yaml`, `infra/helm/cartogra/values-production.yaml`, `infra/k8s/sealed/` (placeholder note only)
- Depends on: T1
- Change: Write `grafana-cloud.yml` with the `basicauth/grafana-cloud` extension, the `otlphttp/grafana-cloud` exporter, and the traces, metrics, and logs pipelines, each with `memory_limiter`, `transform/redact`, and `batch`. Put both files in the ConfigMap. Add `grafanaCloud.enabled` (default false). When it is true, add the two `--config` arguments and mount the Secret `collector`. Set production to true and to 320 Mi. Set `memory_limiter` to 256/64 in the Grafana Cloud file.
- Test: `helm lint infra/helm/cartogra`, `helm template ... -f values-production.yaml` (S-3), `docker compose -f infra/docker-compose/docker-compose.yml config -q` (S-2), and with approval `otelcol-contrib validate` with both files.
- Done when: Lint, template, compose config, and validate pass.

### T3: Collect the cluster metrics
- Implements: BR-7, BR-10, S-5
- Module: `infra/helm`, `infra/k8s`
- Files: `infra/helm/cartogra/charts/collector/files/grafana-cloud.yml`, `infra/helm/cartogra/charts/collector/values.yaml`, `infra/k8s/cluster-setup.yaml`
- Depends on: T2
- Change: Add the `prometheus/kubelet` receiver with the scrape config and the relabel rules of `charts/alerting/templates/deployment.yaml`. Add `k8s_cluster` with an allowlist of metrics. Give the collector a ServiceAccount. Bind `cartogra-node-metrics` to it, and add `list` and `watch` on pods, nodes, namespaces, and the workload kinds that `k8s_cluster` reads. Keep the binding of `alerting` until T10.
- Test: `helm lint`, `helm template`, and `kubectl apply --dry-run=client -f infra/k8s/cluster-setup.yaml`.
- Done when: All pass, and the rendered collector Pod uses the new ServiceAccount.

### T4: Collect the Postgres, Kafka, and Valkey metrics
- Implements: BR-8, BR-9, BR-10, S-5
- Module: `infra/helm`
- Files: `infra/helm/cartogra/charts/collector/files/grafana-cloud.yml`, `infra/helm/cartogra/charts/postgres/files/bootstrap-roles.sql`, `infra/helm/cartogra/charts/kafka/templates/networkpolicy.yaml`, `infra/helm/cartogra/charts/kafka/values.yaml`
- Depends on: T2
- Change: Add `cartogra_monitor` to `bootstrap-roles.sql` (idempotent, `pg_monitor` only, variable `monitor_password`). Add the `postgresql`, `kafkametrics`, and `redis` receivers, each with an allowlist of metrics. Allow `app: collector` in the Kafka NetworkPolicy.
- Test: `helm lint`, `helm template`, and with approval `otelcol-contrib validate`. With approval, run `bootstrap-roles.sql` two times against the dev Postgres.
- Done when: All pass, and the second SQL run gives no error.

### T5: Add the log agent
- Implements: BR-11, S-6
- Module: `infra/helm`
- Files: `infra/helm/log-agent/**`, `infra/k8s/cluster-setup.yaml`, `infra/helm/cartogra/charts/collector/files/grafana-cloud.yml`
- Depends on: T2
- Change: Make the standalone DaemonSet chart of BR-11 with a `filelog` receiver (container parser, the exclusion of the Java service pods) and an `otlp` exporter to `collector.cartogra.svc:4317`. Add the namespace `log-agent` (Pod Security `privileged`) to `cluster-setup.yaml`, with no RoleBinding for `deployer`. Add a logs pipeline in the collector that accepts the agent's OTLP and exports to Grafana Cloud through `transform/redact`. Allow the traffic from the namespace `log-agent` to the collector if a NetworkPolicy applies.
- Test: `helm lint infra/helm/log-agent`, `helm template`, and `kubectl apply --dry-run=client -f infra/k8s/cluster-setup.yaml`. Check that only this chart has `runAsUser: 0`: `rg -n 'runAsUser: 0' infra/helm` gives one match. Check that `rg -n 'log-agent' .github/workflows` gives no match.
- Done when: All pass.

### T6: Write the dashboards and the alert rules
- Implements: BR-13, BR-14, BR-15, S-8
- Module: `infra/grafana-cloud`
- Files: `infra/grafana-cloud/dashboards/{platform,cluster,datastores}.json`, `infra/grafana-cloud/alerts/rules.json`, `infra/grafana-cloud/alerts/contact-point.json`, `infra/grafana-cloud/alerts/policy.json`, `infra/grafana-cloud/README.md`, `docs/runbooks/deployment.md`
- Depends on: T3, T4
- Change: Write the three dashboards and the 10 rules with fixed `uid` values. Write the alert files as JSON, so that `curl` sends them with no conversion. Write the numbered `curl` commands that put each object by its `uid` in the runbook.
- Test: `jq empty` on each file, and a check that the 8 expressions match `charts/alerting/files/rules.yml`.
- Done when: The files are valid JSON and the 8 expressions match.

### T7: (removed)
No CI job. See T6 and the change of 2026-12-02.

### T8: Write the manual steps as commands
- Implements: BR-3, BR-8, BR-16
- Module: `infra/k8s`
- Files: `docs/runbooks/deployment.md`
- Depends on: T2, T4, T6
- Change: Write a section in `deployment.md` with numbered, whole commands. No script file. The user runs each step. The steps are:
  1. Create the Grafana Cloud stack in the EU region.
  2. Create an access policy token with write access for metrics, logs, and traces.
  3. Seal the Secret `collector` with the four keys of BR-3.
  4. Run `bootstrap-roles.sql` with `monitor_password` on production.
  5. Create a service account token for the provisioning API. Keep it in the password manager of the user, not in GitHub.
  6. Run the apply commands of T6.
  7. Apply `cluster-setup.yaml` and install `infra/helm/log-agent` with the admin kubeconfig.
  
  No command prints a token.
- Test: The user reads the section.
- Done when: The user approves the section.

### T9: Deploy and check on production
- Implements: S-4, S-5, S-6, S-7
- Module: none (operations)
- Depends on: T1–T8, and the user's wizard run
- Change: The user deploys and runs AC-1 to AC-5. I give whole commands for each check. I run nothing on production without a yes for that run.
- Done when: AC-1 to AC-5 pass.

### T10: Remove the in-cluster alerting
- Implements: BR-17
- Module: `infra/helm`, `infra/k8s`, `.github`
- Files: `infra/helm/cartogra/charts/alerting/**`, `infra/helm/cartogra/Chart.yaml`, `infra/helm/cartogra/values.yaml`, `infra/helm/cartogra/values-production.yaml`, `infra/k8s/cluster-setup.yaml`, `.github/workflows/deploy.yml`, `infra/helm/cartogra/README.md`
- Depends on: T9 (AC-5 passed)
- Change: Delete the chart and each reference to it. Remove the ClusterRoleBinding for `alerting`. Remove the deploy settings that only the chart uses.
- Test: `helm lint`, `helm template`, and `! rg -n 'alerting' infra/helm .github/workflows` except history comments.
- Done when: All pass.

### T11: Record ADR-0036
- Implements: the decisions of this plan
- Module: `docs`
- Files: `docs/adr/0036-self-telemetry-to-grafana-cloud.md`, `docs/adr/README.md`, `docs/adr/0008-lgtm-observability-stack.md`, `docs/adr/0032-production-on-single-node-k3s.md`
- Depends on: none
- Change: ADR-0036 and its index row exist already. Add an "Amended by ADR-0036" line to ADR-0008 and ADR-0032.
- Test: `rg -q 'ADR-0036' docs/adr/0008-lgtm-observability-stack.md docs/adr/0032-production-on-single-node-k3s.md docs/adr/README.md`.
- Done when: The search passes.

### T12: Update the roadmap, the issue, the rules, and the context files
- Implements: the scope change of 8.6
- Module: `docs`, `.claude`
- Files: `docs/roadmap.md`, `.claude/rules/infra.md`, `infra/helm/cartogra/charts/collector/files/otel-collector.yml` (header comment), `CONTEXT-MAP.md`
- Depends on: T10
- Change: Move 8.6 earlier with the new scope, as was done for 8.1. In `infra.md`, write the exception of the log agent next to "NEVER `runAsUser: 0`", and add the namespace `log-agent` (admin install only) to the namespace list. Change the header comment of the collector config. Show the new text of issue #153 to the user. Edit the issue only after the user says yes.
- Test: `rg -q 'Grafana Cloud' docs/roadmap.md .claude/rules/infra.md`.
- Done when: The search passes and the user approved the issue text.

## Acceptance criteria
- **AC-1**: A `gateway → registry` trace in Grafana Cloud Tempo opens its logs in Loki (S-4).
- **AC-2**: The node, pod, Kafka, and Postgres metrics show on the dashboards, and the series count is below 8,000 (S-5).
- **AC-3**: Kafka pod logs show in Loki, and each service log line shows one time only (S-6).
- **AC-4**: A compose test proves that an email in a log line is redacted and the user ID stays (S-1).
- **AC-5**: When the collector stops for up to 15 minutes, `ClusterDataMissing` sends an email (S-7).
- **AC-6**: All 10 alert rules exist in Grafana Cloud, and the `alerting` chart is removed (BR-13, BR-17).

## Out of scope
- Plan B (`plans/040-cartogra-maps-itself/`, same branch): 8.9, Cartogra as its own tenant, the copy of self-telemetry spans to that tenant, and the removal of the running Halcyon workloads.
- Tenant spans in Grafana Cloud.
- A paid Grafana Cloud plan, and a change to sampling.
- A change to the local LGTM stack, except the redaction fragment.

## Notes
- Cartogra has no privacy page now. When one exists, it must list Grafana Labs as a processor of operational data.
- The free limits on 2026-12-02: 10k metric series, 50 GB of logs, 50 GB of traces, and 14 days of retention. Check them again in T6, because they can change.
- The memory figures come from `kubectl describe node` and `kubectl top node` on 2026-12-02.

## Changes during execution
- 2026-12-02: T1 and T8 have no `.sh` files. The S-1 check and the manual production steps are numbered commands in `docs/runbooks/deployment.md`. Reason: the user does not want script files for production work. The user runs each command.
- 2026-12-02: T7 is removed, and T6 has no `apply.sh`. The user applies the dashboards and alerts with the `curl` commands of the runbook. Reason: the user does not want a script or a CI job that writes to production. BR-15 and BR-16 changed to match.
- 2026-12-02: `common.app` gets an optional `serviceAccount.name`. The collector needs its ServiceAccount token for the kubelet scrape and `k8s_cluster` (T3). The other charts do not change: without the value, the token is not mounted.
- 2026-12-02: The log agent skips the Java service pods by the prefix of the pod name (`/var/log/pods/cartogra_gateway-*` and so on), not by the label `app`. Reason: `filelog` sees only the file path, and a label lookup needs API rights. The effect of BR-11 is the same.
- 2026-12-02: The `kubectl apply --dry-run=client` checks of T3 and T5 are a YAML parse of `cluster-setup.yaml`. Reason: the client dry run needs a cluster API, and the production kubeconfig is forbidden.
- 2026-12-02: `bootstrap-roles.sql` creates `cartogra_monitor` only when `monitor_password` is set. Reason: the init scripts of compose and of the chart do not pass it, and they must not fail.
- 2026-12-02: The service metrics (OTLP) also have an allowlist (`filter/service-allowlist`), for BR-10. `transform/k8s-labels` copies the k8s names into the data points, so that the dashboards can group by them.
- 2026-12-02: The Platform dashboard shows max and average latency, not p99 (user decision). Reason: the services export `http.server.requests` with no histogram buckets, and the Java services do not change in this plan.
- 2026-12-03: User IDs are not redacted (user decision). Reason: without them, the operator cannot trace an error to its user. A user ID is a random UUID; only the Cartogra database maps it to an email, which stays redacted. BR-4, S-1, AC-4, and user story 11 changed to match.
