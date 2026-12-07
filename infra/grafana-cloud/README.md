# Grafana Cloud

The dashboards and the alert rules of Cartogra's own telemetry (ADR-0036, plan 039). These files are the source.
Do not edit the objects in the Grafana UI: the next apply replaces them.

| File | Content |
|---|---|
| `dashboards/platform.json` | Request rate, error rate, and max and average latency of each service (uid `cg-platform`) |
| `dashboards/cluster.json` | Node and container CPU and memory, restarts, and OOM kills (uid `cg-cluster`) |
| `dashboards/datastores.json` | Kafka consumer lag, Kafka topics with their consumers and status, Postgres connections and size, and Valkey memory (uid `cg-datastores`) |
| `alerts/rules.json` | The folder `cartogra` and 3 rule groups with 10 rules. Each rule has a fixed uid `cg-*` |
| `alerts/contact-point.json` | The email contact point `cg-email`. The apply step puts the address in |
| `alerts/policy.json` | The notification policy: all alerts go to `cartogra-email` |

The groups `guest-demo` and `capacity` have the same expressions, `for` durations, and severities as the rules of the
removed in-cluster `alerting` chart (plan 039, T10). The group `platform` adds `ClusterDataMissing` and `TraceQuotaHigh`.

There is no script and no CI job. To apply the files, do the steps of `docs/runbooks/deployment.md`, section 14.3.

To check the files locally, run:

```bash
for f in infra/grafana-cloud/*/*.json; do jq empty "$f" && echo "ok $f"; done
```

Before you add a query, find the stored name in Explore. Grafana Cloud adds a unit suffix to OTLP metric
names. For example, `kafka.consumer_group.lag_sum` has the unit `1`, so its name is
`kafka_consumer_group_lag_sum_ratio`.

Open points that the production check (plan 039, T9) must confirm:

- `TraceQuotaHigh` divides `grafanacloud_traces_instance_usage` by 50e9, so it supposes that the unit is bytes.
  Look at the metric in Explore, with the data source `grafanacloud-usage`.
- The latency panel shows the max and the average. The services export no histogram buckets, so there is no p99.
  If the conversion to Prometheus drops the max, only the average line has data.
