# 038 — Phase 5 gate (issue #139)

Branch: `chore/phase-5-gate`, from `origin/main` at `a1217d0`. Plan: [plan.md](./plan.md).
Runs: `/impeccable audit`, `/impeccable critique`, `/improve`, `mattpocock-skills:codebase-design`.

## Yes log (BR-12)

| Date | Step | Yes for |
|---|---|---|
| 2026-12-02 | T2 | Close #131 with a comment to plan 025. Replace the gate list of #139. |
| 2026-12-02 | T4 | Open 2 PRs on `Halcyon-cartogra/ledger-service`, then close both unmerged and delete the branches. |
| 2026-12-02 | T5 | `pnpm halcyon verify` against cartogra.dev and one read-only `kafka-topics --list` with `~/.kube/cartogra-demo`, this run only. |
| 2026-12-02 | T12 | Tick the 14 boxes of #139. Done: 14 of 14 ticked. |

## Gate evidence

Tests: one Gradle run on 2026-12-02, `--rerun`, Testcontainers. Result: BUILD SUCCESSFUL, 101 tests, 0 failures, 0 skipped.

| # | Gate item | Evidence | Result |
|---|---|---|---|
| 1 | A PR with a breaking change fails the GitHub Action; a compatible change passes | Live: see "Live Action proof" (T4). The other breaking classes: item 3 (golden tests). | pass |
| 2 | Key scopes enforced, keys hashed at rest, revoke at once | `ApiKeyAuthIT` (12 tests, with `keyWithoutTheScopeIsForbidden`, `revokeWorksOnTheNextRequest`, `revokedKeyIsUnauthorized`); `JdbcApiKeyRepositoryIT` (7); `ApiKeyCrudIT` (7, with `createReturnsTheKeyOnceAndStoresOnlyTheHash`). `ApiKeyAuthenticator.java:14`: "There is no cache, so a revoke works on the next request." | pass |
| 3 | Golden diff tests: compatible and breaking pairs, request and response directions | `BreakingChangeEngineGoldenTest` (28 tests, one for each folder in `services/contract/src/test/resources/compat/`) | pass |
| 4 | The CI check names consumers from edges; `dependency.removed` drops one | `ContractCheckIT` (10, with `breakingByName`: 12 consumers); `DependencyEventConsumerIT` (9, with `removedDropsTheConsumerAndALateReplayCannotBringItBack`) | pass |
| 5 | Slack log with retry and backoff; the failure is recorded | `WebhookNotificationSenderIT` (2: `retriesBackoffAndWritesAttempts`, `unauthorizedResponseFailsWithoutRetry`) | pass |
| 6 | Discovery skips only a spec equal to the last spec for the file | `SpecDiscoveredConsumerIT` (14, with `theSameSpecSentAgainChangesNothing`, `aRevertToAnOlderSpecPublishesItAgainAsVersionThree`) | pass |
| 7 | A deleted service soft-deletes its contract | `ServiceEventConsumerIT` (5, with `serviceDeletedSoftDeletesContractAndBlocksLaterWrites`, `replayedDeleteChangesNothingAndAuditsOnce`) | pass |
| 8 | OTLP intake: 401, 403, tenant from the key | `OtlpIntakeIT` (7, with `writesMinimisedRecordWithKeyTenant`, `refusesWrongCredentials`). Prod: see T5. | pass |
| 9 | `MOCK_CONTRACTS` is deleted | `grep -rn MOCK_CONTRACTS frontend/src`: no match. No `mock-data*` file in `frontend/src`. | pass |
| 10 | One topic for each entity; the per-event registry topics do not exist | Repo: `git grep -nE "registry\.(service\.(registered\|updated\|deleted)\|team\.(created\|updated\|deleted))" -- . ':!plans/' ':!docs/bip/'`: no match. Prod: see T5. | pass |

## Live Action proof (T4)

Mirror `Halcyon-cartogra/ledger-service`, workflow `cartogra-check.yml` (`allanweber/cartogra-contract-check@v1`, `fail-on-breaking: true`), baseline on cartogra.dev. Both runs at 2026-12-02 11:32 UTC.

| PR | Change | Run | Result | Job output |
|---|---|---|---|---|
| [#2](https://github.com/Halcyon-cartogra/ledger-service/pull/2) | Remove `GET /ledgers/{id}/history` | [46872125863](https://github.com/Halcyon-cartogra/ledger-service/actions/runs/46872125863/job/143428746074) | fail | `ledger-service has 1 breaking change and 12 affected consumers` |
| [#3](https://github.com/Halcyon-cartogra/ledger-service/pull/3) | Add `GET /ledgers/{id}/entries` | [46872131202](https://github.com/Halcyon-cartogra/ledger-service/actions/runs/46872131202/job/143428763381) | pass | `ledger-service is compatible (1 change).` |

Both PRs are closed unmerged. The branches `gate/breaking-remove-history` and `gate/compatible-add-entries` are deleted. The mirror has the branches `main` and `allanweber-patch-1` only.

## Production checks (T5)

### `pnpm halcyon verify` against cartogra.dev

Run on 2026-12-02 after the T4 runs. Exit code 1: 22 PASS, 1 FAIL.

- PASS `declared calls observed from spans` (the 5.9 check), `2 kafka edges observed`, `1 db edges observed`.
- PASS `CI check of ledger-service lists 12 affected consumers`, `CI check key revoked`.
- FAIL `ledger-service re-publishing latest spec stores nothing` (`seed/halcyon-pay/src/verify.ts:182`). Before the check, the load printed: "ledger-service is at the breaking version v3 (1.2.0)".

Cause of the FAIL: a bug in the seed, not in the product. The seed decides "at the breaking version" from the label only (`seed/halcyon-pay/src/load.ts:132`, `src/verify.ts:146`). Mirror PR #1 (the 5.6 proof, merged) also has the label `1.2.0`, so discovery made v3 from the mirror spec. The verify then sent the breaking spec of the seed, which is different from v3. Thus the verify probably stored a new ledger-service version on prod. The user did not allow a GET to confirm it. The T4 PRs did not cause the FAIL: discovery reads the default branch only, and both runs ended before the verify. Decision of the user (2026-12-02): the 5.9 Halcyon line is ✅, and the seed bug goes to the T11 triage.

### Topic list of the prod broker

`kubectl -n cartogra exec kafka-0 -- kafka-topics --bootstrap-server localhost:9092 --list`, read-only:

```
__consumer_offsets
cartogra.ingestion.ownership.resolved
cartogra.ingestion.service.changed
cartogra.ingestion.spec.discovered
cartogra.ingestion.sync.completed
cartogra.observability.spans
cartogra.observability.spans.dlq
cartogra.platform.audit.recorded
cartogra.registry.service.changed
cartogra.registry.sync.command
cartogra.registry.team.changed
cartogra.topology.dependency.changed
```

No `cartogra.registry.service.{registered,updated,deleted}` or `cartogra.registry.team.{created,updated,deleted}` topic exists.

## E2E of the phase screens (T7)

On 2026-12-02, I checked port 8080 first: no process used it. The dev server came from `./gradlew bootRun` on the local Docker Compose infra. Command: `pnpm exec playwright test e2e/contracts.spec.ts e2e/api-keys.spec.ts e2e/otel-intake.spec.ts`. Result: 6 passed (40.2 s).

## `codebase-design`: architecture candidates (T10)

Scope: `services/contract`, `services/gateway`, `services/registry`, `services/topology`, `services/ingestion`, and the Phase 5 frontend files. Read-only.

| # | Candidate | Evidence | Strength | Proposed status |
|---|---|---|---|---|
| A1 | One deep module for the delivery of a breaking notification. Today two callers each start a virtual thread, call `TenantContext.runAs`, and catch and log the failure. Only `ContractService` waits for the commit. | `ContractCheckService.java:82-92`, `ContractService.java:152-187` | medium: two callers, and a third trigger (for example a deployed version, 7.8) would copy the code again | next-phase |
| A2 | The spec discovery writes through the package-private `createInTx` and `publishInTx` of `ContractService`. These methods have no role check. The seam is visible only as a Javadoc note, so a new caller in the package can skip `@PreAuthorize`. | `ContractService.java:110-150`, `SpecDiscoveryService.java:142-146` | medium | next-phase: move them to a `ContractWriter` module that discovery and `ContractService` both call, with the system actor in its interface |
| A3 | One API-key component for a scope. `OtelIntakeDialog` repeats the key table, the revoke confirm, and the create dialog of the API keys page. | `OtelIntakeDialog.tsx:34-195`, `settings.api-keys.tsx:43-70` | medium: two copies, one change to the key columns needs two edits | next-phase |
| A4 | One shared Resend adapter for gateway and contract | `gateway/.../ResendEmailSender.java`, `contract/.../ResendEmailSender.java` | weak: the two adapters have different jobs (OTP mail with no log; a notification with a log row and timeouts). Only the HTTP call is the same. | won't-do |
| A5 | The OTLP intake pipeline (`OtlpRequestDecoder` → `OtlpSpanSanitizer` → `OtlpSpanRecordWriter`) behind `OtlpIntakeService.accept` | `OtlpIntakeController.java` calls only `service.accept` | none: already deep, and each step has its own test | won't-do (no change) |
| A6 | `BreakingChangeEngine` (586 lines) behind `compare(baseline, candidate)` | 28 golden tests through this one interface | none: already deep | won't-do (no change) |

## `/impeccable audit` and `/impeccable critique` (T8)

Screens: contract list, contract detail, version timeline, diff, consumers, API keys, notification settings, SCM Configuration probe paths, and the OpenTelemetry card. The detector (`impeccable detect`, 16 files) found 0 issues. I did not run a rendered scan, because each screen needs a login. I did the code-level audit and the critique from the source.

Audit scores (0 to 4): accessibility 3, performance 3, theming 4, responsive 3, implementation integrity: pass. Status uses an icon and a text label (`CompatibilityBadge`), not color only. Each screen has a `Skeleton` state and an `Alert` state with a trace id. Each destructive action uses `ConfirmDialog`. The backend masks the destinations (`contract-types.ts:98`).

| # | Finding | Source | Sev | Evidence | Proposed triage |
|---|---|---|---|---|---|
| U1 | The diff gives the added, removed, and changed state only by color, because the `+`/`-` markers have `aria-hidden`. A screen reader reads the old line and the new line with no state (WCAG 1.3.1). | audit | P2 | `SideBySideDiff.tsx:5-24`, `:51`, `:62` | fix-now (S): give each changed cell a `sr-only` "removed" or "added" text |
| U2 | The diff shows all unchanged lines. With a long spec, the operator must scroll to find the 1 or 2 changed lines. Add a collapse of the long unchanged runs. | critique | P2 | `SideBySideDiff.tsx:42` maps all `lines` | next-phase |
| U3 | The contract list does not show the consumer count or the owner team. Thus the list does not help with "is this change safe" or "who owns it" (principles 1 and 4). | critique | P2 | `contracts.index.tsx:101-106` (4 columns) | next-phase |
| U4 | The empty state "No contracts yet." gives no next step, for example "Add an `openapi.yaml`, or add a probe path in Settings → SCM Configuration". | critique | P3 | `contracts.index.tsx:141` | next-phase |
| U5 | The contract list uses a raw table without TanStack Table. `frontend.md` gives TanStack Table for tables, and the API keys page uses it. | audit | P3 | `contracts.index.tsx:100` | next-phase |
| U6 | "Unknown service" shows the first 8 characters of the service id. The rule about truncation applies to PII and user ids, and a service id is neither. | audit | P3 | `contracts.index.tsx:119`, `contracts.$contractId.tsx:43`, `ContractConsumers.tsx:57` | won't-do |
| U7 | `OtelIntakeDialog` repeats the key table of the API keys page. See A3. | audit | P3 | A3 | (see A3) |

## `/improve`: findings (T9)

Scope: the Phase 5 changes, `git diff be090f7^..HEAD -- services shared frontend/src frontend/e2e`, at the standard effort level. Two read-only audit agents did the work: one for backend correctness, security, and performance, and one for frontend correctness, tests, and debt. I opened the cited code of each row myself.

| # | Finding | Category | Sev | Effort | Evidence | Proposed triage |
|---|---|---|---|---|---|---|
| I1 | The webhook SSRF check resolves the host, and then the HTTP client resolves it again. A DNS rebind skips the check. The blocklist also does not include 100.64.0.0/10, 198.18.0.0/15, or `64:ff9b::/96`. The test endpoint returns the status of each attempt. | security | high | M | `WebhookNotificationSender.java:67-72`, `:117-122` | next-phase: self sign-up is off, so only invited members can write rules. Pin the resolved IP and extend the blocklist. |
| I2 | A fan-out stops on an exception that is not a `RestClientException`, for example a `DataAccessException` or an `IllegalArgumentException` from `.uri()`. The PENDING row stays, the next destinations and rules are skipped, and `catch (Exception _)` logs no cause. | correctness | high | S | `WebhookNotificationSender.java:86`, `BreakingChangeNotifier.java:35-37`, `ContractCheckService.java:89`, `ContractService.java:175` | fix-now |
| I3 | A blocked destination is recorded as `NETWORK_ERROR` and is retried 3 times, with waits of 1 s and 2 s. | correctness | medium | S | `WebhookNotificationSender.java:67`, `:86` | fix-now: record `BLOCKED_DESTINATION`, with no retry |
| I4 | `POST /notification-rules/{id}/test` sends to all the destinations (Slack, Teams, and up to 20 emails) on the request thread, with up to 3 tries and DB writes for each. This breaks the rule "no query in a loop on a user-request path". | performance | medium | S to M | `NotificationRuleService.java:116-123`, `BreakingChangeNotifier.java:56-64` | next-phase: one try for each destination in a test, or an async test |
| I5 | The OTLP limits: 4 permits for each gateway and 2 for each tenant. A slow body holds a permit for 10 s. The IP bucket (20/s, burst 40) is lower than the Business and Enterprise plan limits (50/s, 100/s) for one collector IP. | performance | medium | M | `gateway application.yml:189-201`, `OtlpIntakeFilter.java:84-89` | next-phase (Phase 8 production hardening) |
| I6 | The notification text does not escape Slack or Teams markup (`<!channel>`, `<url\|label>`) from the service name and the spec paths, and it has no length limit. `BASE_URL` is set to `https://cartogra.dev` in the code. | security | medium | S | `BreakingChangeMessage.java:12`, `:38-52`, `:66` | next-phase |
| I7 | The API key lookup does not filter deleted tenants (`t.deleted_at IS NULL`). No code soft-deletes a tenant today. | security | low | S | `JdbcApiKeyRepository.java:30-37` | next-phase |
| I8 | The contract list calls Registry on each request while a name stays unresolved, because no negative result is kept. | performance | low | S | `ContractService.list` → `ServiceProjectionService.fillMissingNames` | next-phase |
| I9 | A failed Pause or Enable of a notification rule shows nothing: `toggleMutation` has no `onError`, and the card does not show its error. | correctness (UI) | high | S | `NotificationRuleCard.tsx:67-78`, `:169-177` | fix-now |
| I10 | The OpenTelemetry dialog lists revoked and expired keys with no status column, so a revoked key looks like an active key. | correctness (UI) | medium | S | `OtelIntakeDialog.tsx:41-56`; the API keys page has a status column (`settings.api-keys.tsx:61`) | fix-now |
| I11 | The notification rules list shows only 20 rules (`limit=20&offset=0`) and does not read `total`. | correctness (UI) | medium | S | `settings.notifications.tsx:46` | next-phase |
| I12 | The version timeline shows only the first 100 versions and gives no "load more". | correctness (UI) | low | S to M | `useContracts.ts:41` | next-phase |
| I13 | A failed "Show more" on the consumers replaces the loaded list with the `Alert`. | correctness (UI) | low | S | `ContractConsumers.tsx:27-34` | next-phase |
| I14 | The notification and spec path screens check roles directly and do not use `useCan` (4 copies). | debt | low | S to M | `settings.notifications.tsx:35-40`, `NotificationRuleCard.tsx:34-39`, `NotificationAttemptsCard.tsx:74-79`, `SpecPathsCard.tsx:41` | next-phase |
| I15 | The attempts query key is a copy of the rules prefix, and it is not built from `NOTIFICATION_RULES_QUERY_PREFIX`. | debt | low | S | `NotificationAttemptsCard.tsx:80` | won't-do: `queryClient.clear()` runs on each session change |
| I16 | No HTTP cross-tenant test for the notification rules. Only `RowLevelSecurityIT` covers the tables. | tests | medium | S | `NotificationRuleControllerIT.java` uses one tenant | next-phase |
| I17 | No e2e test for the notification settings. The Phase 5 specs test only the happy paths. | tests | medium | M | `frontend/e2e/` | next-phase |
| I18 | The Halcyon seed decides "at the breaking version" from the label `1.2.0` only. Mirror PR #1 uses the same label, so `pnpm halcyon verify` fails on cartogra.dev and stores a new version (see T5). | correctness (seed) | medium | S | `seed/halcyon-pay/src/load.ts:132`, `src/verify.ts:146` | fix-now: compare the spec hash and not the label. Test with the seed unit tests. Do not run on prod. |

Rejected after the vetting:
- "Service ids are truncated in the UI". The rule covers PII and user ids only. See U6.
- "Rule writes must be admin-only". Plan 036 BR-5 gives `CAN_WRITE` on purpose.

## Triage of the user (T11)

On 2026-12-02, the user accepted the proposed triage with these fix-now rows:

| Row | Task |
|---|---|
| I2 | T13 |
| I3 | T14 |
| I18 | T15 |
| I9 | T16 |
| I10 | T17 |
| U1 | T18 |

I1 stays next-phase, by decision of the user. All the other rows stay as proposed.

## Close of the gate (T12)

`docs/roadmap.md`: I ticked the 10 gate boxes and the 4 standing checks of Phase 5, and set the header to `✅ Phase 5 — Change safety: contracts DONE`.

| Roadmap box | Evidence in this record |
|---|---|
| Gate items 1 to 10 | "Gate evidence", rows 1 to 10. Item 1 also has "Live Action proof (T4)". Items 8 and 10 also have "Production checks (T5)". |
| `/impeccable audit`, `/impeccable critique` | T8 table |
| `/improve` | T9 table, triage of the user (T11), and fixes T13 to T18 |
| `/improve-codebase-architecture` | T10 table (`codebase-design`, decision 8) |

After a yes from the user, I ticked the 14 boxes of #139.

The 19 next-phase rows are in `docs/roadmap.md`, "Phase 5.1 — Contract follow-ups", by decision of the user (2026-12-02).
