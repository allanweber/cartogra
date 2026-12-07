# Checklist: Phase 5 gate: change safety for contracts
Plan: [plan.md](./plan.md)

## Tasks
- [x] T1 Roadmap text for the gate: the greps of T1 agree
- [x] T2 Sync issues #131 and #139: `gh issue view` shows #131 CLOSED and the new #139 text
- [x] T3 Record the test evidence for items 2 to 9: each class in the Notes table passes
- [x] T4 Live Action proof on the Halcyon mirror: the breaking PR fails, the compatible PR passes, both are closed
- [x] T5 Read-only checks on cartogra.dev: verify passes the observed-edge check; no old topic
- [x] T6 Set the 5.9 Halcyon test to ✅: the line agrees with T5
- [x] T7 E2E of the phase screens: `contracts.spec.ts`, `api-keys.spec.ts`, `otel-intake.spec.ts` pass
- [x] T8 `/impeccable audit` and `critique`: triage table in `record.md`
- [x] T9 `/improve`: triage table in `record.md`
- [x] T10 `codebase-design`: candidate table in `record.md`
- [x] T11 Triage with the user: the user accepted it; fix-now tasks added
- [x] T12 Close the gate: `./gradlew build` and the frontend checks pass
- [x] T13 Fan-out does not stop: `BreakingChangeNotifierTest`, `WebhookNotificationSenderTest`
- [x] T14 Blocked destination not retried: `WebhookNotificationSenderTest`, `WebhookNotificationSenderIT`
- [x] T15 Seed detects breaking by spec: `cd seed/halcyon-pay && pnpm typecheck && pnpm test`
- [x] T16 Failed Pause or Enable shows an error: `settings.notifications.test.tsx`
- [x] T17 OTel key status column: `OtelIntakeDialog.test.tsx`, `e2e/otel-intake.spec.ts`
- [x] T18 Diff state for screen readers: `SideBySideDiff.test.tsx`

## Scenarios
- [x] S-1 A breaking PR fails the Action: live, GitHub Action run on the Halcyon mirror
- [x] S-2 A compatible PR passes the Action: live, GitHub Action run on the Halcyon mirror
- [x] S-3 Each breaking class is classified: unit `BreakingChangeEngineGoldenTest`
- [x] S-4 A key with the wrong scope is refused: integration `ApiKeyAuthIT.keyWithoutTheScopeIsForbidden`
- [x] S-5 Only the hash is stored, a revoke works at once: integration `ApiKeyCrudIT.createReturnsTheKeyOnceAndStoresOnlyTheHash`, `ApiKeyAuthIT.revokeWorksOnTheNextRequest`
- [x] S-6 The check names consumers, a removed edge drops one: integration `ContractCheckIT.breakingByName`, `DependencyEventConsumerIT.removedDropsTheConsumerAndALateReplayCannotBringItBack`
- [x] S-7 A Slack failure is recorded: integration `WebhookNotificationSenderIT`
- [x] S-8 The same spec is skipped and a revert publishes: integration `SpecDiscoveredConsumerIT`
- [x] S-9 A deleted service soft-deletes its contract: integration `ServiceEventConsumerIT`
- [x] S-10 OTLP intake credentials: integration `OtlpIntakeIT.writesMinimisedRecordWithKeyTenant`, `OtlpIntakeIT.refusesWrongCredentials`
- [x] S-11 No mock contracts: grep
- [x] S-12 The old topics are gone: grep + prod topic list
- [x] S-13 The 5.9 Halcyon test on prod: `pnpm halcyon verify`
- [x] S-14 Standing checks are triaged: triage tables in `record.md`
- [x] S-15 No step without a yes: each GitHub write and prod run in `record.md` names the yes

## Business rules
- [x] BR-1: scenarios S-1, S-2, S-3 pass
- [x] BR-2: scenarios S-4, S-5 pass
- [x] BR-3: scenario S-3 passes
- [x] BR-4: scenario S-6 passes
- [x] BR-5: scenario S-7 passes
- [x] BR-6: scenario S-8 passes
- [x] BR-7: scenario S-9 passes
- [x] BR-8: scenarios S-10, S-13 pass
- [x] BR-9: scenario S-11 passes
- [x] BR-10: scenario S-12 passes
- [x] BR-11: scenario S-14 passes
- [x] BR-12: scenario S-15 passes

## Acceptance criteria
- [x] AC-1 Roadmap: 5.9 ticked, new item 1 and demo text, no per-story review line, candidate story
- [x] AC-2 #131 closed; #139 agrees with the roadmap
- [x] AC-3 Evidence for gate items 2 to 10
- [x] AC-4 Breaking PR failed, compatible PR passed, both closed unmerged
- [x] AC-5 Halcyon verify on prod passed; 5.9 Halcyon line agrees
- [x] AC-6 No per-event registry topic on the prod broker
- [x] AC-7 Three Playwright specs pass
- [x] AC-8 Four triage tables accepted by the user
- [x] AC-9 Each fix-now item has a task and a passing test
- [x] AC-10 Each ticked box has evidence; Phase 5 DONE when all are ticked
- [x] AC-11 No GitHub write or prod run without a yes

## Verification
- [x] `./gradlew build` passes
- [x] `cd frontend && pnpm lint && pnpm typecheck && pnpm test && pnpm build` passes
- [x] `cd seed/halcyon-pay && pnpm typecheck && pnpm test` passes
- [x] `cd frontend && pnpm exec playwright test e2e/contracts.spec.ts e2e/api-keys.spec.ts e2e/otel-intake.spec.ts` passes, after a check of port 8080
