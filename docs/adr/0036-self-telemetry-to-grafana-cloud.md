# ADR-0036 — Self-telemetry goes to Grafana Cloud; in-cluster alerting removed

**Date:** 2026-12-02
**Status:** Accepted
**Deciders:** Allan Weber
**Amends:** [ADR-0008](0008-lgtm-observability-stack.md) (production only), [ADR-0032](0032-production-on-single-node-k3s.md) (monitoring)

---

## Context

Production (cartogra.dev) is one k3s node with 7.5 GiB of memory. On 2026-12-02, the pods requested 5868 Mi and used 5185 Mi. ADR-0008 gives local dev a full LGTM stack. Production has no such stack, because it costs about 1 GiB:

- The collector sends traces and logs to `nop`.
- An in-cluster Prometheus and Alertmanager (the `alerting` chart) evaluate 8 rules and send email.

So, on production, nobody can see a trace or a log, and there are no dashboards. An in-cluster alert also dies with the node. ADR-0032 rejected in-cluster backup alerts for this reason, and used healthchecks.io.

Cartogra has two types of telemetry (`CONTEXT-MAP.md`, "Telemetry Terms"). **Self-telemetry** is operational data about Cartogra and its cluster. A **tenant span** is customer data. Only self-telemetry can go to an external monitoring service.

## Decision

1. **Self-telemetry goes to Grafana Cloud.** Use the Free plan in the EU region. Traces, metrics, and logs of the services, Kafka, Postgres, Valkey, k3s, and the node go there. Tenant spans never go there.
2. **The current collector is the agent.** It gets an OTLP export to Grafana Cloud, a kubelet cAdvisor scrape, the `k8s_cluster` receiver, and receivers for Postgres, Kafka, and Valkey. Its memory goes from 128 Mi to 320 Mi. The Grafana Cloud parts are a second config file. The Helm chart loads it only when `grafanaCloud.enabled` is true. Compose keeps the shared base file.
3. **One log agent runs as root.** The pod log files of k3s (`/var/log/pods`) are mode 0640 and the owner is root. A one-pod DaemonSet with the collector image reads these files for the pods that are not Java services. It runs in its own namespace `log-agent` with Pod Security `privileged`, because the `baseline` level of `cartogra` blocks `hostPath`. Only the operator installs it, with the admin kubeconfig. CI has no rights in that namespace. It has a read-only `hostPath` and a read-only root filesystem, and it drops all capabilities. It sends to the main collector. This is the only exception to the rule "NEVER `runAsUser: 0`" in `.claude/rules/infra.md`. The Java services continue to send their logs over OTLP, so their logs keep the trace IDs.
4. **The collector redacts before export.** It removes emails, API keys, and tokens from logs and span attributes. User IDs (random UUIDs), tenant IDs, and the names of tenant services and repositories stay, so that an error can be traced to its user and tenant. Grafana Labs becomes a processor of operational data.
5. **Sampling stays at 100%.** An alert fires at 80% of the free trace quota.
6. **Alerts move to Grafana Cloud.** The 8 rules, a no-data alert (no metrics from the cluster for 5 minutes), and the quota alert send email to `ALERT_EMAIL`. When the alerts work, the `alerting` chart is removed. The backup heartbeats stay on healthchecks.io.
7. **Dashboards and alert rules are files in the repo.** A CI job applies them to Grafana Cloud with the provisioning HTTP API.

## Consequences

### Positive

- Production has traces, logs, and metrics in one UI, with links between them.
- A dead node fires the no-data alert, because the alert runs outside the node.
- One collector config to upgrade. No Alloy, node-exporter, or kube-state-metrics.
- Each change to a dashboard or an alert rule has a review and a history.

### Negative / Trade-offs

- Net memory: +192 Mi (collector) + 64 Mi (log agent) − 160 Mi (alerting chart) = +96 Mi.
- One root pod on the node. It can read the logs of all pods. Its upgrades are manual, because CI cannot deploy it.
- Grafana Labs receives operational logs that contain the names of tenant services and repositories. The privacy text must list Grafana Labs as a processor.
- The Free plan keeps data for 14 days and has a limit of 10k metric series. Each new metric uses part of that limit.
- Cartogra depends on one more external account and its tokens.

### Neutral

- Local dev keeps the LGTM stack of ADR-0008. It uses no Grafana Cloud account.

## Alternatives Considered

| Option | Reason rejected |
|--------|----------------|
| Grafana `k8s-monitoring` Helm chart (Alloy, node-exporter, kube-state-metrics) | About 400–600 Mi of memory, and more components to upgrade. About 1.6 GiB of memory is free of requests. |
| Self-hosted LGTM on the node | About 1 GiB of memory, and the alerts still die with the node. |
| Keep Prometheus and Alertmanager next to Grafana Cloud | Two sets of rules to keep the same, and the in-cluster alerts still die with the node. |
| Main collector as root | The pod that receives OTLP from all services would run as root. |
| No pod-file logs | Kafka, Postgres, and traefik errors would not be visible. |
| Paid Grafana Cloud plan | No need yet. The Free limits are enough for the traffic now. |
| 10% trace sampling | Rare calls, for example a nightly job, can be lost. The volume is small now. |
| Send tenant spans too | Tenant spans are customer data. They stay in Cartogra. |

## References

- `CONTEXT-MAP.md`, "Telemetry Terms"
- `plans/039-grafana-cloud-monitoring/plan.md`
- ADR-0035: tenant spans enter through the gateway, not through the collector
