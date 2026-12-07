# Cartogra maps itself
Issue: none  ·  Branch: `feat/8.6-grafana-cloud-monitoring` (shared with plan 039)

## Linked issue
None, by the user's decision. This plan includes the scope of roadmap item 8.9 and changes the guest demo of 3.2 and 4.3. T13 updates the roadmap. Issues #194 and #127 are not edited.

## Branch name
Use `feat/8.6-grafana-cloud-monitoring`, the branch of plan 039. Do plan 039 first: this plan uses its Secret `collector` and its collector chart.

## Problem
Cartogra shows its value on fake data. The Halcyon Pay sample runs 21 fake services, a traffic generator, and a bootstrap Job in the production cluster (namespaces `halcyon-system` and `halcyon-pay`). It uses memory on a node with little free memory, and it has 21 Azure DevOps repos to keep. Cartogra does not catalog itself, and it cannot: it emits no CLIENT spans (8.9), so its own calls give no observed edges.

## Solution
1. **8.9.** The services use the instrumented `RestClient.Builder` and turn on the Kafka observation, so their spans have CLIENT, PRODUCER, and CONSUMER kinds.
2. **The Cartogra tenant.** The operator signs up at cartogra.dev like a customer. The k8s watch of Ingestion discovers the Services of the namespace `cartogra`. The collector copies each self-telemetry span to the OTLP intake of the gateway with a `spans:write` key of that tenant. On that copy only, it drops the spans of the intake route, so that there is no loop.
3. **Cartogra is a real customer.** The operator configures the Cartogra tenant only through the screens: teams, owners, the SCM connection to `allanweber/cartogra`, the cluster, the OTLP key, declared dependencies, and the spec paths. Only the plan change to Enterprise is SQL, because no screen does it. A new monorepo option of the spec paths (BR-23 to BR-27) lets discovery read the five specs of `docs/api/` from the one repository. Cartogra's own pull requests run the GitHub Action of 5.6.
4. **No Halcyon code.** All of Halcyon goes away, also `seed/halcyon-pay`. The old Halcyon tenant is purged. One SQL file, `infra/k8s/guest-demo.sql`, writes the static guest demo into the four schemas. A daily GitHub Actions workflow runs that SQL again, so that the observed edges stay fresh. Nothing for Halcyon runs in the cluster.

## User stories
1. As a visitor, I want the guest demo to show the same Halcyon Pay story as today, so that the demo link still answers its three questions.
2. As a visitor, I want the guest demo to show correct drift each day, so that the demo does not show false "missing" edges.
3. As the operator, I want no Halcyon pod, Job, or CronJob in the cluster, so that the node has more free memory.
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
- **BR-4**: The self-tenant pipeline drops each span of the gateway with `uri`, `http.url`, `http.route`, or `url.path` that contains `/api/otlp`. The Grafana Cloud pipeline of plan 039 keeps these spans.
- **BR-5**: The Cartogra tenant moves to the Enterprise plan (the highest tier) with SQL that the operator gets in the chat. No screen changes a plan. Enterprise gives 100 spans/s, so no Intake Limit override is necessary. No other tenant changes.
- **BR-6**: The namespace `cartogra` has the label `cartogra.io/tenant-id=<id of the Cartogra tenant>`. The operator sets it after the sign-up, and `cluster-setup.yaml` documents it. The ServiceAccount `cartogra-reader` (namespace `cartogra`) with get, list, and watch on namespaces, services, and endpoints gives the token of the cluster connection.
- **BR-7**: The operator configures the Cartogra tenant through the screens, like a customer, with the steps of the runbook (`deployment.md` section 16): sign-up, teams, owners, the SCM connection, the cluster connection, the `spans:write` key, the `ci:check` key, the declared dependencies, and the spec paths with their services. No SQL writes the catalog of this tenant.
- **BR-8**: The runbook lists the declared dependencies of Cartogra's real calls (HTTP, Kafka, Postgres, Valkey) as a table. The operator adds each one on the screen.
- **BR-9**: The workflow `contract-check.yml` runs on each pull request that changes `docs/api/*.openapi.yaml`. For each changed spec with a service, it runs `ci-extensions/github-action` with the secret `CARTOGRA_CI_KEY` (scope `ci:check`). With the label `breaking-change-approved`, it sets `fail-on-breaking: false`, so the report shows and the job passes.
- **BR-10**: The operator purges the old Halcyon tenant with SQL that the orchestrator gives in the chat at the cutover (T12). No purge file is in the repository. The Valkey keys with the prefix `tenant:<id>:` are deleted too.
- **BR-11**: The guest tenant keeps the fixed id `a0000000-0000-4000-8000-00000000ca1c` and the name "Halcyon Pay". `GUEST_TENANT_ID` does not change. `infra/k8s/guest-demo.sql` creates the tenant (plan `business`, public sandbox) with no user. Production sets no `BOOTSTRAP_*` variable.
- **BR-12**: `guest-demo.sql` writes the data of the old `seed-data.json` with fixed ids: the 21 services, the 5 teams, the owners, the tiers, the 43 declared edges, the observed edges of the active calls, the 2 contract versions of `ledger-service`, the contract consumers, and the unresolved `stripe-gateway`. It writes the copies of the services in topology (`graph_nodes`) and contract (`services`) too, and refreshes the graph view.
- **BR-13**: Each run of `guest-demo.sql` sets `last_seen_at` of the observed edges and of `stripe-gateway` to now. The declared edges get a `created_at` 30 days in the past on the first run. Thus the drift sweep shows only the drift cases of the old seed: the one "missing" call `loyalty-service → fx-service`.
- **BR-14**: `guest-demo.sql` is idempotent. A second run adds no row and changes only the times of BR-13. It changes no row of another tenant.
- **BR-15**: At the end, `guest-demo.sql` prints the counts: services, teams, declared edges, observed edges, and contract versions.
- **BR-16**: The workflow `guest-demo.yml` runs `guest-demo.sql` each day and on `workflow_dispatch`, in the `guest-demo` environment (no required reviewers, branch `main` only), with `kubectl exec` into `postgres-0` and the secret `KUBECONFIG`. A failed run sends the GitHub email of a failed workflow.
- **BR-17**: After this plan, no Halcyon object exists in the cluster: no namespace `halcyon-system` or `halcyon-pay`, no `halcyon` release, no sealed Halcyon secret, and no `halcyon` image. `deploy.yml`, `images.yml`, and `helm.yml` have no Halcyon step.
- **BR-18**: These are deleted: all of `seed/halcyon-pay`, `infra/helm/halcyon`, the sealed Halcyon secrets, and the `halcyon-seed` job of `ci.yml`. The mirror `Halcyon-cartogra/ledger-service` on GitHub stays for the Action test of 5.6.
- **BR-19**: The operator deletes the 21 Azure DevOps repos by hand, after the purge. The runbook lists them.
- **BR-20**: Production uses the default `TOPOLOGY_DRIFT_MISSING_AFTER` (`P7D`). The override `PT1H` is removed, because it needed the continuous Halcyon traffic.
- **BR-22**: When signup is off, the login page keeps the GitHub and Google buttons for login only, with the labels "Sign in with GitHub" and "Sign in with Google". The backend already refuses a new OAuth account (`signup_disabled`).
- **BR-23** (monorepo services): An admin keeps a list of monorepo services in Settings → SCM. Each row has a repository (`owner/name`, as the SCM gives it), a folder, a service name, and an optional spec file. `GET` and `PUT /api/v1/ingestion/monorepo-services` read and replace the list (`PUT` is admin only, audited `monorepo_services.updated`). Rules, else 400 `VALIDATION_ERROR`:
  - a folder and a spec file are relative, with no `..`, no glob character, and at most 256 characters
  - a service name has 1 to 128 characters, and is unique in the list (not case-sensitive)
  - a pair of repository and folder is unique in the list
  - the list has at most 50 rows
- **BR-24**: When the sync reads a repository that has rows, it emits one `service.discovered` for each row, and none for the repository. The external id is `<repository>#<folder>`, the name is the service name of the row, and the tech stack comes from the files of that folder. A repository with no rows works as before.
- **BR-25**: The owner of a folder service comes from the CODEOWNERS rules that match the folder, with the same team rules as a repository (`ownership.resolved` with the external id of the row).
- **BR-26**: The spec of a folder service is its spec file when the row has one. Else, the sync probes the spec paths of the tenant inside the folder (first hit wins). The `spec.discovered` of that spec has the external id of the row as its repository key, so Contract links it to the folder service with the rules of 5.8. Contract does not change.
- **BR-27**: A folder service with the name of a k8s service merges with it, with the existing name rule of Registry discovery. Thus `gateway` from the folder `services/gateway` and `gateway` from the namespace `cartogra` are one catalog row.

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

### S-4: A monorepo gives one service, owner, and contract to each folder (BR-23 to BR-27)
- Given a tenant with the k8s service `registry`, and one repository `halcyon/platform` with the folders `services/registry` and `frontend`, a CODEOWNERS rule `/services/registry/ @halcyon/core`, and the file `docs/api/registry.openapi.yaml`
- And the monorepo services `halcyon/platform` + `services/registry` → `registry` (spec `docs/api/registry.openapi.yaml`), and `halcyon/platform` + `frontend` → `web`
- When the sync of that repository runs
- Then the catalog has `registry` (one row, merged with the k8s service) and `web`, and no service `platform`
- And `registry` has the owner `core` and a contract with version 1 from discovery

### S-9: The monorepo services are validated and saved (BR-23)
- Given an admin on Settings → SCM
- When the admin adds the row `halcyon/platform`, `services/registry`, `registry`, `docs/api/registry.openapi.yaml`, and saves
- Then a reload shows the row
- And a second row with the service `Registry` gives a validation error

### S-5: A breaking spec change blocks the PR (BR-9)
- Given a pull request that removes a path from `docs/api/registry.openapi.yaml`
- When `contract-check.yml` runs
- Then the job fails and names the breaking change
- And with the label `breaking-change-approved`, the job passes and still shows the report

### S-6: (removed: no purge file, see BR-10)

### S-7: The SQL makes the static demo (BR-11 to BR-15)
- Given the dev Postgres, with approval
- When `guest-demo.sql` runs two times
- Then the counts are 21 services, 5 teams, 43 declared edges, and 2 contract versions, and the second run adds no row

### S-8: The daily run keeps the drift correct (BR-16)
- Given production after the first run
- When 8 days pass with the daily workflow
- Then the drift list shows only `MISSING loyalty-service → fx-service`

## Decisions
- **The k8s watch, not SCM, discovers Cartogra.** SCM discovery makes one service for each repository, and Cartogra is one monorepo.
- **A temporary SQL file, not a script or a new API key scope.** No change to the API Key Allowlist and no new security review. The file is deleted after its one run.
- **The daily SQL in GitHub Actions, not a CronJob.** By the user's decision: nothing for Halcyon runs in the cluster, and the demo is SQL only.
- **Purge and create again, not a change of source in place.** By the user's decision. The guest tenant then has no history of discovery events.
- **`self-tenant.yml` is a separate config file from `grafana-cloud.yml`.** Each one can be off by itself, for example when a Grafana Cloud token is not yet set.

## Test seams
- 8.9: an in-memory OTel span exporter in the service tests (S-1), and the Testcontainers ITs for Kafka (S-2). Testcontainers ITs do not need approval.
- The collector config: `otelcol-contrib validate`, with approval. S-3 is a runbook check on production after the deploy.
- Ingestion and Contract: ITs with Testcontainers for S-4 (T16, T17). The frontend: vitest and the e2e for S-9 (T18).
- `guest-demo.sql`: runs against the dev Postgres (S-7), with approval.

## E2E coverage
A new e2e `settings-monorepo-services.spec.ts` covers S-9: a row saved and seen after a reload, and the duplicate error. No other UI change needs a new e2e. `guest-demo.spec.ts` makes its own tenant with SQL and does not depend on Halcyon. Run the full e2e suite one time after T10, because Halcyon fixtures are removed. Check what runs on port 8080 first.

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
- Test: `DependencyEventConsumerIT.producerAndConsumerSpansExist` passes.
- Done when: The IT passes, and the other Kafka ITs still pass.

### T3: Copy the self-telemetry spans to the Cartogra tenant
- Implements: BR-3, BR-4, S-3
- Module: `infra/helm`, `infra/docker-compose`
- Files: `infra/helm/cartogra/charts/collector/files/self-tenant.yml`, `infra/helm/cartogra/charts/collector/templates/app.yaml`, `infra/helm/cartogra/charts/collector/values.yaml`, `infra/helm/cartogra/values-production.yaml`
- Depends on: plan 039 T2
- Change: Write the file of BR-3 with a `filter` processor for BR-4. Load it with a third `--config` when `selfTenant.enabled` is true. Add the key `cartogra-spans-key` to the Secret `collector`.
- Test: `helm lint`, `helm template` with production values, and with approval `otelcol-contrib validate`. S-3 is a runbook check that the user runs after the deploy.
- Done when: All pass.

### T4: Give the k8s watch a reader for the namespace cartogra
- Implements: BR-6
- Module: `infra/k8s`
- Files: `infra/k8s/cluster-setup.yaml`
- Depends on: none
- Change: Add the ServiceAccount `cartogra-reader`, its token Secret, its ClusterRole, and its ClusterRoleBinding. Add a comment on the namespace `cartogra` about the label of BR-6.
- Test: `kubeconform -strict -summary infra/k8s/cluster-setup.yaml`.
- Done when: `kubeconform` passes.

### T5: Write the runbook for the Cartogra tenant as a customer
- Implements: BR-5, BR-7, BR-8
- Module: `docs`
- Files: `docs/runbooks/deployment.md`
- Depends on: T16 to T18
- Change: Write section 16 as numbered screen steps and whole commands: sign-up, the plan change (SQL from the chat), teams, owners, the GitHub SCM connection with the spec paths and their services, the cluster connection, the OTLP key in the Secret `collector`, the `ci:check` key, and the table of declared dependencies of BR-8.
- Test: `bash -n` passes on each command block, and the section has no SQL.
- Done when: Both pass.

### T6: Run the contract check on Cartogra's own PRs
- Implements: BR-9, S-5
- Module: `.github`
- Files: `.github/workflows/contract-check.yml`
- Depends on: none
- Change: Write the workflow of BR-9 with a matrix of the changed specs. Pin each action by its SHA.
- Test: `actionlint .github/workflows/contract-check.yml`.
- Done when: `actionlint` passes. S-5 is checked on a real PR in T12.

### T7: (removed: no purge file, see BR-10)

### T8: Write the guest demo SQL and delete the Halcyon seed
- Implements: BR-11 to BR-15, BR-18, S-7
- Module: `infra/k8s`, `seed/halcyon-pay`
- Files: `infra/k8s/guest-demo.sql`, `seed/halcyon-pay/**` (deleted), `.github/workflows/ci.yml`, `.claude/project.md`
- Depends on: none
- Change: Generate `guest-demo.sql` one time from `seed-data.json` (the generator is not committed). Then delete `seed/halcyon-pay`, the `halcyon-seed` job of `ci.yml`, and the Halcyon final check of `.claude/project.md`.
- Test: with approval, S-7 on the dev Postgres.
- Done when: S-7 passes.

### T9: Run the guest demo SQL each day
- Implements: BR-16
- Module: `.github`
- Files: `.github/workflows/guest-demo.yml`
- Depends on: T8
- Change: Write the workflow of BR-16. Pin each action by its SHA.
- Test: `actionlint .github/workflows/guest-demo.yml`.
- Done when: `actionlint` passes.

### T10: Remove the Halcyon workloads from the repo
- Implements: BR-17, BR-18
- Module: `infra`, `.github`
- Files: `infra/helm/halcyon/**`, `infra/k8s/cluster-setup.yaml`, `infra/k8s/sealed/*halcyon*`, `infra/helm/cartogra/values-production.yaml`, `.github/workflows/deploy.yml`, `.github/workflows/images.yml`, `.github/workflows/helm.yml`, `.github/workflows/ci.yml`, `.claude/rules/infra.md`
- Depends on: T8
- Change: Delete the chart, the namespaces `halcyon-system` and `halcyon-pay`, and the sealed Halcyon secrets. Remove the Halcyon steps, the image, and the variable `HALCYON_GITHUB_ORG`. In `values-production.yaml`, rename the anchor to `guestTenantId`, remove the `BOOTSTRAP_*` variables, and remove the `PT1H` override (BR-20). Keep the `halcyon-seed` CI job for typecheck and test only. Remove the Halcyon namespaces from the namespace list of `infra.md`.
- Test: `helm lint infra/helm/cartogra`, `actionlint` on the changed workflows, `kubeconform -strict -summary infra/k8s/cluster-setup.yaml`, and `! rg -n -i 'halcyon' infra/helm .github/workflows/deploy.yml .github/workflows/images.yml`.
- Done when: All pass.

### T11: Write the runbook commands for the operator steps
- Implements: BR-5, BR-6, BR-10, BR-16, BR-19, BR-21
- Module: `docs`
- Files: `docs/runbooks/deployment.md`
- Depends on: T3 to T10
- Change: Write numbered whole commands (with `cd`, exports, and flags) for these steps:
  1. Delete the SCM connection and the cluster connection of the Halcyon tenant.
  2. Purge the Halcyon tenant with the SQL from the chat (BR-10). The runbook names the step, with no SQL.
  3. Uninstall the release `halcyon` and delete the two Halcyon namespaces.
  4. Run `guest-demo.sql`, then run the workflow `guest-demo.yml` one time by hand.
  6. Delete the 21 Azure DevOps repos by hand. The runbook lists them.
  7. Turn signup on, sign up the Cartogra tenant, and turn signup off. The SQL override of BR-5 comes from the chat.
  8. Apply `cluster-setup.yaml`, label the namespace `cartogra`, and add the cluster connection with the `cartogra-reader` token.
  9. Create a `spans:write` key, and add it to the Secret `collector` as `cartogra-spans-key`.
  10. Create a `ci:check` key, and store it as `CARTOGRA_CI_KEY`.
  11. Configure the Cartogra tenant through the screens (section 16).

  No command prints a key, a token, or a password.
- Test: `guest-demo.sql` exists, no other SQL is in the runbook, and `bash -n` passes on each command block.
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
- Files: `docs/roadmap.md`, `seed/halcyon-pay/README.md`, `services/ingestion/CONTEXT.md` (if it names Halcyon), `.claude/project.md` (if it names the Halcyon commands)
- Depends on: T10
- Change: Mark 8.9 as done in this branch. Change the text of 3.2 and 4.3 to the static guest demo. Write the new decision: no Halcyon workload in the cluster. Do not change the published posts in `docs/bip/`.
- Test: `rg -n 'halcyon repos|halcyon manifests|halcyon drift|halcyon bootstrap' docs .claude seed` gives no match outside `plans/` and `docs/bip/`.
- Done when: The search passes.

### T14: Label the OAuth buttons for login only when signup is off
- Implements: BR-22
- Module: `frontend`
- Files: `frontend/src/routes/login.tsx`, its unit test
- Depends on: none
- Change: When `features.signupEnabled` is false, the buttons say "Sign in with GitHub" and "Sign in with Google". When it is true, they keep "Continue with GitHub" and "Continue with Google". The buttons stay, so that a user with an OAuth account can still log in.
- Test: `login.test.tsx › labels the OAuth buttons for login only when signup is off` and `login.test.tsx › keeps the continue labels when signup is on`.
- Done when: The tests, `pnpm lint`, and `pnpm typecheck` pass.

### T16: Discover the services of a monorepo in Ingestion
- Implements: BR-23 to BR-27, S-4
- Module: `services/ingestion`
- Files: a new migration `V0NN__monorepo_services.sql` (table with `tenant_id`, RLS), new `domain/MonorepoService*.java`, new `api/MonorepoServiceController.java` and its DTOs, a new repository and its Jdbc implementation, `domain/SyncExecutionService.java`, `domain/SpecDiscoverer.java`, the tech-stack detector, the CODEOWNERS matcher, `domain/IngestionAuditRecorder.java`, `docs/api/ingestion.openapi.yaml`, `services/ingestion/CONTEXT.md`
- Depends on: none
- Change: Store and validate the rows (BR-23). In the sync, emit the folder services, their owners, and their specs (BR-24 to BR-26). The gateway route `/api/v1/ingestion/**` already covers the new endpoint.
- Test: unit tests of the validation, of the CODEOWNERS match for a folder, and of the spec choice; ITs `MonorepoServiceControllerIT › saves, returns, and validates the rows` and `SyncWorkerIT › a monorepo emits one service, owner, and spec per folder`. Registry and Contract ITs are not necessary (no change), but the S-4 merge rule is covered by the existing `RegistryServiceDiscoveryConsumerIT`.
- Done when: The tests and `./gradlew :services:ingestion:build` pass.

### T17: (removed: Contract does not change, see BR-26)

### T18: Add the Monorepo services card to Settings → SCM
- Implements: BR-23, S-9
- Module: `frontend`
- Files: a new `frontend/src/components/MonorepoServicesCard.tsx`, its test, a hook, `frontend/src/routes/_authenticated/settings.scm.tsx`, a new `frontend/e2e/settings-monorepo-services.spec.ts`
- Depends on: T16
- Change: A card with a table of rows (repository, folder, service, spec file), add and remove row buttons, and Save. Admins edit; other roles read. Show the server validation errors.
- Test: `MonorepoServicesCard.test.tsx › saves the rows` and `› shows the duplicate service error`; the e2e of S-9.
- Done when: The tests, lint, and typecheck pass.

## Acceptance criteria
- **AC-1**: An IT finds a CLIENT span with `server.address` (S-1), and an IT finds PRODUCER and CONSUMER spans (S-2).
- **AC-2**: On production, the Cartogra tenant shows its services from the k8s watch, and observed edges such as `gateway → registry`.
- **AC-3**: No span of `/api/otlp` is in the Cartogra tenant, and its span rate does not grow without traffic (S-3).
- **AC-4**: After the purge and `guest-demo.sql`, the guest demo shows 21 services, 43 declared edges, 2 cycles, 1 god service, and the unresolved `stripe-gateway` (S-7).
- **AC-5**: The daily `guest-demo.yml` is green, and after 8 days there is no false "missing" drift (S-8).
- **AC-6**: The namespaces `halcyon-system` and `halcyon-pay` do not exist, and `deploy.yml` has no Halcyon step (BR-17).
- **AC-7**: A Cartogra PR with a breaking spec change fails the check, and the label lets it pass (S-5).
- **AC-8**: In the Cartogra tenant, the monorepo rows give one catalog row each for `gateway`, `registry`, `topology`, `contract`, `ingestion`, and `frontend` (merged with the k8s services), with their CODEOWNERS owners, and the five specs of `docs/api/` as contracts from discovery (S-4).

## Out of scope
- An API key scope for catalog writes.
- Automatic detection of the folders of a monorepo. The admin lists them (BR-23).
- The removal of a folder service when its row is removed. The service stays, as an SCM service stays today.
- A change to the Halcyon posts in `docs/bip/`.
- Endpoint-level consumers (6.6).

## Notes
- GitHub turns off a scheduled workflow after 60 days with no commit to the repository. The heartbeat of BR-16 sends an email when that happens.
- The k8s watch also discovers `postgres`, `kafka`, `valkey`, `collector`, and `frontend` as services. The runbook table declares the edges to `postgres` and `valkey`. Kafka edges go from the producer to the consumer, not to the broker. The SCM sync also gives the service `cartogra` for the repository.
- With `missing-after = P7D`, one run of the SQL keeps the drift correct for 7 days. The daily run gives a margin of 6 days.

## Changes during execution
- 2026-12-03: T11 writes runbook commands, not a wizard script (BR-21). Reason: the user runs each production command, and wants no `.sh` file.
- 2026-12-03: Signup stays off. The operator turns it on only for the sign-up of the Cartogra tenant (BR-21). Reason: production has `SIGNUP_ENABLED=false`.
- 2026-12-03: `create-guest-tenant.sql` creates the guest tenant, and the `BOOTSTRAP_*` variables are removed from production. `pnpm halcyon reset` is removed, and the reset is four runbook commands (BR-11, BR-14). Reason: the user runs all tenant changes as SQL. A pnpm script cannot restart the gateway.
- 2026-12-03: Production uses `P7D`, and `verify` skips the "missing" drift while the declared edges are less than 7 days old (BR-15, BR-20). Reason: `PT1H` with a daily burst gives false "missing" drift.
- 2026-12-03: Added T14 and BR-22. Reason: signup is off in production, and the user wants the OAuth buttons to show that they are for login only. Hidden buttons would lock out the users with an OAuth account.
- 2026-12-03: T1 added `ServerAddressObservationConvention` in `shared/web`. Reason: the default `RestClient` observation of Spring 7 does not emit `server.address`, and S-1 and the topology span parser need it.
- 2026-12-03: All Halcyon code goes away, also `seed/halcyon-pay`. The guest demo is one SQL file, `guest-demo.sql`, that a daily workflow runs again (BR-11 to BR-16, BR-18, T8, T9). `create-guest-tenant.sql` is merged into it. Reason: the user wants no Halcyon code, and only SQL for the demo. This replaces the earlier changes about `pnpm halcyon reset`, `burst`, and `verify`.
- 2026-12-03: S-2 names `DependencyEventConsumerIT`. Reason: the IT of the `dependency.changed` consumer has that name. The CONSUMER span gets `messaging.destination.name` from a custom listener convention, because Spring Kafka puts the topic in `messaging.source.name` and the topology parser reads only `messaging.destination.name`.
- 2026-12-03: T1 adds `spring-boot-starter-restclient` to the services. Reason: Spring Boot 4 gives the `RestClient.Builder` bean only from that module.
- 2026-12-03: Only `guest-demo.sql` stays as a SQL file in the repository. The self catalog is the temporary `cartogra-self.sql` (T5, BR-7, BR-8, S-4, AC-8), and T15 deletes it after the run. `purge-tenant.sql` and `test-self-tenant.sh` are removed: the purge SQL and the BR-5 override come in the chat at the cutover, and S-3 is a runbook check (BR-10, T3, T7, T11). Reason: the user wants no SQL file other than the demo creator, and no test script.
- 2026-12-03: `OutboxRelay` makes the stored `traceparent` the parent of its PRODUCER span, and `OutboxRelayIT` compares the trace id, not the full header (BR-2, T2). Reason: the Kafka observation of T2 replaced the stored trace with a new one, and the link to the request was lost.
- 2026-12-03: `guest-demo.sql` writes only `plan_id` to `registry.tenants`. Reason: the column `plan` does not exist in the current schema (found by S-7 on the dev Postgres).
- 2026-12-03: The Cartogra tenant is configured through the screens like a customer (BR-7, BR-8, T5). `cartogra-self.sql` and T15 are removed. The plan change to Enterprise is the only SQL, and it replaces the Intake Limit override (BR-5). Monorepo spec paths are added (BR-23 to BR-27, S-4, S-9, T16 to T18, AC-8). Reason: the user wants Cartogra to use the product as a real customer, and discovery could link only one spec of the one repository.
- 2026-12-03: The monorepo story is "monorepo services": a row of repository, folder, service, and spec file gives one service, owner, and contract for each folder (BR-23 to BR-27, S-4, S-9, T16, T18, AC-8). T17 is removed, because Contract resolves the spec by the external id of the folder. Reason: the user wants the monorepo to identify the services too, not only the specs.
- 2026-12-03: T4 and T10 use `kubeconform -strict` in place of `kubectl apply --dry-run=client`. The kubectl dry run needs a cluster, and the only cluster is production.
- 2026-12-07: `guest-demo.yml` uses the environment `guest-demo`, not `production` (BR-16, AC-5). Reason: the required reviewers of `production` held the scheduled runs of 2026-12-05 and 2026-12-06, and GitHub cancelled them.
- 2026-12-07: The BR-4 filter also reads `uri` and `http.url` (AC-3). Reason: Spring Boot writes these names, not `http.route` and `url.path`, so the filter dropped no intake span. The spans that the intake makes later (Kafka, topology) still come back at a constant rate.
