# Cartogra maps itself
Issue: none  ·  Branch: `feat/8.6-grafana-cloud-monitoring` (shared with plan 039)

## Linked issue
None, by the user's decision. This plan includes the scope of roadmap item 8.9 and changes the guest demo of 3.2 and 4.3. T13 updates the roadmap. Issues #194 and #127 are not edited.

## Branch name
Use `feat/8.6-grafana-cloud-monitoring`, the branch of plan 039. Do plan 039 first: this plan uses its Secret `collector` and its collector chart.

## Problem
Cartogra shows its value on fake data. The Acme Fintech sample runs 21 fake services, a traffic generator, and a bootstrap Job in the production cluster (namespaces `acme-system` and `acme-fintech`). It uses memory on a node with little free memory, and it has 21 Azure DevOps repos to keep. Cartogra does not catalog itself, and it cannot: it emits no CLIENT spans (8.9), so its own calls give no observed edges.

## Solution
1. **8.9.** The services use the instrumented `RestClient.Builder` and turn on the Kafka observation, so their spans have CLIENT, PRODUCER, and CONSUMER kinds.
2. **The Cartogra tenant.** The operator signs up at cartogra.dev like a customer. The k8s watch of Ingestion discovers the Services of the namespace `cartogra`. The collector copies each self-telemetry span to the OTLP intake of the gateway with a `spans:write` key of that tenant. On that copy only, it drops the spans of the intake route, so that there is no loop.
3. **The self catalog file.** `seed/cartogra-self/cartogra-self.yaml` holds the teams, the owner of each service, and the declared dependencies. A script that the operator runs with a login applies the file and the specs in `docs/api/`. Cartogra's own pull requests run the GitHub Action of 5.6.
4. **No Acme workload.** The Acme tenant is purged and created again with the same id. The guest demo gets static data from `seed-data.json` through the API, and one span burst. A daily GitHub Actions workflow sends the burst again. Nothing for Acme runs in the cluster.

## User stories
1. As a visitor, I want the guest demo to show the same Acme Fintech story as today, so that the demo link still answers its three questions.
2. As a visitor, I want the guest demo to show correct drift each day, so that the demo does not show false "missing" edges.
3. As the operator, I want no Acme pod, Job, or CronJob in the cluster, so that the node has more free memory.
4. As the operator, I want to reset the guest demo with one command, so that I can repair it after a bad change.
5. As the operator, I want Cartogra's real services in a tenant of cartogra.dev, so that I use the product the way a customer does.
6. As the operator, I want observed edges between Cartogra's services, so that the graph shows the real calls.
7. As the operator, I want the declared edges in a file with review, so that drift shows where the code and the design differ.
8. As the operator, I want a breaking change of Cartogra's API to block its pull request, so that the frontend does not break without a decision.
9. As the operator, I want a label that allows an intended breaking change, so that a planned change can merge.
10. As the operator, I want the intake spans out of the Cartogra tenant, so that the self-feed does not grow by itself.

## Business rules
- **BR-1** (8.9): The topology `RegistryMembershipClient`, the contract `RegistryNameClient`, the ingestion `RegistryPlanLimitClient`, and the registry `HttpClientConfig` build their clients from the injected `RestClient.Builder`. The override of the builder in the gateway `AppConfig` is removed.
- **BR-2** (8.9): Each service turns on the observation of the Kafka template and of the listeners. Each producer send has a PRODUCER span, and each listener has a CONSUMER span with `messaging.destination.name`.
- **BR-3**: The collector loads `files/self-tenant.yml` only when `selfTenant.enabled` is true. The default is false, and production sets it to true. The file adds a traces pipeline that sends to `otlphttp/self-tenant` at the in-cluster gateway URL plus `/api/otlp`, with the header `X-Cartogra-Api-Key` read from the file key `cartogra-spans-key` of the Secret `collector`.
- **BR-4**: The self-tenant pipeline drops each span of the gateway with `http.route` or `url.path` that starts with `/api/otlp`. The Grafana Cloud pipeline of plan 039 keeps these spans.
- **BR-5**: The Cartogra tenant has an SQL override of its Intake Limit to 100 spans/s (the Enterprise value). No other tenant changes.
- **BR-6**: The namespace `cartogra` has the label `cartogra.io/tenant-id=<id of the Cartogra tenant>`. The operator sets it after the sign-up, and `cluster-setup.yaml` documents it. The ServiceAccount `cartogra-reader` (namespace `cartogra`) with get, list, and watch on namespaces, services, and endpoints gives the token of the cluster connection.
- **BR-7**: `cartogra-self.yaml` is the truth for the Cartogra tenant. The script `apply`:
  - creates each team in the file that does not exist
  - sets the owner team of each service in the file
  - creates each declared dependency in the file that does not exist
  - removes each declared dependency of the tenant that is not in the file
  - posts each `docs/api/<service>.openapi.yaml` as a new contract version of `<service>`, only when the canonical spec differs from the latest version
  - skips a spec file with no service of that name (now `intelligence` and `gateway-errors`), and prints the skip
  
  It never changes observed dependencies. A second run with no change in the file or the specs makes no write.
- **BR-8**: The script logs in with the operator's account (the flow of `infra/perf/login.sh`). It reads the base URL, the email, and the password from environment variables, and never prints the password or the token.
- **BR-9**: The workflow `contract-check.yml` runs on each pull request that changes `docs/api/*.openapi.yaml`. For each changed spec with a service, it runs `ci-extensions/github-action` with the secret `CARTOGRA_CI_KEY` (scope `ci:check`). With the label `breaking-change-approved`, it sets `fail-on-breaking: false`, so the report shows and the job passes.
- **BR-10**: `infra/k8s/purge-tenant.sql` deletes all rows of one tenant in the schemas `registry`, `ingestion`, `topology`, and `contract`, and refreshes the graph view. It runs only when `-v confirm=<tenant id>` equals `-v tenant_id`. It refuses the id of the Cartogra tenant. It also lists the Valkey key prefix `tenant:<id>:` for the operator to delete. This is an operator script. The app rule "NEVER `DELETE` domain rows" does not apply to it.
- **BR-11**: The guest tenant keeps the fixed id `a0000000-0000-4000-8000-00000000ac3e` and the name "Acme Fintech". `GUEST_TENANT_ID` does not change.
- **BR-12**: `pnpm acme load` creates the 21 services, the 5 teams, the owners, the tiers, the 43 declared calls, and the contract versions of `ledger-service`, all through the gateway API. It uses no discovery, no SCM connection, and no cluster connection.
- **BR-13**: `pnpm acme burst` sends the spans of `seed-data.json` through `/api/otlp` with a `spans:write` key of the guest tenant: CLIENT and SERVER halves for each active http call, PRODUCER and CONSUMER spans for the messaging calls, CLIENT spans for the db calls, and the external call. The dormant calls and the never-made call stay as `seed-data.json` defines them, so the drift cases are the same as today.
- **BR-14**: `pnpm acme reset` runs, in this order: purge (BR-10), create the tenant again (BR-11), `load`, and `burst`. It asks for the tenant id as a confirmation.
- **BR-15**: `pnpm acme verify` checks the static demo: 21 services, 5 teams, 43 declared edges, 2 cycles, 1 god service, the observed edges, the drift cases, and the unresolved `stripe-gateway`. It checks no k8s health and no repos.
- **BR-16**: The workflow `guest-demo-burst.yml` runs `pnpm acme burst` each day and on `workflow_dispatch`. It uses the secrets `GUEST_DEMO_SPANS_KEY` and `HC_GUEST_DEMO_URL`. It pings the healthchecks.io URL after a burst that succeeds. A missing ping sends an email.
- **BR-17**: After this plan, no Acme object exists in the cluster: no namespace `acme-system` or `acme-fintech`, no `acme` release, no sealed Acme secret, and no `acme` image. `deploy.yml`, `images.yml`, and `helm.yml` have no Acme step.
- **BR-18**: These are deleted: `seed/acme-fintech/app`, `seed/acme-fintech/k8s`, `seed/acme-fintech/Dockerfile`, `infra/helm/acme`, and the commands `manifests`, `repos`, `bootstrap`, and `drift`. These stay: `seed-data.json`, the API client, `load`, `verify`, the tests, and the mirror `Acme-cartogra/ledger-service` for the Action test of 5.6.
- **BR-19**: The operator deletes the 21 Azure DevOps repos by hand, after the purge. The wizard lists them and asks for a confirmation. It never deletes a repo itself.

## Scenarios
### S-1: A call between services makes a CLIENT span (BR-1)
- Given a topology test with an in-memory span exporter
- When `RegistryMembershipClient` calls a stub registry
- Then a CLIENT span with `server.address` exists, and it has the same trace as the parent span

### S-2: A Kafka send and receive make PRODUCER and CONSUMER spans (BR-2)
- Given a contract IT with Kafka
- When a `dependency.changed` record is produced and consumed
- Then a PRODUCER and a CONSUMER span with `messaging.destination.name = cartogra.topology.dependency.changed` exist

### S-3: The self-tenant copy drops the intake spans (BR-3, BR-4)
- Given the collector with `self-tenant.yml` and a stub OTLP server for the intake
- When the collector receives a gateway span with `http.route = /api/otlp/v1/traces` and a registry span
- Then the stub receives the registry span only, and the Grafana Cloud pipeline receives both

### S-4: The self catalog file applies, and a second run does nothing (BR-7, BR-8)
- Given a Cartogra tenant with one declared edge that is not in the file
- When `apply` runs
- Then the edges in the file exist, the extra edge is gone, and each spec with a service has a version
- And a second run makes no write

### S-5: A breaking spec change blocks the PR (BR-9)
- Given a pull request that removes a path from `docs/api/registry.openapi.yaml`
- When `contract-check.yml` runs
- Then the job fails and names the breaking change
- And with the label `breaking-change-approved`, the job passes and still shows the report

### S-6: The purge refuses a wrong confirmation (BR-10)
- Given the dev Postgres with two tenants
- When `purge-tenant.sql` runs with a `confirm` that differs from `tenant_id`
- Then it stops with an error and deletes nothing
- And with the right `confirm`, the rows of that tenant are gone and the other tenant is not changed

### S-7: The reset makes the static demo (BR-11 to BR-15)
- Given the dev stack, with approval to start containers
- When `pnpm acme reset` runs and then `pnpm acme verify`
- Then `verify` passes with no k8s and no repos

### S-8: The daily burst keeps the drift correct (BR-16)
- Given production after the reset
- When 8 days pass with the daily workflow
- Then the drift list shows only the drift cases of `seed-data.json`, with no extra "missing" drift

## Decisions
- **The k8s watch, not SCM, discovers Cartogra.** SCM discovery makes one service for each repository, and Cartogra is one monorepo.
- **A script with the operator's login, not a new API key scope.** No change to the API Key Allowlist and no new security review.
- **The burst in GitHub Actions, not a CronJob.** By the user's decision: nothing for Acme runs in the cluster.
- **Purge and create again, not a change of source in place.** By the user's decision. The guest tenant then has no history of discovery events.
- **`self-tenant.yml` is a separate config file from `grafana-cloud.yml`.** Each one can be off by itself, for example when a Grafana Cloud token is not yet set.

## Test seams
- 8.9: an in-memory OTel span exporter in the service tests (S-1), and the Testcontainers ITs for Kafka (S-2). Testcontainers ITs do not need approval.
- The collector config: `otelcol-contrib validate`, and for S-3 a compose run with a stub OTLP server. These start containers, so they need approval.
- `seed/cartogra-self`: vitest unit tests for the plan of writes (what to create, what to remove), with a fake API client (S-4).
- `seed/acme-fintech`: vitest unit tests for `load` and `burst` with a fake API client, and for the span pairs that `burst` makes from `seed-data.json`.
- `purge-tenant.sql`: a run against the dev Postgres (S-6), with approval.

## E2E coverage
No UI changes, so there is no new Playwright e2e. `guest-demo.spec.ts` makes its own tenant with SQL and does not depend on Acme. Run the full e2e suite one time after T10, because Acme fixtures are removed. Check what runs on port 8080 first.

## Tasks
### T1: Use the instrumented RestClient.Builder (8.9)
- Implements: BR-1, S-1
- Module: `services/topology`, `services/contract`, `services/ingestion`, `services/registry`, `services/gateway`
- Depends on: none
- Change: Inject `RestClient.Builder` in the four clients of BR-1. Remove the builder override of the gateway `AppConfig`.
- Test: one unit test for each client with an in-memory span exporter: `RegistryMembershipClientTest.emitsClientSpan`, `RegistryNameClientTest.emitsClientSpan`, `RegistryPlanLimitClientTest.emitsClientSpan`, and `HttpClientConfigTest.emitsClientSpan`.
- Done when: The four tests pass.

### T2: Turn on the Kafka observation (8.9)
- Implements: BR-2, S-2
- Module: all services with Kafka
- Depends on: none
- Change: Set the observation of the template and the listeners in each `application.yml`, or with a `KafkaTemplate` and container factory customizer when the property is not enough.
- Test: `InboundEdgeConsumerIT.producerAndConsumerSpansExist` passes.
- Done when: The IT passes, and the other Kafka ITs still pass.

### T3: Copy the self-telemetry spans to the Cartogra tenant
- Implements: BR-3, BR-4, S-3
- Module: `infra/helm`, `infra/docker-compose`
- Files: `infra/helm/cartogra/charts/collector/files/self-tenant.yml`, `infra/helm/cartogra/charts/collector/templates/app.yaml`, `infra/helm/cartogra/charts/collector/values.yaml`, `infra/helm/cartogra/values-production.yaml`, `infra/grafana-cloud/test-self-tenant.sh`
- Depends on: plan 039 T2
- Change: Write the file of BR-3 with a `filter` processor for BR-4. Load it with a third `--config` when `selfTenant.enabled` is true. Add the key `cartogra-spans-key` to the Secret `collector`.
- Test: `helm lint`, `helm template` with production values, and with approval `otelcol-contrib validate` and `test-self-tenant.sh` (S-3).
- Done when: All pass.

### T4: Give the k8s watch a reader for the namespace cartogra
- Implements: BR-6
- Module: `infra/k8s`
- Files: `infra/k8s/cluster-setup.yaml`
- Depends on: none
- Change: Add the ServiceAccount `cartogra-reader`, its token Secret, its ClusterRole, and its ClusterRoleBinding. Add a comment on the namespace `cartogra` about the label of BR-6.
- Test: `kubectl apply --dry-run=client -f infra/k8s/cluster-setup.yaml`.
- Done when: The dry run passes.

### T5: Write the self catalog file and its script
- Implements: BR-7, BR-8, S-4
- Module: `seed/cartogra-self`
- Files: `seed/cartogra-self/cartogra-self.yaml`, `seed/cartogra-self/src/*.ts`, `seed/cartogra-self/test/*.ts`, `seed/cartogra-self/package.json`, `seed/cartogra-self/README.md`
- Depends on: none
- Change: Write the file with the teams, the owners, and the declared dependencies of Cartogra's services. Read the code to find the real calls: HTTP calls, Kafka topics (as `kafka` edges), Postgres, and Valkey. Write `apply` as BR-7 and BR-8 describe.
- Test: `pnpm test` in `seed/cartogra-self`: `plan.test.ts › creates missing and removes extra declared edges`, `plan.test.ts › skips specs with no service`, and `plan.test.ts › second run plans no write`.
- Done when: The tests and `pnpm typecheck` pass.

### T6: Run the contract check on Cartogra's own PRs
- Implements: BR-9, S-5
- Module: `.github`
- Files: `.github/workflows/contract-check.yml`
- Depends on: none
- Change: Write the workflow of BR-9 with a matrix of the changed specs. Pin each action by its SHA.
- Test: `actionlint .github/workflows/contract-check.yml`.
- Done when: `actionlint` passes. S-5 is checked on a real PR in T12.

### T7: Write the purge script
- Implements: BR-10, S-6
- Module: `infra/k8s`
- Files: `infra/k8s/purge-tenant.sql`, `docs/runbooks/deployment.md`
- Depends on: none
- Change: Find each table with `tenant_id` in the four schemas. Delete in the order of the foreign keys, in one transaction. Add the guards of BR-10.
- Test: with approval, S-6 against the dev Postgres.
- Done when: S-6 passes.

### T8: Make the Acme seed static
- Implements: BR-11 to BR-15, BR-18, S-7
- Module: `seed/acme-fintech`
- Files: `seed/acme-fintech/src/*.ts`, `seed/acme-fintech/test/*.ts`, `seed/acme-fintech/README.md`, `seed/acme-fintech/package.json`
- Depends on: T7
- Change: Change `load` to BR-12. Add `burst` (BR-13) and `reset` (BR-14). Change `verify` to BR-15. Delete the commands `manifests`, `repos`, `bootstrap`, and `drift`, the `app` and `k8s` folders, and the Dockerfile. Remove the OTel SDK dependencies if only the deleted app used them.
- Test: `pnpm test` and `pnpm typecheck` in `seed/acme-fintech`, and with approval S-7 on the dev stack.
- Done when: All pass.

### T9: Send the burst each day
- Implements: BR-16
- Module: `.github`
- Files: `.github/workflows/guest-demo-burst.yml`
- Depends on: T8
- Change: Write the workflow of BR-16.
- Test: `actionlint .github/workflows/guest-demo-burst.yml`.
- Done when: `actionlint` passes.

### T10: Remove the Acme workloads from the repo
- Implements: BR-17, BR-18
- Module: `infra`, `.github`
- Files: `infra/helm/acme/**`, `infra/k8s/cluster-setup.yaml`, `infra/k8s/sealed/*acme*`, `infra/helm/cartogra/values-production.yaml`, `.github/workflows/deploy.yml`, `.github/workflows/images.yml`, `.github/workflows/helm.yml`, `.github/workflows/ci.yml`, `.claude/rules/infra.md`
- Depends on: T8
- Change: Delete the chart, the namespaces `acme-system` and `acme-fintech`, and the sealed Acme secrets. Remove the Acme steps, the image, and the variable `ACME_GITHUB_ORG`. Keep the `acme-seed` CI job for typecheck and test only. Remove the Acme namespaces from the namespace list of `infra.md`.
- Test: `helm lint infra/helm/cartogra`, `actionlint` on the changed workflows, `kubectl apply --dry-run=client -f infra/k8s/cluster-setup.yaml`, and `! rg -n -i 'acme' infra/helm .github/workflows/deploy.yml .github/workflows/images.yml`.
- Done when: All pass.

### T11: Write the wizard for the operator steps
- Implements: BR-5, BR-6, BR-10, BR-14, BR-16, BR-19
- Module: `infra/k8s`
- Files: `infra/k8s/cartogra-self-wizard.sh`, `docs/runbooks/deployment.md`
- Depends on: T3 to T10
- Change: Use the `wizard` skill. The steps are:
  1. Delete the SCM connection and the cluster connection of the Acme tenant.
  2. Run `purge-tenant.sql` for the Acme tenant.
  3. Uninstall the release `acme` and delete the two Acme namespaces.
  4. Run `pnpm acme reset`, and create a `spans:write` key for the guest tenant. Store it as `GUEST_DEMO_SPANS_KEY`.
  5. Create a healthchecks.io check, and store its URL as `HC_GUEST_DEMO_URL`.
  6. Delete the 21 Azure DevOps repos. The wizard lists them, asks for a confirmation, and does not delete them itself.
  7. Sign up the Cartogra tenant, and run the SQL override of BR-5.
  8. Apply `cluster-setup.yaml`, label the namespace `cartogra`, and add the cluster connection with the `cartogra-reader` token.
  9. Create a `spans:write` key, and add it to the Secret `collector` as `cartogra-spans-key`.
  10. Create a `ci:check` key, and store it as `CARTOGRA_CI_KEY`.
  11. Run `seed/cartogra-self` `apply`.
  
  The wizard never prints a key, a token, or a password.
- Test: `bash -n` and `shellcheck`.
- Done when: Both pass.

### T12: Deploy and check on production
- Implements: S-5, S-8, AC-2 to AC-5, AC-7
- Module: none (operations)
- Depends on: T1 to T11, and the user's wizard run
- Change: The user deploys and runs the checks. I give whole commands for each check. I run nothing on production without a yes for that run.
- Done when: AC-2 to AC-5 and AC-7 pass. AC-5 needs 8 days.

### T13: Update the docs
- Implements: the scope change of 8.9, 3.2, and 4.3
- Module: `docs`, `.claude`
- Files: `docs/roadmap.md`, `seed/acme-fintech/README.md`, `services/ingestion/CONTEXT.md` (if it names Acme), `.claude/project.md` (if it names the Acme commands)
- Depends on: T10
- Change: Mark 8.9 as done in this branch. Change the text of 3.2 and 4.3 to the static guest demo. Write the new decision: no Acme workload in the cluster. Do not change the published posts in `docs/bip/`.
- Test: `rg -n 'acme repos|acme manifests|acme drift|acme bootstrap' docs .claude seed` gives no match outside `plans/` and `docs/bip/`.
- Done when: The search passes.

## Acceptance criteria
- **AC-1**: An IT finds a CLIENT span with `server.address` (S-1), and an IT finds PRODUCER and CONSUMER spans (S-2).
- **AC-2**: On production, the Cartogra tenant shows its services from the k8s watch, and observed edges such as `gateway → registry`.
- **AC-3**: No span of `/api/otlp` is in the Cartogra tenant, and its span rate does not grow without traffic (S-3).
- **AC-4**: After purge, reset, and burst, `pnpm acme verify` passes on the guest tenant (S-7).
- **AC-5**: The daily burst workflow is green, and after 8 days there is no false "missing" drift (S-8).
- **AC-6**: The namespaces `acme-system` and `acme-fintech` do not exist, and `deploy.yml` has no Acme step (BR-17).
- **AC-7**: A Cartogra PR with a breaking spec change fails the check, and the label lets it pass (S-5).
- **AC-8**: A second run of `apply` makes no write (S-4).

## Out of scope
- An API key scope for catalog writes.
- Monorepo support in SCM discovery.
- A change to the Acme posts in `docs/bip/`.
- Endpoint-level consumers (6.6).

## Notes
- GitHub turns off a scheduled workflow after 60 days with no commit to the repository. The heartbeat of BR-16 sends an email when that happens.
- The k8s watch also discovers `postgres`, `kafka`, `valkey`, and `collector` as services. They are real dependencies, so `cartogra-self.yaml` declares the edges to them.
- With `missing-after = P7D`, one burst keeps the drift correct for 7 days. The daily burst gives a margin of 6 days.

## Changes during execution
