# Phase 5 gate: change safety for contracts
Issue: #139  ·  Branch: `chore/phase-5-gate`

## Problem
All the Phase 5 stories (5.1 to 5.10) are merged, but the gate is not closed. The roadmap still shows 5.9 as open. Gate item 1 says "a PR that deletes a required field fails", but under the 5.3 rules a removed request field is compatible. No live PR shows the GitHub Action failing on a breaking change. The standing checks did not run. Issue #131 (5.1) is still open, and the body of issue #139 does not agree with the roadmap.

## Solution
Record the evidence for each gate item in `record.md`. Most items already have a test that passes. The evidence of the other items comes from two live PRs on the Halcyon mirror and from read-only checks on cartogra.dev. Run the four standing checks and show the triage to the user. Fix the fix-now items on this branch. Then tick the boxes, set Phase 5 to DONE, and close #139 with the PR.

## User stories
1. As the maintainer, I want each gate box to have evidence, so that "DONE" is true.
2. As the maintainer, I want gate item 1 to name the breaking classes of the engine, so that the gate agrees with the 5.3 rules.
3. As the maintainer, I want a live breaking PR to fail the Action on the Halcyon mirror, so that the demo works for a stranger.
4. As the maintainer, I want the 5.9 Halcyon test to run on cartogra.dev, so that observed edges come in through the gateway.
5. As the maintainer, I want proof that the old per-event registry topics are gone from the prod broker, so that gate item 10 is true for prod and not only in the code.
6. As the maintainer, I want the standing checks triaged into fix-now, next-phase, and won't-do, so that the findings do not get lost.
7. As the maintainer, I want the issues to agree with the roadmap, so that GitHub shows the true state.
8. As a future user, I want a candidate story to accept one planned breaking change, so that a deprecated field with no consumers can be removed without the whole check turned off.

## Business rules
- **BR-1**: A PR with a breaking change fails the GitHub Action. A compatible change passes. The breaking classes are: a removed path or operation, a removed response field, a type change, a new required request field or parameter, and an enum change in the breaking direction.
- **BR-2**: A key without the `ci:check` scope gets 403 on the check. The registry stores only the hash of a key. A revoke works on the next request, because the gateway has no key cache.
- **BR-3**: The golden tests cover compatible and breaking pairs, with the request and response directions of the same change.
- **BR-4**: The CI check names the consumers from the inbound edges. A `dependency.removed` removes that consumer, and a late replay cannot add it again.
- **BR-5**: Each Slack try writes a log row: three tries with waits of 1 s and 2 s. A failure is recorded. A 401 fails with no retry.
- **BR-6**: Spec discovery skips a spec only when it is equal to the last spec for `(tenant_id, repository_full_name, file_path)`. A revert to an older spec publishes again.
- **BR-7**: A `service.deleted` event soft-deletes the contract of the service. A replay changes nothing.
- **BR-8**: OTLP intake: no key gives 401, a key without `spans:write` gives 403, and the gateway sets `cartogra.tenant.id` from the key.
- **BR-9**: The frontend has no `MOCK_CONTRACTS`.
- **BR-10**: Lifecycle events use one topic for each entity. The per-event registry topics do not exist in the code or on the prod broker.
- **BR-11**: The four standing checks run. Each finding gets one triage value: fix-now, next-phase, or won't-do. Each fix-now finding is fixed on this branch.
- **BR-12**: A box is ticked only with evidence in `record.md`. A run against cartogra.dev or a write to GitHub occurs only after a yes from the user for that step.

## Scenarios
### S-1: A breaking PR fails the Action (BR-1)
```gherkin
Given ledger-service on the Halcyon mirror has a baseline on cartogra.dev
When a PR removes one path from openapi.yaml
Then the contract-check job fails
And the job output names 1 breaking change and 12 affected consumers
```

### S-2: A compatible PR passes the Action (BR-1)
```gherkin
Given the same baseline
When a PR adds one path
Then the contract-check job passes
```

### S-3: Each breaking class is classified (BR-1, BR-3)
```gherkin
Given the compat golden folders
When BreakingChangeEngineGoldenTest runs
Then path-removed, field-removed (response), field-type-changed, parameter-required-added, field-required-added and enum-value-removed are breaking
And the request and response directions of shared-ref-both-directions get different results
```

### S-4: A key with the wrong scope is refused (BR-2)
```gherkin
Given a key with only the spans:write scope
When it calls POST /v1/contracts/check
Then the response is 403
```

### S-5: Only the hash is stored, and a revoke works at once (BR-2)
```gherkin
Given an admin creates a key
Then the api_keys row holds the hash and not the raw key
When the admin revokes the key
Then the next request with that key gets 401
```

### S-6: The check names the consumers, and a removed edge drops one (BR-4)
```gherkin
Given ledger-service has 12 inbound http edges
When a breaking spec is checked
Then affected_consumers lists the 12 services
When a dependency.removed event arrives for one edge
Then that service is no longer a consumer, and a late replay of declared does not add it again
```

### S-7: A Slack failure is recorded (BR-5)
```gherkin
Given the Slack stub returns 500 two times, then 200
When a breaking check sends
Then three log rows exist with waits of 1 s and 2 s
Given the stub returns 401
Then one failed row exists and no retry occurs
```

### S-8: The same spec is skipped and a revert publishes (BR-6)
```gherkin
Given v1 and then v2 were discovered for one file
When the same v2 arrives again
Then no version is made
When v1 arrives again
Then version 3 is made
```

### S-9: A deleted service soft-deletes its contract (BR-7)
```gherkin
Given a service with a contract
When service.deleted arrives two times
Then the contract is soft-deleted, later writes are refused, and one audit event exists
```

### S-10: OTLP intake credentials (BR-8)
```gherkin
Given a span with cartogra.tenant.id of tenant B, sent with a key of tenant A
Then the record on Kafka has tenant A
Given no key, a revoked key, or a ci:check key
Then the responses are 401, 401 and 403, and no record is written
```

### S-11: No mock contracts (BR-9)
```gherkin
When I search frontend/src for MOCK_CONTRACTS
Then there is no match
```

### S-12: The old topics are gone (BR-10)
```gherkin
When I search the repo, excluding plans/ and docs/bip/, for the per-event registry topic names
Then there is no match
When I list the topics on the prod broker
Then no cartogra.registry.service.{registered,updated,deleted} or cartogra.registry.team.{created,updated,deleted} topic exists
```

### S-13: The 5.9 Halcyon test on prod (BR-8, BR-12)
```gherkin
Given the user said yes to the prod run
When pnpm halcyon verify runs against cartogra.dev
Then "declared calls observed from spans" passes
```

### S-14: Standing checks are triaged (BR-11)
```gherkin
Given the four checks ran
Then record.md has one triage table for each check
And each fix-now row has a task and a passing test on this branch
```

### S-15: No step without a yes (BR-12)
```gherkin
Given a step writes to GitHub or runs against cartogra.dev
When the user has not said yes for that step
Then the step does not run, and its box stays unticked
```

## Data model
No change. The plan adds no table, column, migration, or topic.

## Decisions
1. The new text of gate item 1 and of the demo line: "A PR with a breaking change fails the GitHub Action: a removed path or operation, a removed response field, a type change, a new required request field or parameter, or an enum change in the breaking direction. A compatible change passes." Reason: under 5.3, a removed request field is compatible.
2. Live proof of BR-1: one breaking PR (a path removed) and one compatible PR (a path added) on `Halcyon-cartogra/ledger-service`. I open them with `gh` after a yes from the user. The golden tests prove the other breaking classes.
3. After the record is written, close both mirror PRs unmerged and delete their branches. Reason: a merged breaking PR becomes the new baseline through spec discovery.
4. Slack: the gate evidence is `WebhookNotificationSenderIT` only. A real Slack message is not a gate box.
5. Run `pnpm halcyon verify` on cartogra.dev after a yes from the user. If it passes, the 5.9 `*Halcyon test:*` line becomes ✅.
6. Gate item 10 on prod: one read-only `kafka-topics --list` in the prod Kafka pod, after a yes from the user. Nothing changes.
7. Remove the standing check "Every story in this phase passed `/code-review` and `/security-review` before merge" from the Phase 5 gate, in the roadmap and in #139. Reason: the user decided it. Records exist only for some stories.
8. Run `/impeccable audit`, `/impeccable critique`, `/improve`, and `mattpocock-skills:codebase-design`. The last one replaces `/improve-codebase-architecture`, which is not installed.
9. Show the triage to the user. The user selects the fix-now items. Add each one as a task (T13 and up) to this plan and `checklist.md`, then fix it on this branch.
10. Add a candidate story to the roadmap, not in the gate: "Accept a planned breaking change". Example: a deprecated field with no consumers. Today only `fail-on-breaking: false` lets it pass, and that turns off the whole check.
11. Issues: after a yes from the user, close #131 and replace the gate text of #139 now. Tick the #139 boxes as the evidence comes in. The gate PR closes #139.
12. The evidence goes in `plans/038-phase-5-gate/record.md`, in the format of `plans/023-phase4-gate.md`.

## Test seams
- The integration tests and unit tests that exist for each gate item. Rerun them by class name. Testcontainers ITs are allowed.
- The GitHub Action run on the Halcyon mirror (S-1, S-2).
- `pnpm halcyon verify` against cartogra.dev (S-13).
- Playwright: `contracts.spec.ts`, `api-keys.spec.ts`, `otel-intake.spec.ts`. A UI fix extends the spec of its screen.

## Tasks
### T1: Roadmap text for the gate
- Implements: BR-1, BR-11, BR-12
- Module: `docs`
- Files: `docs/roadmap.md`
- Depends on: none
- Change: Tick 5.9. Update the "Where we are" date and the Contract row: all stories done, gate open. Replace gate item 1 and the demo line with the text of decision 1. Remove the per-story review standing check. Add the candidate story of decision 10 under Phase 7, near 7.6.
- Test: `grep -n "5.9 — Trusted" docs/roadmap.md` shows `[x]`; `grep -c "deleting a required field" docs/roadmap.md` gives 0.
- Done when: the two greps agree and the Phase 5 section has no per-story review line.

### T2: Sync issues #131 and #139
- Implements: BR-12
- Module: GitHub `allanweber/cartogra` (no repo file)
- Files: none
- Depends on: T1
- Change: After a yes from the user, close #131 with a comment that points to plan 025. Replace the gate list of #139 with the gate list of T1 (item 1, item 6 = the roadmap rule, no per-story review line).
- Test: `gh issue view 131 --json state` gives CLOSED; `gh issue view 139` shows the new item 1 text and the new item 6 text.
- Done when: both commands agree.

### T3: Record the test evidence for items 2 to 9
- Implements: BR-2, BR-3, BR-4, BR-5, BR-6, BR-7, BR-8, BR-9, BR-10 (code part); S-3 to S-12 (code part)
- Module: `plans`
- Files: `plans/038-phase-5-gate/record.md`
- Depends on: none
- Change: Run each class of the Notes table with `./gradlew :<module>:test --tests <Class>`. Run the two greps of S-11 and S-12. Write one evidence row for each gate item, with the test names and the result.
- Test: each class in the Notes table passes.
- Done when: `record.md` has one row for each item from 2 to 10 (code part), and each row has a passed test or a grep with no match.

### T4: Live Action proof on the Halcyon mirror
- Implements: BR-1, BR-12; S-1, S-2, S-15
- Module: GitHub `Halcyon-cartogra/ledger-service` (no file in this repo except the record)
- Files: `plans/038-phase-5-gate/record.md`
- Depends on: T3
- Change: After a yes from the user, open a PR that removes one path and a PR that adds one path. Wait for the runs. Record the run URLs, the result, the change count, and the consumer count. Close both PRs unmerged and delete their branches.
- Test: `gh pr checks` on the breaking PR shows a failure; on the compatible PR it shows a pass.
- Done when: both runs are in `record.md`, and both PRs are closed with their branches deleted.

### T5: Read-only checks on cartogra.dev
- Implements: BR-8, BR-10, BR-12; S-12 (prod part), S-13, S-15
- Module: production (no repo file except the record)
- Files: `plans/038-phase-5-gate/record.md`
- Depends on: T3
- Change: After a yes from the user, run `pnpm halcyon verify` against cartogra.dev. Then run `kafka-topics --list` in the prod Kafka pod. Record both outputs. If verify fails, stop and report. Do not fix on prod.
- Test: verify passes "declared calls observed from spans"; the topic list has no per-event registry topic.
- Done when: both outputs are in `record.md`.

### T6: Set the 5.9 Halcyon test to ✅
- Implements: BR-12; S-13
- Module: `docs`
- Files: `docs/roadmap.md`
- Depends on: T5
- Change: If T5 verify passed, replace the 5.9 `*Halcyon test:*` line with ✅ and the name of the check. If it failed, keep ❌ and add the reason.
- Test: `grep -n "Halcyon test" docs/roadmap.md` shows the new 5.9 line.
- Done when: the line agrees with the T5 result.

### T7: E2E of the phase screens
- Implements: BR-11; S-14
- Module: `frontend`
- Files: `plans/038-phase-5-gate/record.md` (result only)
- Depends on: none
- Change: Check what runs on port 8080 first. Then run `pnpm exec playwright test e2e/contracts.spec.ts e2e/api-keys.spec.ts e2e/otel-intake.spec.ts`. Record the result.
- Test: the three specs pass (6 tests).
- Done when: the result is in `record.md`.

### T8: `/impeccable audit` and `/impeccable critique`
- Implements: BR-11; S-14
- Module: `plans`
- Files: `plans/038-phase-5-gate/record.md`
- Depends on: none
- Change: Run both over the Phase 5 screens: the contract list, contract detail, version timeline, diff, consumers, API keys, notifications settings, SCM Configuration probe paths, and the OpenTelemetry card. Write the findings with a proposed triage.
- Test: none. The output is a triage table.
- Done when: `record.md` has the table with a severity and a proposed triage for each row.

### T9: `/improve`
- Implements: BR-11; S-14
- Module: `plans`
- Files: `plans/038-phase-5-gate/record.md`
- Depends on: none
- Change: Run `/improve` over `services/contract`, `services/gateway`, `services/registry`, `services/topology`, `services/ingestion`, and the Phase 5 frontend files. Write the findings with a proposed triage.
- Test: none. The output is a triage table.
- Done when: `record.md` has the table.

### T10: Architecture review with `codebase-design`
- Implements: BR-11; S-14
- Module: `plans`
- Files: `plans/038-phase-5-gate/record.md`
- Depends on: none
- Change: Run `mattpocock-skills:codebase-design` over the same scope as T9. Write the candidates with their strength and a proposed status.
- Test: none. The output is a candidate table.
- Done when: `record.md` has the table.

### T11: Triage with the user
- Implements: BR-11; S-14
- Module: `plans`
- Files: `plans/038-phase-5-gate/record.md`, `plans/038-phase-5-gate/plan.md`, `plans/038-phase-5-gate/checklist.md`
- Depends on: T8, T9, T10
- Change: Show the three tables to the user. Write the triage of the user. Add one task (T13 and up) for each fix-now row, with its module, files, and test. Then stop for the user.
- Test: each fix-now row in `record.md` has a task ID.
- Done when: the user accepted the triage.

### T12: Close the gate
- Implements: BR-1 to BR-12
- Module: `docs`
- Files: `docs/roadmap.md`, `plans/038-phase-5-gate/record.md`
- Depends on: T1 to T11, and each fix-now task
- Change: Tick each Phase 5 gate box that has evidence. If all are ticked, set the header to `## ✅ Phase 5 — Change safety: contracts DONE` and update the "Where we are" Contract row. Tick the same boxes in #139 after a yes from the user. The PR body has `Closes #139`.
- Test: `./gradlew build` and the frontend checks pass (Verification in `checklist.md`).
- Done when: each ticked box has a row in `record.md`.

### T13: A notification fan-out does not stop on one failure (I2)
- Implements: BR-11; S-14
- Module: `services/contract`
- Files: `services/contract/src/main/java/io/cartogra/contract/infrastructure/slack/WebhookNotificationSender.java`, `services/contract/src/main/java/io/cartogra/contract/infrastructure/email/ResendEmailSender.java`, `services/contract/src/main/java/io/cartogra/contract/domain/BreakingChangeNotifier.java`, `services/contract/src/main/java/io/cartogra/contract/domain/ContractCheckService.java`, `services/contract/src/main/java/io/cartogra/contract/domain/ContractService.java`, their tests
- Depends on: T11
- Change: In each sender, catch a `RuntimeException` that is not a `RestClientException` for one attempt. Finish the PENDING row as FAILED with the error code `INTERNAL_ERROR`, with no retry, and log the exception with its stack trace. In `BreakingChangeNotifier`, catch a `RuntimeException` for each rule, log it with the rule id and the cause, and continue with the next rule. In `ContractCheckService` and `ContractService`, log the caught exception with its cause, not only the id. Do not change the retry rules of a `RestClientException` or an HTTP status.
- Test: `BreakingChangeNotifierTest` — a rule whose sender throws `IllegalStateException` does not stop the next rule. `WebhookNotificationSenderTest` — a URL that makes `.uri()` throw gives one FAILED row with `INTERNAL_ERROR`, and no PENDING row stays.
- Done when: both tests pass, and `./gradlew :services:contract:test` passes.

### T14: A blocked destination is not retried (I3)
- Implements: BR-11; S-14
- Module: `services/contract`
- Files: `services/contract/src/main/java/io/cartogra/contract/infrastructure/slack/WebhookNotificationSender.java`, its tests
- Depends on: T13
- Change: Run `ensurePublicDestination` so that a blocked or local destination, a URL that is not valid, and a host that cannot be resolved give one FAILED row with the error code `BLOCKED_DESTINATION` and no retry and no wait. A network error after the check keeps `NETWORK_ERROR` and the retries.
- Test: `WebhookNotificationSenderTest` — a destination that resolves to `10.0.0.1` gives exactly one row: FAILED, `BLOCKED_DESTINATION`, wait 0.
- Done when: the test passes, and `WebhookNotificationSenderIT` still passes.

### T15: The Halcyon seed detects the breaking version from the spec, not the label (I18)
- Implements: BR-11; S-14
- Module: `seed/halcyon-pay`
- Files: `seed/halcyon-pay/src/load.ts`, `seed/halcyon-pay/src/verify.ts`, `seed/halcyon-pay/test/load.test.ts`, `seed/halcyon-pay/test/verify.test.ts`
- Depends on: T11
- Change: The seed is "at the breaking version" only when the latest version has the same spec hash as the breaking spec of the seed (or the same canonical content, if the API gives no hash). The label alone is not enough. If the latest version is a different spec with the same label (for example a mirror PR), a plain load keeps the version and logs it, and verify does not send a spec again.
- Test: `load.test.ts` and `verify.test.ts` — a latest version with the label `1.2.0` and a different spec is not "at breaking", and verify stores nothing.
- Done when: `cd seed/halcyon-pay && pnpm typecheck && pnpm test` passes. Do not run the seed against cartogra.dev.

### T16: A failed Pause or Enable shows an error (I9)
- Implements: BR-11; S-14
- Module: `frontend`
- Files: `frontend/src/components/NotificationRuleCard.tsx`, `frontend/src/test/routes/settings.notifications.test.tsx`
- Depends on: T11
- Change: Show the `toggleMutation` error in the card in a destructive `Alert` with the trace id, as the delete error does. Clear it on the next try.
- Test: `settings.notifications.test.tsx` — the PATCH returns 500, and the card shows the error and the trace id.
- Done when: the test passes.

### T17: The OpenTelemetry key table shows the key status (I10)
- Implements: BR-11; S-14
- Module: `frontend`
- Files: `frontend/src/components/OtelIntakeDialog.tsx`, `frontend/src/test/components/OtelIntakeDialog.test.tsx`, `frontend/e2e/otel-intake.spec.ts`
- Depends on: T11
- Change: Add a Status column with the same badge as the API keys page (`settings.api-keys.tsx:61-64`): active, revoked, or expired.
- Test: `OtelIntakeDialog.test.tsx` — a revoked key shows "Revoked". `otel-intake.spec.ts` — after the revoke, the row shows "Revoked".
- Done when: both tests pass.

### T18: The diff gives the line state to a screen reader (U1)
- Implements: BR-11; S-14
- Module: `frontend`
- Files: `frontend/src/components/SideBySideDiff.tsx`, a new `frontend/src/test/components/SideBySideDiff.test.tsx`
- Depends on: T11
- Change: In each cell of a removed, added, or changed line, add `sr-only` text: "removed" on the left side and "added" on the right side. Keep the visible `+`/`-` markers with `aria-hidden`.
- Test: `SideBySideDiff.test.tsx` — a changed line has the accessible text "removed" in the left cell and "added" in the right cell. A same line has neither.
- Done when: the test passes.

## Acceptance criteria
- [ ] AC-1: The roadmap shows 5.9 ticked, the new gate item 1 and demo text, no per-story review line, and the candidate story.
- [ ] AC-2: #131 is closed. The gate list of #139 agrees with the roadmap.
- [ ] AC-3: `record.md` has a passed test or a grep for gate items 2 to 10.
- [ ] AC-4: A breaking PR on the Halcyon mirror failed the Action, and a compatible PR passed. Both are closed unmerged, and their branches are deleted.
- [ ] AC-5: `pnpm halcyon verify` on cartogra.dev passed the observed-edge check, and the 5.9 Halcyon line agrees.
- [ ] AC-6: The prod broker has no per-event registry topic.
- [ ] AC-7: The three Playwright specs pass locally.
- [ ] AC-8: The four standing checks have triage tables, and the user accepted the triage.
- [ ] AC-9: Each fix-now item has a task and a passing test.
- [ ] AC-10: Each ticked gate box has evidence. If all boxes are ticked, Phase 5 is DONE.
- [ ] AC-11: No GitHub write and no prod run occurred without a yes for that step.

## Out of scope
- The candidate story of decision 10. Only the roadmap entry is in scope.
- A real Slack message.
- Reruns of `/code-review` and `/security-review` for each story.
- Next-phase and won't-do findings. They are only recorded.
- Build-in-public posts.

## Notes
Tests for T3 (all exist and pass on `main` at `a1217d0`, per their plans):

| Gate item | Module | Classes and methods |
|---|---|---|
| 2 scopes, hash, revoke | `services/gateway`, `services/registry` | `ApiKeyAuthIT` (`keyWithoutTheScopeIsForbidden`, `revokeWorksOnTheNextRequest`, `revokedKeyIsUnauthorized`), `JdbcApiKeyRepositoryIT`, `ApiKeyCrudIT.createReturnsTheKeyOnceAndStoresOnlyTheHash`. `ApiKeyAuthenticator` says "There is no cache" (`services/gateway/src/main/java/io/cartogra/gateway/domain/ApiKeyAuthenticator.java:14`). |
| 3 golden | `services/contract` | `BreakingChangeEngineGoldenTest` (28 folders in `src/test/resources/compat/`) |
| 4 consumers | `services/contract` | `ContractCheckIT.breakingByName` (12 consumers), `DependencyEventConsumerIT.removedDropsTheConsumerAndALateReplayCannotBringItBack`. The check reads consumers through `ConsumerService`, the same class as the consumer list. |
| 5 Slack | `services/contract` | `WebhookNotificationSenderIT` (`retriesBackoffAndWritesAttempts`, `unauthorizedResponseFailsWithoutRetry`) |
| 6 discovery | `services/contract` | `SpecDiscoveredConsumerIT` (`theSameSpecSentAgainChangesNothing`, `aRevertToAnOlderSpecPublishesItAgainAsVersionThree`) |
| 7 soft delete | `services/contract` | `ServiceEventConsumerIT` (`serviceDeletedSoftDeletesContractAndBlocksLaterWrites`, `replayedDeleteChangesNothingAndAuditsOnce`) |
| 8 OTLP | `services/gateway` | `OtlpIntakeIT` (`writesMinimisedRecordWithKeyTenant`, `refusesWrongCredentials`) |
| 9 mock | `frontend` | `grep -rn MOCK_CONTRACTS frontend/src`. `mock-data.ts` no longer exists. |
| 10 topics | repo | grep of the six old names, excluding `plans/` and `docs/bip/` |

- The 5.6 mirror has one merged compatible PR only: `Add GET /ledgers/{id}/balance`.
- The 5.9 PR (#261) has a code review, but no `/security-review` record. Decision 7 removes that standing check.
- Branch rules: `CONTRIBUTING.md:14`.
- Do not commit. The user decides when to commit.

## Changes during execution
- 2026-12-02: Added T13 to T18 for the fix-now rows of the T11 triage (I2, I3, I18, I9, I10, U1). Reason: decision 9. The user selected these rows and accepted the other rows as proposed.
- 2026-12-02: The 5.9 Halcyon line became ✅ while one other verify check failed. Reason: the user accepted that the observed-edge check passed. The failure is a bug in the seed (I18, T15).
- 2026-12-02: The T13 test of `WebhookNotificationSenderTest` uses an interceptor that throws `IllegalStateException`, not a URL. Reason: no URL gets past `ensurePublicDestination` and then makes `.uri()` throw. The test covers the same path: a `RuntimeException` that is not a `RestClientException`.
- 2026-12-02: T15 adds the state "foreign" to the seed: a version that spec discovery stored after the seeded versions. A plain load keeps it. Verify checks that it is after the seeded versions and skips the check that publishes the spec again, because the seed does not know the spec of a repo change.
- 2026-12-02: Added the 19 next-phase rows of the triage to `docs/roadmap.md` as "Phase 5.1 — Contract follow-ups". Reason: the user decided it. The roadmap rule says that a finding that is filed and forgotten does not count.
