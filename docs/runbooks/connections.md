# Runbook: Connections

How to connect sources to Cartogra: Kubernetes clusters, SCM providers, webhooks, and traces from Grafana Beyla.

# Kubernetes clusters

Cartogra's "Add cluster" dialog (`Settings → Connections → Kubernetes`) accepts credentials
via two auth methods:

| Auth method | Fields | Best for |
|---|---|---|
| **Kubeconfig** | Paste/upload a kubeconfig YAML; active context is used | Local/dev clusters |
| **Service account** | API server URL, CA cert (PEM), service account token, skip-TLS-verify | Production clusters |

Cartogra only needs **read** access to `namespaces`, `services`, and `endpoints`
(list/watch/get) — it discovers and health-checks Services, it never writes to the cluster.

---

## Local (kind)

Assumes a `kind` cluster set up per `seed/install-kind-kubectl.md`.

### Option A — Kubeconfig (fastest for local)

```bash
kind get kubeconfig --name cartogra > /tmp/cartogra-kubeconfig.yaml
```

Paste the contents of `/tmp/cartogra-kubeconfig.yaml` into the dialog, or use **Upload file**.
The active context (`kind-cartogra`) is used automatically.

Discard the temp file after pasting:

```bash
rm /tmp/cartogra-kubeconfig.yaml
```

### Option B — Service account (to mirror prod behavior locally)

Create a scoped service account + token, same as prod (see below), then use:

- **API server URL**: `kubectl config view --minify -o jsonpath='{.clusters[0].cluster.server}'`
- **CA certificate**: extract from kubeconfig (see prod steps) — or check **Skip TLS verify** for kind, since its CA is self-signed and short-lived per cluster recreate
- **Service account token**: from `kubectl -n cartogra-system create token cartogra-reader --duration=87600h`

---

## Production

Never paste a personal/admin kubeconfig or a long-lived `cluster-admin` token into Cartogra.
Create a dedicated, least-privilege service account instead.

### 1. Create the namespace, service account, and RBAC

```bash
kubectl create namespace cartogra-system

kubectl apply -f - <<EOF
apiVersion: v1
kind: ServiceAccount
metadata:
  name: cartogra-reader
  namespace: cartogra-system
---
apiVersion: rbac.authorization.k8s.io/v1
kind: ClusterRole
metadata:
  name: cartogra-reader
rules:
  - apiGroups: [""]
    resources: ["namespaces", "services", "endpoints"]
    verbs: ["get", "list", "watch"]
  - apiGroups: [""]
    resources: ["pods"]
    verbs: ["get", "list", "watch"]
  - apiGroups: ["apps"]
    resources: ["deployments"]
    verbs: ["get", "list", "watch"]
---
apiVersion: rbac.authorization.k8s.io/v1
kind: ClusterRoleBinding
metadata:
  name: cartogra-reader
roleRef:
  apiGroup: rbac.authorization.k8s.io
  kind: ClusterRole
  name: cartogra-reader
subjects:
  - kind: ServiceAccount
    name: cartogra-reader
    namespace: cartogra-system
EOF
```

### 2. Mint a token

Kubernetes 1.24+ no longer auto-generates long-lived Secret tokens for service accounts.
Request a bound token explicitly. Cartogra's ingestion worker refreshes on `ClusterStatus`
reconnect, but tokens still expire — use a long duration and rotate on a schedule:

```bash
kubectl -n cartogra-system create token cartogra-reader --duration=87600h   # ~10 years
```

Copy the printed JWT — this is the **Service account token** field. It is shown once.

### 3. Get the API server URL and CA certificate

```bash
kubectl config view --minify --raw -o jsonpath='{.clusters[0].cluster.server}'
echo

kubectl config view --minify --raw -o jsonpath='{.clusters[0].cluster.certificate-authority-data}' \
  | base64 -d
```

- **API server URL** → output of the first command (e.g. `https://<eks-endpoint>:443`)
- **CA certificate (PEM)** → output of the second command, including
  `-----BEGIN CERTIFICATE-----` / `-----END CERTIFICATE-----`

Leave **Skip TLS verify** off in production — the CA cert above is sufficient for the client
to trust the API server.

For managed clusters, the values are also retrievable without `kubectl config`:

```bash
# EKS
aws eks describe-cluster --name cartogra-prod --region us-east-1 \
  --query 'cluster.{endpoint:endpoint,ca:certificateAuthority.data}'

# GKE
gcloud container clusters describe cartogra-prod --region us-east1 \
  --format='value(endpoint,masterAuth.clusterCaCertificate)'

# AKS
az aks show -g cartogra-rg -n cartogra-prod \
  --query 'fqdn'
az aks show -g cartogra-rg -n cartogra-prod \
  --query 'agentPoolProfiles[0]' # CA is easiest to pull via `az aks get-credentials` + kubeconfig steps above
```

The `certificateAuthority.data` / `clusterCaCertificate` values are base64-encoded — decode
with `| base64 -d` before pasting into the CA certificate field.

### 4. Fill in the dialog

1. **Add cluster** → **Auth method** → `Service account`
2. **API server URL** → from step 3
3. **CA certificate (PEM)** → from step 3
4. **Service account token** → from step 2
5. **Skip TLS verify** → off
6. Save — Cartogra transitions the cluster to `CONNECTING`, then `CONNECTED` once the
   worker successfully lists namespaces

### 5. Rotate the token

Bound tokens expire at the configured `--duration`. Before expiry, mint a new token
(step 2) and update the cluster via **Edit cluster** → paste the new token. The API server
URL and CA cert fields can be left blank on edit to keep existing values.

### 6. Label namespaces for discovery

Cartogra only discovers namespaces bearing the tenant label:

```bash
kubectl label namespace <target-namespace> cartogra.io/tenant-id=<your-tenant-uuid>
```

Without this label, `cartogra-reader` can technically list the namespace but Cartogra will
not ingest Services from it.

The UUID must be the tenant that registered the cluster. Services are always written to the
cluster owner's tenant; a namespace labelled with any other UUID is skipped and logged as a warning.

---

## In-cluster (Cartogra watching the cluster it runs on)

The production case (cartogra.dev): Cartogra watches its own namespace `cartogra` in the k3s cluster that it runs on. Same least-privilege
account as Production, with two differences:

- **API server URL** is the in-cluster address `https://kubernetes.default.svc`, reachable from the ingestion pod
  without leaving the cluster. Do not use the public `:6443` address.
- **Token** comes from a long-lived `kubernetes.io/service-account-token` Secret instead of `kubectl create token`,
  so it survives restarts and can be rotated by deleting the Secret.

`infra/k8s/cluster-setup.yaml` creates all of it: the ServiceAccount `cartogra-reader` in `cartogra`, a ClusterRole
with get/list/watch on `namespaces`, `services`, and `endpoints`, its binding, and the token Secret
`cartogra-reader-token`. The k8s watch discovers only a namespace with the label `cartogra.io/tenant-id=<tenant id>`.
Register the cluster through the API as source `MANUAL` (API URL + CA + token, no kubeconfig):

```bash
TOKEN=$(kubectl -n cartogra get secret cartogra-reader-token -o jsonpath='{.data.token}' | base64 -d)
CA=$(kubectl -n cartogra get secret cartogra-reader-token -o jsonpath='{.data.ca\.crt}' | base64 -d)
curl -s -X POST https://cartogra.dev/api/v1/ingestion/k8s/clusters -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H 'Content-Type: application/json' \
  -d "$(jq -n --arg t "$TOKEN" --arg ca "$CA" '{name:"production",source:"MANUAL",apiServerUrl:"https://kubernetes.default.svc",caCertPem:$ca,saToken:$t,skipTlsVerify:false}')"
```

Never point Cartogra at the ingestion pod's own ServiceAccount: in a multi-tenant install any tenant could then
register it and read the host cluster.

Rotate: `kubectl -n cartogra delete secret cartogra-reader-token`, apply `infra/k8s/cluster-setup.yaml` again,
then update the cluster's token in Settings → Connections (or delete and re-register).

---

## Revoking access

```bash
kubectl delete clusterrolebinding cartogra-reader
kubectl delete clusterrole cartogra-reader
kubectl delete serviceaccount cartogra-reader -n cartogra-system
```

Removing the binding/role immediately invalidates the token's permissions even though the
JWT itself remains valid until its `exp` claim.

---

# SCM

## SCM providers

SCM provider credentials are stored in the `ingestion.scm_connections` table as JSONB (`config` column). They are **never** stored in environment variables on the ingestion service. SCM connection management lives in the **ingestion** service (gateway route `/api/v1/ingestion/scm-connections`), not registry.

### GitHub — Personal Access Token

1. Create a PAT at **GitHub → Settings → Developer settings → Personal access tokens** with scopes: `repo` (read), `read:org`. A fine-grained token is also accepted. It needs read access to the contents and the metadata of the repositories.

The sync lists the repositories that the token can read (`GET /user/repos`), public and private, and keeps only those whose owner is `org`. The value of `org` can be an organization or a personal account.

The token does not limit the list. A fine-grained token can always read all public repositories, also when it has access to selected repositories only. To sync only some repositories, set the optional config key `repositories` to a list of names, for example `["cartogra"]`. The Repositories field of the GitHub connection sets this key. If the list is empty, the sync reads all the repositories of the owner.
2. Insert a connection record via the Ingestion API (gateway-authenticated):

```http
POST /api/v1/ingestion/scm-connections
Authorization: Bearer <token>
X-Tenant-Id: <tenantId>
Content-Type: application/json

{
  "provider": "github",
  "config": "{\"token\":\"<PAT value>\",\"org\":\"your-github-org\"}",
  "syncScheduler": true,
  "pollIntervalMinutes": 15,
  "webhookEnabled": true
}
```

**Security:** Ingestion encrypts the token with AES-GCM using `CLUSTER_CREDENTIALS_KEY` before storing it, and never logs it.

### Azure DevOps — Personal Access Token

1. Create a PAT at **Azure DevOps → User Settings → Personal Access Tokens** with scopes: `Code (Read)`, `Graph (Read)`.
2. Insert a connection record:

```http
POST /api/v1/ingestion/scm-connections
Authorization: Bearer <token>
X-Tenant-Id: <tenantId>
Content-Type: application/json

{
  "provider": "azuredevops",
  "config": "{\"pat\":\"<PAT value>\",\"organization\":\"your-ado-org\"}"
}
```

### Triggering a manual sync (smoke test)

```bash
curl -s -X POST https://cartogra.dev/api/v1/ingestion/scm-connections/<connectionId>/sync -H "Authorization: Bearer $TOKEN" | jq .
```

Monitor the `sync_jobs` table to observe the PENDING → RUNNING → COMPLETED transition:

```sql
SELECT id, status, repositories_synced, error_message, updated_at
FROM ingestion.sync_jobs
ORDER BY created_at DESC
LIMIT 5;
```

The completed sync writes its outcome back onto the connection (`last_sync_status`, `last_sync_at`):

```sql
SELECT id, provider, last_sync_status, last_sync_at, next_sync_at
FROM ingestion.scm_connections
ORDER BY updated_at DESC
LIMIT 5;
```

## Scheduled sync

When `scm_connections.sync_scheduler = true`, the ingestion `SyncScheduler` polls for due connections and publishes a `sync.command` for each.

- **Cadence:** the scheduler tick runs every `INGESTION_SYNC_POLL_INTERVAL` (ISO-8601 duration, default `PT15M`). Per-connection cadence is `poll_interval_minutes`, tracked via `next_sync_at`.
- **Multi-instance safety:** each connection is published inside a `REQUIRES_NEW` transaction guarded by a PostgreSQL transaction-scoped advisory lock (`pg_try_advisory_xact_lock`). With N ingestion replicas, only the replica that wins the lock publishes — no duplicate commands.
- **Delivery semantics:** at-least-once. `next_sync_at` is advanced outside the lock transaction, so a crash between publish and timestamp-advance results in a retry on the next tick (deduplicated downstream by the RUNNING-job guard in `SyncExecutionService`).

Inspect due connections:

```sql
SELECT id, provider, poll_interval_minutes, next_sync_at
FROM ingestion.scm_connections
WHERE sync_scheduler = true AND deleted_at IS NULL
  AND (next_sync_at IS NULL OR next_sync_at <= now());
```

To pause scheduling for a connection: `PUT /api/v1/ingestion/scm-connections/{id}` with `{"syncScheduler": false}` (clears `next_sync_at`).

## Webhooks

Real-time sync is driven by SCM webhooks. The gateway exposes the receiver publicly at `/api/v1/ingestion/webhooks/{providerType}/{connectionId}` (no JWT). Per-provider authentication is verified against the secret stored in `ingestion.scm_webhooks.webhook_secret`.

**Register a webhook secret** (one row per connection in `scm_webhooks`) and set `scm_connections.webhook_enabled = true`.

### GitHub

1. Repo/org **Settings → Webhooks → Add webhook**.
2. **Payload URL:** `https://<gateway-host>/api/v1/ingestion/webhooks/github/<connectionId>`
3. **Content type:** `application/json`
4. **Secret:** the value stored in `scm_webhooks.webhook_secret`. Ingestion verifies `X-Hub-Signature-256` (HMAC-SHA256 over the raw body).
5. **Events:** at least `push`. (`ping` is accepted with `202` but does not trigger a sync.)

### Azure DevOps

1. **Project Settings → Service hooks → Create subscription → Web Hooks**.
2. **Trigger:** *Code pushed* (`git.push`).
3. **URL:** `https://<gateway-host>/api/v1/ingestion/webhooks/azuredevops/<connectionId>`
4. **Basic auth:** set username/password; store the same `user:password` string in `scm_webhooks.webhook_secret`. Ingestion verifies the `Authorization: Basic` header.

### Responses

| Outcome | Status |
|---------|--------|
| Valid signature, actionable event | `202` + `sync.command` published |
| Valid signature, non-actionable (e.g. GitHub `ping`) | `202`, no publish |
| Invalid signature / Basic auth | `401` (`WEBHOOK_SIGNATURE_INVALID`) |
| No webhook registration / unknown provider | `404` (`WEBHOOK_CONNECTION_NOT_FOUND`) |

Webhook responses are **not** wrapped in the standard response envelope.

# Traces without code changes (Grafana Beyla)

Grafana Beyla makes OTLP spans from the network calls of your pods with eBPF. You do not change the code of your services. Cartogra makes observed edges from these spans, as it does for spans from an OTel SDK.

## What Cartogra reads

Cartogra makes an observed edge from these spans (ADR-0029, plan 041):

| Edge | Span kind | Attributes |
|---|---|---|
| `http` / `grpc` | CLIENT | `server.address`, or `peer.service` |
| `db` | CLIENT | `db.system`, then `peer.service`, `server.address`, or `db.namespace` |
| `kafka` to the broker | PRODUCER or CONSUMER | `messaging.system = kafka`, `server.address` |
| `topic` producer to consumer | PRODUCER and CONSUMER | `messaging.system = kafka`, `messaging.destination.name` |

The name of the service that sends the span is `service.name`. It must be the name of a service in the catalog.

A host in `server.address` matches a catalog service by its full name first. If no service matches, it matches by its first DNS label. Example: `postgres.shop.svc.cluster.local` matches the service `postgres`. An IP address never matches by a label.

The label rule has a limit. Example: a Kafka client that connects to `kafka-0.kafka-headless.shop.svc.cluster.local` gives the label `kafka-0`, and `kafka-0` does not match the service `kafka`. If this occurs, set `peer.service`, or add a catalog service with that name.

## Before you start

- Beyla runs as a privileged DaemonSet, in the host PID namespace. Make sure that the security policy of your cluster allows this.
- Create an API key with the scope `spans:write` in Settings → Connections → OpenTelemetry. Cartogra shows the key one time only.
- Each span goes to the Intake Limit of your plan. Beyla traces each call, so a busy cluster can use the limit quickly.

## Install

1. Create the namespace.

   ```bash
   kubectl create namespace beyla
   ```

2. Put the API key in a Secret. Replace `<SPANS_WRITE_KEY>` with your key.

   ```bash
   kubectl -n beyla create secret generic cartogra-otlp \
     --from-literal=otlp-headers='X-Cartogra-Api-Key=<SPANS_WRITE_KEY>'
   ```

3. Write the values file. Replace `shop` with the namespaces of your services. Replace `https://cartogra.dev` with the URL of your Cartogra.

   ```bash
   cat > beyla-values.yaml <<'VALUES'
   env:
     OTEL_EXPORTER_OTLP_TRACES_ENDPOINT: https://cartogra.dev/api/otlp/v1/traces
   envValueFrom:
     OTEL_EXPORTER_OTLP_HEADERS:
       secretKeyRef:
         name: cartogra-otlp
         key: otlp-headers
   config:
     data:
       discovery:
         instrument:
           - k8s_namespace: shop
   VALUES
   ```

   The traces endpoint sends only the traces to Cartogra. The intake of Cartogra does not accept metrics.

4. Add the Helm repository of Grafana.

   ```bash
   helm repo add grafana https://grafana.github.io/helm-charts
   helm repo update
   ```

5. Install Beyla.

   ```bash
   helm upgrade --install beyla grafana/beyla --namespace beyla -f beyla-values.yaml
   ```

6. Make sure that each Beyla pod is `Running`.

   ```bash
   kubectl -n beyla get pods
   ```

## Check the edges

1. Wait 5 minutes.
2. Open Settings → Connections → OpenTelemetry. The status must show a last span.
3. If the status shows unknown service names, compare them with the names in the catalog. `service.name` and `server.address` must match a catalog service.
4. Open the graph. The observed edges show the calls from your pods.

If a `db` or a `kafka` edge does not show, make sure that the spans of Beyla have the attributes in the table above. The attributes can change with the version of Beyla.
