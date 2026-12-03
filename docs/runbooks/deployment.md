# Runbook: Deployment

The only running environment is **production** (cartogra.dev): one Hetzner ARM VM with single-node k3s
([ADR-0032](../adr/0032-production-on-single-node-k3s.md)). This runbook builds it from nothing and doubles as the
rebuild procedure (section 11). Charts: `infra/helm/cartogra` (the product) and `infra/helm/acme` (Acme Fintech,
the simulated customer that production shows to guests).

```
push to main ─▶ images.yml: ghcr.io/<owner>/cartogra-<image>:<sha> (amd64 + arm64)
images done  ─▶ deploy.yml: helm upgrade cartogra + acme at <sha> ─▶ acme bootstrap Job
               (automatic for main, waits for the `production` reviewer; manual dispatch with a sha for rollbacks)
```

| Piece | Where |
|---|---|
| VM | Hetzner CAX21 (4 vCPU ARM, 8GB), Ubuntu 24.04. Resize to CAX31 only on measured memory pressure. |
| Ingress / TLS | Traefik (bundled with k3s) + cert-manager Let's Encrypt, host `cartogra.dev` |
| Secrets | Sealed Secrets; encrypted `SealedSecret`s committed under `infra/k8s/sealed/` |
| Namespaces | `cartogra` (product), `acme-system` (Acme release: reader ServiceAccount, bootstrap Job), `acme-fintech` (21 fake services, tenant-labelled), `ci-deploy` (CI identity) |
| CI access | `deployer` ServiceAccount (`infra/k8s/cluster-setup.yaml`), admin of the three app namespaces only |
| Alerts | Grafana Cloud (ADR-0036), email to `ALERT_EMAIL`: guest abuse, node/container capacity, no data from the cluster, trace quota. See section 14 |
| Backups | `postgres-backup` CronJob, nightly `pg_dump -Fc` to Hetzner Object Storage |

**What has been run.** Sections 1–8 on the real host (first build 2026-11-10, through the wizard below), including
Let's Encrypt, GHCR, `deploy.yml`, the S3 backup and alert email delivery. On a local cluster only: the database
restore (section 10), restoring the Sealed Secrets key, and the CI identity's denials. **Never run on the host:**
rollback (section 9), restore (section 10) and rebuild (section 11).

**No wizard.** Do sections 1–8 by hand, in order. The script `infra/k8s/production-host-wizard.sh` was removed on
2026-12-02. Its last version is in commit `315881d`.

## 1. Before you start

### Tools

`hcloud`, `kubectl`, `helm` >= 3.14, [`kubeseal`](https://github.com/bitnami/sealed-secrets#kubeseal), `gh`, `aws`,
`git`, `jq`, `openssl`, `dig`, Node >= 24 + pnpm. `kubeseal` ships as a release tarball (pick your OS and arch):

```bash
V=0.41.2   # same as the controller: sealed-secrets chart 2.22.0 ships 0.41.2
curl -fsSLO https://github.com/bitnami-labs/sealed-secrets/releases/download/v$V/kubeseal-$V-linux-amd64.tar.gz
tar -xzf kubeseal-$V-linux-amd64.tar.gz kubeseal && sudo install -m 755 kubeseal /usr/local/bin/kubeseal
```

### Code on `main`

`images.yml` and `deploy.yml` must exist on the default branch to be dispatchable. Both can then run on any branch
with `--ref <branch>`: images are tagged with that commit's SHA and `deploy.yml` installs the charts from it. The first
build ran from the unmerged phase branch this way; after the merge, use `main`.

```bash
gh workflow list --repo allanweber/cartogra | grep -E 'Images|Deploy'   # both listed
```

### Accounts and values

Do these first; section 4 seals the results. Keep every value in your password manager.

**Hetzner Cloud.** Console → your project → Security → API tokens → generate a read/write token, then:

```bash
hcloud context create cartogra
hcloud ssh-key create --name cartogra-production --public-key-from-file ~/.ssh/id_ed25519.pub
```

**Hetzner Object Storage.** Console → Security → S3 credentials → generate; note the access and secret keys. Then
create the bucket with object lock (you can set it only at creation), a 30-day compliance retention, and lifecycle
rules: `postgres/daily/` 30 days, `postgres/monthly/` 365 days. Bucket names are global: if this one is taken, change
`backup.s3.bucket` in `values-production.yaml` and section 10.

```bash
export AWS_ACCESS_KEY_ID=<access key> AWS_SECRET_ACCESS_KEY=<secret key> AWS_DEFAULT_REGION=fsn1
S3=https://fsn1.your-objectstorage.com B=cartogra-production-backups
aws s3api create-bucket --bucket $B --object-lock-enabled-for-bucket --endpoint-url $S3
aws s3api put-object-lock-configuration --bucket $B --endpoint-url $S3 \
  --object-lock-configuration '{"ObjectLockEnabled":"Enabled","Rule":{"DefaultRetention":{"Mode":"COMPLIANCE","Days":30}}}'
aws s3api put-bucket-lifecycle-configuration --bucket $B --endpoint-url $S3 --lifecycle-configuration '{"Rules":[
  {"ID":"daily","Status":"Enabled","Filter":{"Prefix":"postgres/daily/"},"Expiration":{"Days":30},"NoncurrentVersionExpiration":{"NoncurrentDays":1}},
  {"ID":"monthly","Status":"Enabled","Filter":{"Prefix":"postgres/monthly/"},"Expiration":{"Days":365},"NoncurrentVersionExpiration":{"NoncurrentDays":1}},
  {"ID":"delete-markers","Status":"Enabled","Filter":{"Prefix":"postgres/"},"Expiration":{"ExpiredObjectDeleteMarker":true}}]}'
```

Check the lock: a delete of a version (`aws s3api delete-object --version-id <id>`, ID from `head-object`) must fail with
`forbidden by object lock`. A delete without `--version-id` only adds a delete marker; remove the marker by its version
ID to restore the file.

**Resend.** [resend.com/domains](https://resend.com/domains) → add `cartogra.dev`, create the DNS records it lists in
the domain's DNS zone (Cloudflare for `cartogra.dev`), wait for **Verified**. Then API Keys → create one with **Sending access**, limited to that domain. This is
`RESEND_API_KEY`. The gateway sends its email from `noreply@cartogra.dev`.

**GitHub mirror.** Production scans a public GitHub copy of Acme's 21 repos (the seed keeps Azure DevOps for local
runs).

1. Create a public organization at [github.com/organizations/new](https://github.com/organizations/new).
2. Push the repos:

   ```bash
   gh auth login && gh auth setup-git
   cd seed/acme-fintech && pnpm install
   ACME_GITHUB_ORG=<org> pnpm acme repos --provider github
   cd ../..
   ```

3. Create a [fine-grained token](https://github.com/settings/personal-access-tokens/new): resource owner = that
   org, repository access **Public repositories (read-only)**, no other permissions. This is `ACME_GITHUB_TOKEN`.
   Never reuse a personal token here: the guest tenant is publicly readable.

The Acme tenant holds only fabricated data (ADR-0019 §9): the bootstrap admin is `admin@acme-fintech.invalid`
(reserved TLD, no mail delivered; recover a lost password by re-sealing `BOOTSTRAP_ADMIN_PASSWORD` and resetting the
hash in the database), and nobody is invited into the tenant.

## 2. VM and k3s

```bash
hcloud firewall create --name cartogra-production
hcloud firewall add-rule cartogra-production --direction in --protocol tcp --port 22   --source-ips <your-ip>/32
hcloud firewall add-rule cartogra-production --direction in --protocol tcp --port 80   --source-ips 0.0.0.0/0 --source-ips ::/0
hcloud firewall add-rule cartogra-production --direction in --protocol tcp --port 443  --source-ips 0.0.0.0/0 --source-ips ::/0
hcloud firewall add-rule cartogra-production --direction in --protocol tcp --port 6443 --source-ips 0.0.0.0/0 --source-ips ::/0
hcloud server create --name cartogra-production --type cax21 --image ubuntu-24.04 --location fsn1 \
  --ssh-key cartogra-production --firewall cartogra-production
IP=$(hcloud server ip cartogra-production); echo "$IP"
```

CAX (ARM) is often out of stock ("Limited availability" in the console). Try `nbg1` and `hel1` too, or let the wizard
retry every 5 minutes. Don't fall back to Regular Performance (CPX) without a decision: it costs about 3× as much.
The images are multi-arch, so an x86 type works if one is ever chosen.

6443 is open to the world because GitHub-hosted runners have no fixed IPs; the API server still requires
credentials. Close it (self-hosted runner or a tunnel) if that ever matters.

At your DNS provider, point the `cartogra.dev` A record at `$IP`. On Cloudflare (registrar and DNS for
`cartogra.dev`): DNS → Records → A, name `@`, **Proxy status: DNS only** (grey cloud). Proxied, the name resolves to
Cloudflare's IPs, the check below never passes, and port 6443 can't go through the proxy. Let's Encrypt needs it, so wait until this prints
the IP:

```bash
dig +short cartogra.dev
```

Install k3s and fetch the admin kubeconfig. It stays on your machine, never in CI:

```bash
ssh -o StrictHostKeyChecking=accept-new root@$IP \
  "curl -sfL https://get.k3s.io | INSTALL_K3S_EXEC='--tls-san $IP --tls-san cartogra.dev' sh -"
mkdir -p ~/.kube
scp root@$IP:/etc/rancher/k3s/k3s.yaml ~/.kube/cartogra-production
sed -i "s/127.0.0.1/$IP/" ~/.kube/cartogra-production && chmod 600 ~/.kube/cartogra-production
export KUBECONFIG=~/.kube/cartogra-production
kubectl get nodes   # Ready
```

k3s ships Traefik (ingress class `traefik`) and the `local-path` storage class the StatefulSets use. It also enforces
NetworkPolicy (kube-router), which keeps the backends' trusted tenant headers away from arbitrary pods (allow lists in
the chart README's Exposure section).
Don't install it with `--disable-network-policy`, and don't swap in a CNI that doesn't enforce NetworkPolicy: the
policies would be ignored without any error.

**Resize.** Resize to CAX31 only when an alert asks for it: `NodeMemoryHigh` (> 85% for 15 minutes), `NodeCpuHigh`
(> 80% of all cores for 30 minutes), or repeated `ContainerRestarted` with `OOMKilled` in `kubectl describe pod` and no room left to raise limits. A Hetzner resize
needs the server powered off, so expect a few minutes of downtime. Keep the disk size, so you can resize back down.

```bash
hcloud server shutdown cartogra-production
hcloud server change-type --keep-disk cartogra-production cax31
hcloud server poweron cartogra-production
```

## 3. Cluster add-ons

Namespaces and the CI identity. Pod Security `baseline` is enforced on the app namespaces, so nothing there can run
privileged or mount the host:

```bash
kubectl apply -f infra/k8s/cluster-setup.yaml
```

**Rebuilding only:** restore the Sealed Secrets key now, *before* installing the controller, so it adopts the key
instead of generating a new one:

```bash
kubectl apply -f sealed-secrets-key.yaml
```

Add-ons:

```bash
helm repo add jetstack https://charts.jetstack.io
helm repo add sealed-secrets https://bitnami.github.io/sealed-secrets
helm repo update
helm upgrade --install cert-manager jetstack/cert-manager --version v1.21.3 -n cert-manager --create-namespace \
  --set crds.enabled=true --wait --timeout 5m
helm upgrade --install sealed-secrets sealed-secrets/sealed-secrets --version 2.22.0 -n kube-system \
  --set fullnameOverride=sealed-secrets-controller --wait --timeout 5m
```

ClusterIssuer (put your own email in):

```bash
kubectl apply -f - <<'YAML'
apiVersion: cert-manager.io/v1
kind: ClusterIssuer
metadata:
  name: letsencrypt-prod
spec:
  acme:
    server: https://acme-v02.api.letsencrypt.org/directory
    email: <you>@<domain>
    privateKeySecretRef:
      name: letsencrypt-prod
    solvers:
      - http01:
          ingress:
            ingressClassName: traefik
YAML
```

**First build only:** back up the Sealed Secrets private key, put it in your password manager and delete the file.
It decrypts every committed `SealedSecret`; never commit it, and never paste it into a chat, ticket or log. If it leaks
before section 4, replacing it is free: delete it and restart the controller, which generates a new one, then back that
up. After section 4, every secret would have to be resealed and rotated.

```bash
kubectl -n kube-system delete secret -l sealedsecrets.bitnami.com/sealed-secrets-key
kubectl -n kube-system rollout restart deploy/sealed-secrets-controller
```

Backup:

```bash
kubectl -n kube-system get secret -l sealedsecrets.bitnami.com/sealed-secrets-key -o yaml > sealed-secrets-key.yaml
```

## 4. Secrets

The charts create no Secrets; each is mounted as files. `kubeseal` encrypts them for this cluster's controller, and
only the encrypted files are committed.

| Namespace | Secret | Keys |
|---|---|---|
| `cartogra` | `gateway-secrets` | `DB_USERNAME` `DB_PASSWORD` `FLYWAY_USERNAME` `FLYWAY_PASSWORD` `JWT_SECRET` `INTERNAL_TOKEN_KEY` `RESEND_API_KEY` `GOOGLE_CLIENT_SECRET` `GITHUB_CLIENT_SECRET` `BOOTSTRAP_ADMIN_PASSWORD` |
| `cartogra` | `registry-secrets`, `topology-secrets`, `contract-secrets` | `DB_USERNAME` `DB_PASSWORD` `FLYWAY_USERNAME` `FLYWAY_PASSWORD` `INTERNAL_TOKEN_KEY` |
| `cartogra` | `ingestion-secrets` | `DB_USERNAME` `DB_PASSWORD` `FLYWAY_USERNAME` `FLYWAY_PASSWORD` `INTERNAL_TOKEN_KEY` `CLUSTER_CREDENTIALS_KEY` |
| `cartogra` | `postgres-secrets` | `DB_USERNAME` `DB_PASSWORD` (superuser) `CARTOGRA_OWNER_PASSWORD` `CARTOGRA_APP_PASSWORD` |
| `cartogra` | `backup-secrets` | `S3_ACCESS_KEY` `S3_SECRET_KEY` |
| `acme-system` | `acme-bootstrap` | `ACME_PASSWORD` (= `BOOTSTRAP_ADMIN_PASSWORD`), `ACME_GITHUB_TOKEN` |
| `acme-fintech` | `acme-otlp` (optional, after the first deploy, see section 13) | `ACME_OTLP_API_KEY` (a `spans:write` key of the Acme tenant) |

Generate the values. Save all of them in your password manager; only the ciphertext is recoverable from git.
`CLUSTER_CREDENTIALS_KEY` must stay the same for as long as the database lives, because it decrypts stored credentials.
`INTERNAL_TOKEN_KEY` must have the same value in the five service Secrets, because it signs and verifies the internal
tokens between the gateway and the services.

```bash
DB_PASSWORD=$(openssl rand -hex 24)
OWNER_DB_PASSWORD=$(openssl rand -hex 24)
APP_DB_PASSWORD=$(openssl rand -hex 24)
JWT_SECRET=$(openssl rand -base64 48)
INTERNAL_TOKEN_KEY=$(openssl rand -base64 48)
ADMIN_PASSWORD=$(openssl rand -hex 16)
CLUSTER_CREDENTIALS_KEY=$(openssl rand -base64 32)
read -rsp 'RESEND_API_KEY: ' RESEND_API_KEY; echo
read -rsp 'ACME_GITHUB_TOKEN: ' ACME_GITHUB_TOKEN; echo
read -rsp 'S3_ACCESS_KEY: ' S3_ACCESS_KEY; echo
read -rsp 'S3_SECRET_KEY: ' S3_SECRET_KEY; echo
```

Seal and apply. OAuth login is off in production, so its two secrets only need a placeholder:

```bash
mkdir -p infra/k8s/sealed
seal() {
  ns=$1; name=$2; shift 2
  kubectl -n "$ns" create secret generic "$name" --dry-run=client -o yaml "$@" \
    | kubeseal --format yaml > "infra/k8s/sealed/$name.yaml"
}
DB=(--from-literal=DB_USERNAME=cartogra_app --from-literal=DB_PASSWORD="$APP_DB_PASSWORD"
    --from-literal=FLYWAY_USERNAME=cartogra_owner --from-literal=FLYWAY_PASSWORD="$OWNER_DB_PASSWORD")
ITK=(--from-literal=INTERNAL_TOKEN_KEY="$INTERNAL_TOKEN_KEY")
seal cartogra gateway-secrets "${DB[@]}" "${ITK[@]}" \
  --from-literal=JWT_SECRET="$JWT_SECRET" \
  --from-literal=RESEND_API_KEY="$RESEND_API_KEY" \
  --from-literal=GOOGLE_CLIENT_SECRET=unset \
  --from-literal=GITHUB_CLIENT_SECRET=unset \
  --from-literal=BOOTSTRAP_ADMIN_PASSWORD="$ADMIN_PASSWORD"
seal cartogra registry-secrets "${DB[@]}" "${ITK[@]}"
seal cartogra topology-secrets "${DB[@]}" "${ITK[@]}"
seal cartogra contract-secrets "${DB[@]}" "${ITK[@]}"
seal cartogra postgres-secrets --from-literal=DB_USERNAME=cartogra --from-literal=DB_PASSWORD="$DB_PASSWORD" \
  --from-literal=CARTOGRA_OWNER_PASSWORD="$OWNER_DB_PASSWORD" --from-literal=CARTOGRA_APP_PASSWORD="$APP_DB_PASSWORD"
seal cartogra ingestion-secrets "${DB[@]}" "${ITK[@]}" --from-literal=CLUSTER_CREDENTIALS_KEY="$CLUSTER_CREDENTIALS_KEY"
seal cartogra backup-secrets --from-literal=S3_ACCESS_KEY="$S3_ACCESS_KEY" --from-literal=S3_SECRET_KEY="$S3_SECRET_KEY"
seal acme-system acme-bootstrap --from-literal=ACME_PASSWORD="$ADMIN_PASSWORD" --from-literal=ACME_GITHUB_TOKEN="$ACME_GITHUB_TOKEN"

kubectl apply -f infra/k8s/sealed/
kubectl -n cartogra get secrets      # 7 secrets, created by the controller
kubectl -n acme-system get secrets   # acme-bootstrap
```

Commit the encrypted files. On an open phase branch (the first build), commit them there. Otherwise `main` is
protected, so through a PR:

```bash
git switch -c chore/production-sealed-secrets
git add infra/k8s/sealed/ && git commit -m "chore(infra): sealed secrets for the production host"
git push -u origin HEAD && gh pr create --fill && gh pr merge --squash --auto
```

Rotating one value: seal it into the existing file, commit, apply, restart what reads it.

```bash
printf '%s' '<new value>' | kubectl -n cartogra create secret generic gateway-secrets --dry-run=client -o yaml \
    --from-file=JWT_SECRET=/dev/stdin \
  | kubeseal --format yaml --merge-into infra/k8s/sealed/gateway-secrets.yaml
kubectl apply -f infra/k8s/sealed/gateway-secrets.yaml
kubectl -n cartogra rollout restart deploy/gateway
```

`INTERNAL_TOKEN_KEY` is in five Secrets. Merge the same new value into each of them, apply all five, then restart
the five services together. Until all five run with the new key, calls between them get 401.

```bash
key=$(openssl rand -base64 48)
for s in gateway registry topology contract ingestion; do
  printf '%s' "$key" | kubectl -n cartogra create secret generic "$s-secrets" --dry-run=client -o yaml \
      --from-file=INTERNAL_TOKEN_KEY=/dev/stdin \
    | kubeseal --format yaml --merge-into "infra/k8s/sealed/$s-secrets.yaml"
  kubectl apply -f "infra/k8s/sealed/$s-secrets.yaml"
done
kubectl -n cartogra rollout restart deploy/gateway deploy/registry deploy/topology deploy/contract deploy/ingestion
```

`BOOTSTRAP_ADMIN_PASSWORD` is only used when the admin is first
created; rotate it in the UI as well.

## 5. Images

`images.yml` pushes all six images on every push to `main`, tagged with the commit SHA. Find the latest:

```bash
SHA=$(gh run list --repo allanweber/cartogra --workflow images.yml --branch main --status success --limit 1 \
  --json headSha --jq '.[0].headSha'); echo "$SHA"
```

k3s pulls without credentials, so the packages must be public. Packages only appear after the first push, and
visibility can only be changed in the UI: for each of `gateway`, `registry`, `topology`, `ingestion`, `frontend` and
`acme`, open `https://github.com/users/allanweber/packages/container/cartogra-<image>/settings` → **Change
visibility** → Public. Check without credentials:

```bash
docker logout ghcr.io
docker manifest inspect ghcr.io/allanweber/cartogra-gateway:$SHA > /dev/null && echo public
```

## 6. CI access

`deploy.yml` uses a kubeconfig for the `deployer` ServiceAccount, not the k3s admin one. If this GitHub secret leaks,
the holder controls the app namespaces and can read their Secrets, but cannot reach `kube-system` (the Sealed Secrets
key), other namespaces or the node.

```bash
TOKEN=$(kubectl -n ci-deploy get secret deployer-token -o jsonpath='{.data.token}' | base64 -d)
kubectl -n ci-deploy get secret deployer-token -o jsonpath='{.data.ca\.crt}' | base64 -d > /tmp/production-ca.crt
CI=$(mktemp)
kubectl --kubeconfig "$CI" config set-cluster production --server="https://$IP:6443" \
  --certificate-authority=/tmp/production-ca.crt --embed-certs=true
kubectl --kubeconfig "$CI" config set-credentials deployer --token="$TOKEN"
kubectl --kubeconfig "$CI" config set-context production --cluster=production --user=deployer --namespace=cartogra
kubectl --kubeconfig "$CI" config use-context production
kubectl --kubeconfig "$CI" auth can-i list pods -n cartogra        # yes
kubectl --kubeconfig "$CI" auth can-i get secrets -n kube-system   # no

gh api -X PUT repos/allanweber/cartogra/environments/production --input - <<JSON
{"reviewers":[{"type":"User","id":$(gh api user --jq .id)}],"deployment_branch_policy":{"protected_branches":false,"custom_branch_policies":true}}
JSON
gh api -X POST repos/allanweber/cartogra/environments/production/deployment-branch-policies -f name=main -f type=branch
gh secret set KUBECONFIG --repo allanweber/cartogra --env production < "$CI"
gh variable set ACME_GITHUB_ORG --repo allanweber/cartogra --env production --body <org>
gh variable set ALERT_EMAIL --repo allanweber/cartogra --env production --body <who receives alerts>
rm -f "$CI" /tmp/production-ca.crt
```

To rotate the token: `kubectl -n ci-deploy delete secret deployer-token`, re-apply `cluster-setup.yaml`, repeat the
commands above.

## 7. Install / upgrade

Through CI: every merge to `main` builds images, then starts **Deploy** for that commit, which waits for the
`production` reviewer to approve. To deploy a specific commit (first build, rollback), dispatch it and approve:

```bash
gh workflow run deploy.yml --repo allanweber/cartogra --ref main -f sha=$SHA
gh run watch --repo allanweber/cartogra "$(gh run list --repo allanweber/cartogra --workflow deploy.yml --limit 1 --json databaseId --jq '.[0].databaseId')"
```

By hand, the same commands:

```bash
helm upgrade --install cartogra infra/helm/cartogra -n cartogra \
  -f infra/helm/cartogra/values-production.yaml --set global.imageTag=$SHA \
  --set gateway.env.ALERT_EMAIL=<alert email> --wait --timeout 15m
helm upgrade --install acme infra/helm/acme -n acme-system \
  --set image.tag=$SHA --set bootstrap.githubOrg=<org> --wait --timeout 20m
```

What happens on a fresh install:

1. Registry runs Flyway; the gateway's tenant bootstrap (`BOOTSTRAP_*` in `values-production.yaml`) creates the Acme
   tenant (fixed UUID, business plan) and its verified admin once the tables exist (`tenant_bootstrap.created`
   in the gateway log). Registry, topology and ingestion may restart once while Postgres comes up.
2. The `acme` release adopts the `acme-fintech` namespace and creates the 21 fake services and the read-only
   `cartogra-reader` ServiceAccount with its token.
3. The `acme-bootstrap` hook Job logs in, registers this cluster (`https://kubernetes.default.svc` + reader
   token), connects the GitHub mirror and triggers a sync, then runs `acme load` (teams, owners, tiers, declared
   edges) once discovery has produced all 21 services. It re-runs idempotently on every upgrade.

## 8. Verify

```bash
kubectl -n cartogra get pods                         # all Ready
kubectl -n acme-fintech get pods --no-headers | grep -c Running   # 21
kubectl -n acme-system get jobs                      # empty: the bootstrap Job is deleted on success
kubectl -n cartogra get certificate cartogra-tls     # READY True, within a few minutes
curl -s https://cartogra.dev/api/auth/features | jq .data   # signupEnabled false, guestEnabled true
```

NetworkPolicy (expect `gateway 200`, then `ingestion blocked` after a 3s timeout):

```bash
kubectl -n cartogra run np-check --rm -i --restart=Never --image=curlimages/curl:8.10.1 -- \
  sh -c 'curl -sm3 -o /dev/null -w "gateway %{http_code}\n" http://gateway:8080/actuator/health/live;
         curl -sm3 -o /dev/null -w "ingestion %{http_code}\n" http://ingestion:8085/ || echo "ingestion blocked"'
```

In a browser, `https://cartogra.dev/demo` lands on the dashboard, the graph shows Acme with observed edges
within about a minute, and write buttons are disabled.

Alert email (once per host): in Grafana Cloud, open Alerting → Contact points → `cg-email`, and click Test.
The email arrives within a minute.

Capacity metrics (the resize alerts need them; `NodeMetricsMissing` fires after 15 minutes without them): in
Explore, with the data source `grafanacloud-<stack>-prom`, the query `machine_memory_bytes` returns one series.

Backup (once per host): run section 10's manual job and confirm the file with `aws s3 ls`.

Uptime check: in any external monitor (for example UptimeRobot's free tier), add an HTTPS keyword monitor on
`https://cartogra.dev/api/auth/features`, keyword `guestEnabled`, 5-minute interval, alerting to your email. Actuator
endpoints are not routed through the ingress. Use the keyword: while the gateway is down, `/api` paths can fall through
to the frontend and return HTML with status 200.

## 9. Rollback

```bash
helm -n cartogra history cartogra
helm -n cartogra rollback cartogra <revision> --wait
```

Prefer re-running **Deploy** with the older SHA: it moves `cartogra` and `acme` together. A `helm rollback`
of `cartogra` alone leaves `acme` on the newer SHA; roll back `acme` (`-n acme-system`) too, and note its
bootstrap Job is a `post-upgrade` hook that runs again (it is idempotent). Flyway migrations are forward-only and
additive, so older pods run against a newer schema; never roll the schema back by hand.

**Stuck release.** A cancelled or timed-out deploy can leave a release in `pending-upgrade`, and every later
deploy then fails with `another operation (install/upgrade/rollback) is in progress`:

```bash
helm -n cartogra status cartogra | grep STATUS      # pending-upgrade / pending-rollback
helm -n cartogra history cartogra                   # last `deployed` revision
helm -n cartogra rollback cartogra <that revision> --wait
```

Same for `acme` in `acme-system`. Then re-run **Deploy**.

## 10. Backups and restore

The design is in ADR-0032. All parts are short jobs; none uses permanent memory.

| Job | Schedule (UTC) | What | Heartbeat |
|---|---|---|---|
| `postgres-backup` | hourly, at :17 | `pg_dump -Fc` → Hetzner `postgres/daily/`, then the same file → R2 `postgres/daily/`. The 00:17 run on the 1st also writes `postgres/monthly/`. | `cartogra-backup` (period 1 h, grace 30 min) |
| `postgres-backup-verify` | Sunday 04:00 | Restores the newest Hetzner dump into a temporary Postgres (no access to the live database) and checks that the tables in `backup.verify.requiredTables` have rows. | `cartogra-restore-verify` (period 7 d, grace 6 h) |

Lifecycle rules keep daily files 30 days and monthly files 365 days, in both buckets. Object lock blocks deletes for 30 days
(Hetzner: compliance mode, section 1; R2: bucket lock rule). A ping that is late sends an email from healthchecks.io.

### Set up the secrets (one time, or after a rebuild)

```bash
# infra/k8s/backup-secrets-wizard.sh was removed on 2026-12-02. Its last version (commit 315881d) has the steps:
# healthchecks.io checks, R2 bucket + lock + lifecycle + token, then seal and apply the two secrets.
git add infra/k8s/sealed/backup-heartbeat.yaml infra/k8s/sealed/backup-offsite-secrets.yaml
```

Without `backup-offsite-secrets`, the upload container fails after the Hetzner upload, and no heartbeat is sent.
Without `backup-heartbeat`, the jobs work but send no ping (the log says `no heartbeat secret`).

### Run a backup or a restore test now

```bash
kubectl -n cartogra create job --from=cronjob/postgres-backup backup-manual
kubectl -n cartogra logs -f job/backup-manual -c upload
kubectl -n cartogra logs job/backup-manual -c heartbeat
kubectl -n cartogra delete job backup-manual

kubectl -n cartogra create job --from=cronjob/postgres-backup-verify verify-manual
kubectl -n cartogra logs job/verify-manual -c restore
kubectl -n cartogra delete job verify-manual
```

### Restore into production

Use the Hetzner copy (needs the `AWS_*` variables from section 1). If Hetzner is not available, use R2: set the R2 keys
as `AWS_*` and use `--endpoint-url https://<account-id>.r2.cloudflarestorage.com --region auto`.
Scaling down also stops the collector until the last step. Expect the emails `ClusterDataMissing` and
`NodeMetricsMissing` after approximately 12 minutes:

```bash
kubectl -n cartogra scale deploy --all --replicas=0
aws s3 ls s3://cartogra-production-backups/postgres/daily/ --endpoint-url https://fsn1.your-objectstorage.com | tail -3
aws s3 cp s3://cartogra-production-backups/postgres/daily/<file>.dump restore.dump --endpoint-url https://fsn1.your-objectstorage.com
kubectl -n cartogra cp restore.dump postgres-0:/tmp/restore.dump
kubectl -n cartogra exec postgres-0 -- sh -c 'pg_restore --clean --if-exists -U "$(cat /etc/cartogra/secrets/DB_USERNAME)" -d cartogra /tmp/restore.dump'
kubectl -n cartogra exec postgres-0 -- rm /tmp/restore.dump
rm restore.dump
kubectl -n cartogra scale deploy --all --replicas=1
```

After a restore, do this checklist:

1. The services start, and Acme `verify` passes.
2. The `CLUSTER_CREDENTIALS_KEY` in the password manager is the key that the restored data was written with. An SCM sync with a stored credential succeeds.
3. On a new host: the Sealed Secrets key in the password manager is restored before you apply `infra/k8s/sealed/`.
4. Kafka starts empty. Events that were not consumed before the loss are lost; the services must start without them.

## 11. Rebuild from scratch

You need `sealed-secrets-key.yaml` from your password manager. The accounts in section 1 still exist, so skip them.

1. Section 2: new VM and k3s. Update the DNS record if the IP changed.
2. Section 3, including the "rebuilding only" key restore. Skip the first-build backup.
3. `kubectl apply -f infra/k8s/sealed/` instead of section 4. Check the Secrets exist.
4. Section 6: the cluster and its token are new, so the `KUBECONFIG` GitHub secret must be replaced. The variables are
   unchanged.
5. Section 7, then section 8.
6. Restore data (section 10) only if the database must survive; otherwise the bootstrap recreates Acme.

If the key is lost: run section 4 again with new values (restore then needs the old `CLUSTER_CREDENTIALS_KEY`, so
keep that one).

---

## 12. Connections (SCM, webhooks, clusters)

How to connect SCM providers, webhooks and Kubernetes clusters: [`connections.md`](connections.md).

## 13. Observed edges / OTel intake

Observed edges ([ADR-0029](../adr/0029-observed-edges-from-otel-spans.md)) come from customer spans. A customer sends
OTLP/HTTP to `https://cartogra.dev/api/otlp/v1/traces` with a `spans:write` API key in `X-Cartogra-Api-Key`
([ADR-0035](../adr/0035-trusted-otlp-intake.md)). The ingress already routes `/api` to the gateway. The gateway sets
the tenant from the key and is the only writer of `cartogra.observability.spans`. Local procedure and troubleshooting:
[`local-development.md` → Testing observed edges](local-development.md#testing-observed-edges-otel-spans).

The collector (`infra/helm/cartogra/charts/collector/files/otel-collector.yml`, also mounted by the deployable compose)
receives only Cartogra's own telemetry. It has no Kafka exporter and stamps no tenant. Keep ports 4317/4318 and the
Kafka ports off the ingress.

**Acme key (manual, one time after the deploy).** The Acme pods send to the gateway with `ACME_OTLP_API_KEY` from the
optional Secret `acme-otlp` in `acme-fintech`. Without the Secret, the pods start, send no spans, and log one warning.

1. Sign in as the Acme admin, open Settings → Connections → OpenTelemetry, and create a key named `acme-samples`.
2. Seal the key, with the `seal` function of section 4 (`KUBECONFIG=~/.kube/cartogra-production`):
   ```bash
   read -rsp 'ACME_OTLP_API_KEY: ' ACME_OTLP_API_KEY; echo
   seal acme-fintech acme-otlp --from-literal=ACME_OTLP_API_KEY="$ACME_OTLP_API_KEY"
   kubectl apply -f infra/k8s/sealed/
   ```
3. Restart the Acme pods, so that they read the new file:
   ```bash
   kubectl -n acme-fintech rollout restart deployment
   ```
4. After about one minute, the OpenTelemetry card shows a last span.

**Intake Limit override.** The plan gives the Intake Limit of a tenant. To give one tenant more, run SQL on the
registry database. Set both columns to `null` to use the plan again. The change applies on the next request.

```sql
update registry.tenants
set otlp_requests_per_day_override = 43200000, otlp_burst_override = 1000   -- 500/s, burst 1000
where tenant_id = '<tenant-uuid>';
```

After a deploy, check:

1. Gateway logs (`kubectl -n cartogra logs deploy/gateway`) show no Kafka producer errors.
2. `cartogra_spans_quarantined_total` stays flat. An increase means a record that did not come from the gateway.
3. Consumer lag on `cartogra.observability.spans` stays near 0.

## 14. Grafana Cloud (self-telemetry)

Cartogra sends its own traces, metrics, and logs to Grafana Cloud ([ADR-0036](../adr/0036-self-telemetry-to-grafana-cloud.md)).
Tenant spans never go there. Each pipeline that exports from the collector has the processor `transform/redact`
(`infra/helm/cartogra/charts/collector/files/redaction.yml`). There is no script for this section. Run each command yourself.

### 14.1 Check the redaction locally

The dev collector loads the same `redaction.yml`. Do these steps on your machine, not on production.

1. Start the dev collector and the dev Loki:
   ```bash
   cd ~/developer/cartogra/infra/docker-compose && docker compose -f docker-compose.dev.yml up -d --wait otel-collector loki
   ```
2. Send one log line with an email and a user ID:
   ```bash
   MARKER="redaction-check-$(date +%s)"
   curl -sf -X POST http://localhost:4318/v1/logs -H 'Content-Type: application/json' --data '{
     "resourceLogs": [{
       "resource": {"attributes": [{"key": "service.name", "value": {"stringValue": "redaction-check"}}]},
       "scopeLogs": [{"logRecords": [{
         "timeUnixNano": "'"$(date +%s)"'000000000",
         "body": {"stringValue": "sync failed for acme/ledger-service, user a@b.com '"$MARKER"'"},
         "attributes": [{"key": "user.id", "value": {"stringValue": "3f1c2a9e-7b4d-4e8a-9c61-0d2f5b8e1a47"}}]
       }]}]
     }]
   }' && echo sent
   ```
3. Wait 10 seconds. Then read the line from Loki:
   ```bash
   docker exec cartogra-loki wget -qO- "http://localhost:3100/loki/api/v1/query_range?since=10m&query=$(jq -rn --arg m "$MARKER" '"{service_name=\"redaction-check\"} |= \"" + $m + "\"" | @uri')" | jq '.data.result'
   ```
4. Make sure that the output has `user [email]`, `acme/ledger-service`, and the user ID `3f1c2a9e-7b4d-4e8a-9c61-0d2f5b8e1a47`.
5. Make sure that the output does not have `a@b.com`.
6. Stop the two containers:
   ```bash
   cd ~/developer/cartogra/infra/docker-compose && docker compose -f docker-compose.dev.yml stop otel-collector loki
   ```

### 14.2 Set up Grafana Cloud (one time, or after a rebuild)

Do these steps in order, before the first deploy that has `collector.grafanaCloud.enabled: true`. The collector
cannot start without the Secret `collector`. No command prints a token. Save each value in your password manager.

1. In the Grafana Cloud portal, create a stack on the Free plan in an EU region. Write down the stack URL, for
   example `https://<stack>.grafana.net`.
2. Open the Cloud Portal (`https://grafana.com/orgs/<org>`), not the Grafana UI of the stack (`<stack>.grafana.net`).
   Select the stack. On the OpenTelemetry tile, click Configure (or Details). Write down the OTLP endpoint and the
   instance ID of that tile. Another product can show a different instance ID.
3. On the same page, create an access policy token with the scopes `metrics:write`, `logs:write`, and `traces:write`.
4. Set the production kubeconfig, and go to the repository:
   ```bash
   export KUBECONFIG=~/.kube/cartogra-production && cd ~/developer/cartogra
   ```
5. Apply the cluster setup. It adds the namespace `log-agent` and the ClusterRoles of the collector:
   ```bash
   kubectl apply -f infra/k8s/cluster-setup.yaml
   ```
6. Type the values, and make the password of the monitor role:
   ```bash
   read -rp 'OTLP endpoint: ' GC_OTLP_ENDPOINT; read -rp 'Instance ID: ' GC_INSTANCE_ID
   read -rsp 'Access policy token: ' GC_TOKEN; echo; MONITOR_DB_PASSWORD=$(openssl rand -hex 24)
   ```
7. Seal the Secret `collector`, and apply it. Use the `seal` function of section 4. Use `--from-literal`, not
   `--from-file`. A newline at the end of a value makes the endpoint invalid, and the collector does not start:
   ```bash
   seal cartogra collector --from-literal=grafana-cloud-otlp-endpoint="$GC_OTLP_ENDPOINT" \
     --from-literal=grafana-cloud-instance-id="$GC_INSTANCE_ID" --from-literal=grafana-cloud-token="$GC_TOKEN" \
     --from-literal=postgres-monitor-password="$MONITOR_DB_PASSWORD"
   kubectl apply -f infra/k8s/sealed/collector.yaml && kubectl -n cartogra get secret collector
   ```
8. Commit `infra/k8s/sealed/collector.yaml`. Then merge and deploy as usual (section 7).
9. After the deploy, create the role `cartogra_monitor`. The command keeps the two passwords that exist. It reads
   the monitor password from the Secret `collector`, so the role and the collector always have the same value.
   It sends your local copy of the script through stdin. The pod mounts the script with `subPath`, so the file in
   the pod changes only after a restart of the pod:
   ```bash
   cd ~/developer/cartogra && MONITOR_DB_PASSWORD=$(kubectl -n cartogra get secret collector -o jsonpath='{.data.postgres-monitor-password}' | base64 -d) && kubectl -n cartogra exec -i postgres-0 -- sh -c 'psql -v ON_ERROR_STOP=1 -U "$(cat /etc/cartogra/secrets/DB_USERNAME)" -d "$POSTGRES_DB" -v owner_password="$(cat /etc/cartogra/secrets/CARTOGRA_OWNER_PASSWORD)" -v app_password="$(cat /etc/cartogra/secrets/CARTOGRA_APP_PASSWORD)" -v monitor_password="$1" -f -' _ "$MONITOR_DB_PASSWORD" < infra/helm/cartogra/charts/postgres/files/bootstrap-roles.sql; unset MONITOR_DB_PASSWORD
   ```
   Make sure that the output has `GRANT ROLE` after `DO`. Then wait 60 seconds. Make sure that the collector logs
   show no error for the role. The command must print nothing:
   ```bash
   kubectl -n cartogra logs deploy/collector --since=2m | grep -i 'cartogra_monitor'
   ```
10. Install the log agent. Only the admin kubeconfig can do this. CI never deploys it:
    ```bash
    helm upgrade --install log-agent infra/helm/log-agent -n log-agent && kubectl -n log-agent rollout status daemonset/log-agent
    ```
11. In the stack, open Administration → Users and access → Service accounts. Create the account
    `cartogra-provisioning` with the role Admin, and add a token. Do not put it in GitHub.
12. Apply the dashboards and the alerts with the steps of 14.3.

### 14.3 Apply the dashboards and the alerts

Do these steps after each merged change to `infra/grafana-cloud/`. Each object has a fixed `uid`, so a second run
replaces the same objects and makes no new ones.

1. Go to the folder, and type the values:
   ```bash
   cd ~/developer/cartogra/infra/grafana-cloud && read -rp 'Stack URL: ' GRAFANA_CLOUD_URL && read -rp 'Alert email: ' ALERT_EMAIL
   ```
2. Type the token of `cartogra-provisioning`. It goes into a header file that only you can read:
   ```bash
   read -rsp 'Token: ' T; echo; umask 077; H=$(mktemp); printf 'Authorization: Bearer %s\n' "$T" > "$H"; unset T
   ```
3. Create the folder. If it exists, the command prints `folder exists`:
   ```bash
   curl -sSf -H @"$H" -H 'Content-Type: application/json' -X POST "$GRAFANA_CLOUD_URL/api/folders" -d '{"uid":"cartogra","title":"Cartogra"}' >/dev/null && echo created || echo 'folder exists'
   ```
4. Put the three dashboards:
   ```bash
   for d in dashboards/*.json; do jq '{dashboard: ., folderUid: "cartogra", overwrite: true}' "$d" | curl -sSf -H @"$H" -H 'Content-Type: application/json' -X POST "$GRAFANA_CLOUD_URL/api/dashboards/db" -d @- | jq -r '.status + " " + .uid'; done
   ```
5. Put the contact point. The first run creates it, and the next runs replace it:
   ```bash
   jq --arg e "$ALERT_EMAIL" '.settings.addresses = $e' alerts/contact-point.json > "$H.cp" && { curl -sSf -H @"$H" -H 'Content-Type: application/json' -X PUT "$GRAFANA_CLOUD_URL/api/v1/provisioning/contact-points/cg-email" -d @"$H.cp" || curl -sSf -H @"$H" -H 'Content-Type: application/json' -X POST "$GRAFANA_CLOUD_URL/api/v1/provisioning/contact-points" -d @"$H.cp"; } >/dev/null && echo 'contact point ok'
   ```
6. Put the notification policy:
   ```bash
   curl -sSf -H @"$H" -H 'Content-Type: application/json' -X PUT "$GRAFANA_CLOUD_URL/api/v1/provisioning/policies" -d @alerts/policy.json >/dev/null && echo 'policy ok'
   ```
7. Put the three rule groups:
   ```bash
   for g in $(jq -r '.groups[].title' alerts/rules.json); do jq --arg g "$g" '.groups[] | select(.title == $g) | .rules |= map(. + {folderUID: "cartogra", ruleGroup: $g})' alerts/rules.json | curl -sSf -H @"$H" -H 'Content-Type: application/json' -X PUT "$GRAFANA_CLOUD_URL/api/v1/provisioning/folder/cartogra/rule-groups/$g" -d @- >/dev/null && echo "group $g ok"; done
   ```
8. Make sure that the stack has 10 rules:
   ```bash
   curl -sSf -H @"$H" "$GRAFANA_CLOUD_URL/api/v1/provisioning/alert-rules" | jq '[.[] | select(.folderUID == "cartogra")] | length'
   ```
9. Delete the header files:
   ```bash
   rm -f "$H" "$H.cp"
   ```
