# Checklist: Trusted OTLP intake
Plan: [plan.md](./plan.md)

## Tasks
- [x] T1 Add the Intake Limit columns: test `OtlpIntakeLimitMigrationIT.plansHaveIntakeLimitsAndOverridesAreNullable` passes
- [x] T2 Accept the spans:write scope: tests `ApiKeyServiceTest.createsSpansWriteKey` and `ApiKeyControllerIT.memberCannotCreateSpansWriteKey` pass
- [x] T3 Filter the key list by scope: test `ApiKeyControllerIT.listFiltersByScope` passes
- [x] T4 Put the OTLP endpoint on the allowlist: test `ApiKeyAllowlistTest.otlpTracesNeedsSpansWrite` passes
- [x] T5 Read the Intake Limit with the key: test `JdbcApiKeyRepositoryIT.findActiveByHashReturnsIntakeLimitWithOverride` passes
- [x] T6 Apply the Intake Limit and the parallel limit: test `OtlpIntakeFilterTest.appliesTenantBucketAndParallelLimit` passes
- [x] T7 Decode the OTLP body: test `OtlpRequestDecoderTest` passes
- [x] T8 Validate and minimise the spans: test `OtlpSpanSanitizerTest` passes
- [x] T9 Write the Kafka records: test `OtlpSpanRecordWriterTest` passes
- [x] T10 Add the intake endpoint: tests `OtlpIntakeIT.writesMinimisedRecordWithKeyTenant`, `OtlpIntakeIT.jsonAndProtobufGiveSameRecord`, `OtlpIntakeIT.refusesWrongCredentials`, `OtlpIntakeIT.refusesOversizeAndBrokenRequests`, and `OtlpIntakeIT.tenantBucketIsSharedByKeys` pass
- [x] T11 Show the effective Intake Limit in the tenant response: test `TenantControllerIT.tenantShowsEffectiveIntakeLimit` passes
- [x] T12 Read the record of the gateway in Topology: test `OtlpSpanParserTest.readsGatewayRecord` passes
- [x] T13 Store the last span time for each tenant: tests `SpanIntakeStatsRepositoryIT.touchIsThrottledToOneMinute` and `RowLevelSecurityIT` pass
- [x] T14 Record the last span on each batch: test `ObservedDependencyServiceTest.ingestTouchesIntakeStatsOncePerBatch` passes
- [x] T15 Return the intake status: test `SpanIntakeStatusControllerIT.returnsLastSpanAndCounts` passes
- [x] T16 Wait 24 hours for the other half: test `SpanLinkPropertiesTest.defaultTtlIsTwentyFourHours` passes
- [x] T17 Remove the Kafka path from the Helm collector: check `helm lint infra/helm/cartogra` and the `rg` search of T17 pass
- [x] T18 Remove the Kafka path from the compose collectors: check `docker compose ... config -q` for both files and the `rg` search of T18 pass
- [x] T19 Send Halcyon spans with an API key: test `tracing.test.ts › sends the API key header and skips the exporter without a key` passes
- [x] T20 Point the Halcyon chart at the gateway: check `helm lint infra/helm/halcyon --set image.tag=x` and the `HALCYON_OTLP_API_KEY` render pass
- [x] T21 Let the create dialog fix the scope: test `ApiKeyCreateDialog.test.tsx › sends the fixed scope` passes
- [x] T22 Activate the OpenTelemetry card: test `OtelIntakeDialog.test.tsx › lists keys, creates one, and shows the snippet once` passes
- [x] T23 Show the intake status and limit: test `OtelIntakeStatus.test.tsx › shows last span, counts, and limit` passes
- [x] T24 Open the dialog from the Connections page: test `settings.connections.test.tsx › opens the OpenTelemetry dialog` passes
- [x] T25 Test the card flow end to end: e2e `otel-intake.spec.ts` passes
- [x] T26 Send the demo-flow span through the gateway: e2e `demo-flow.spec.ts` passes
- [x] T27 Document the API: the OpenAPI contract tests or the lint of the files pass
- [x] T28 Record ADR-0035: check `rg -q 'ADR-0035' docs/adr/0029-observed-edges-from-otel-spans.md docs/adr/README.md` passes
- [x] T29 Update the context files, the roadmap, and the runbooks: the check of T29 passes
- [x] T30 Give 408 for a stalled body and free the permits: test `OtlpIntakeIT.stalledBodyGives408AndFreesPermits` passes
- [x] T31 Reject a body with the wrong shape: tests `OtlpRequestDecoderTest.wrongShapeJsonGives400` and `OtlpRequestDecoderTest.knownFieldWithWrongWireTypeGives400` pass
- [x] T32 Test the HTTP 503 of a Kafka failure: test `OtlpIntakeIT.kafkaFailureGives503WithRetryAfter` passes
- [x] T33 Make the "no record" check read the topic: `OtlpIntakeIT` passes with the new `assertNoRecord`
- [x] T34 Test the 24 h join wait from the configuration: tests `SpanLinkPropertiesTest.applicationYmlDefaultIsTwentyFourHours` and `ObservedDependencyServiceTest.parkedHalfExpiresAfterTwentyFourHours` pass
- [x] T35 Remove idle tenant permits: tests `OtlpIntakeFilterTest.tenantPermitEntryIsRemovedWhenIdle` and `OtlpIntakeFilterTest.parallelLimitHoldsUnderConcurrency` pass
- [x] T36 Record the last span before the tenant check, and show a hint: tests `ObservedDependencyServiceTest.unknownTenantTouchesLastSpanThenQuarantines`, `OtelSpanWorkerIT` (TENANT_UNKNOWN case), and `OtelIntakeStatus.test.tsx › shows the register hint when spans arrive with no edges` pass
- [x] T37 Obey the gateway standards: the inline-comment check of T37 has no match and the gateway tests pass
- [x] T38 Use TanStack Table for the key list of the card: `OtelIntakeDialog.test.tsx` and e2e `otel-intake.spec.ts` pass
- [x] T39 Correct the stale docs and record the exceptions: the check of T39 passes

## Scenarios
- [x] S-1 No collector config writes to Kafka (BR-1, BR-17): checks of T17 and T18
- [x] S-2 A valid key writes a minimised record with its tenant (BR-2, BR-5, BR-6, BR-8): integration `OtlpIntakeIT.writesMinimisedRecordWithKeyTenant`
- [x] S-3 JSON input gives the same record (BR-3, BR-6): integration `OtlpIntakeIT.jsonAndProtobufGiveSameRecord`, unit `OtlpRequestDecoderTest`
- [x] S-4 Wrong credentials are refused (BR-2): integration `OtlpIntakeIT.refusesWrongCredentials`
- [x] S-5 The size limits are checked (BR-3): unit `OtlpRequestDecoderTest`, integration `OtlpIntakeIT.refusesOversizeAndBrokenRequests`
- [x] S-6 A broken request is rejected (BR-4): unit `OtlpSpanSanitizerTest`, integration `OtlpIntakeIT.refusesOversizeAndBrokenRequests`
- [x] S-7 Extra attributes are dropped, not rejected (BR-5): unit `OtlpSpanSanitizerTest`
- [x] S-8 Topology reads the record of the gateway (BR-6): unit `OtlpSpanRecordWriterTest`, `OtlpSpanParserTest.readsGatewayRecord`
- [x] S-9 A Kafka failure gives 503 (BR-6): unit `OtlpSpanRecordWriterTest`
- [x] S-10 Parallel decodes are limited (BR-7): unit `OtlpIntakeFilterTest.appliesTenantBucketAndParallelLimit`
- [x] S-11 All keys share one Intake Limit (BR-9): integration `OtlpIntakeIT.tenantBucketIsSharedByKeys`
- [x] S-12 A tenant override wins over the plan (BR-9, BR-15): integration `JdbcApiKeyRepositoryIT.findActiveByHashReturnsIntakeLimitWithOverride`, `TenantControllerIT.tenantShowsEffectiveIntakeLimit`
- [x] S-13 An admin creates a spans:write key (BR-10): unit `ApiKeyServiceTest.createsSpansWriteKey`
- [x] S-14 A non-admin cannot create a key (BR-10): integration `ApiKeyControllerIT.memberCannotCreateSpansWriteKey`
- [x] S-15 The key list filters by scope (BR-11): integration `ApiKeyControllerIT.listFiltersByScope`
- [x] S-16 The last span time is throttled (BR-12): integration `SpanIntakeStatsRepositoryIT.touchIsThrottledToOneMinute`
- [x] S-17 The status endpoint returns the counts (BR-13): integration `SpanIntakeStatusControllerIT.returnsLastSpanAndCounts`
- [x] S-18 Halves join after hours (BR-14): unit `SpanLinkPropertiesTest.defaultTtlIsTwentyFourHours`
- [x] S-19 The card creates a key and shows the snippet (BR-16): unit `OtelIntakeDialog.test.tsx`, e2e `otel-intake.spec.ts`
- [x] S-20 The card shows status and limit (BR-13, BR-15, BR-16): unit `OtelIntakeStatus.test.tsx`
- [x] S-21 The full path works and a revoked key stops at once (BR-2, BR-5, BR-16): e2e `otel-intake.spec.ts`, `demo-flow.spec.ts`
- [x] S-22 Halcyon samples send through the gateway (BR-18): unit `tracing.test.ts`
- [x] S-23 The docs describe the trusted path (BR-19): checks of T28 and T29

## Business rules
- [x] BR-1: scenario S-1 passes
- [x] BR-2: scenarios S-2, S-4, S-21 pass
- [x] BR-3: scenarios S-3, S-5 pass
- [x] BR-4: scenario S-6 passes
- [x] BR-5: scenarios S-2, S-7, S-21 pass
- [x] BR-6: scenarios S-2, S-3, S-8, S-9 pass
- [x] BR-7: scenario S-10 passes
- [x] BR-8: scenario S-2 passes
- [x] BR-9: scenarios S-11, S-12 pass
- [x] BR-10: scenarios S-13, S-14 pass
- [x] BR-11: scenario S-15 passes
- [x] BR-12: scenario S-16 passes
- [x] BR-13: scenarios S-17, S-20 pass
- [x] BR-14: scenario S-18 passes
- [x] BR-15: scenarios S-12, S-20 pass
- [x] BR-16: scenarios S-19, S-20, S-21 pass
- [x] BR-17: scenario S-1 passes
- [x] BR-18: scenario S-22 passes
- [x] BR-19: scenario S-23 passes

## Acceptance criteria
- [x] AC-1 Plan 037 uses issue #193 and branch `feat/5.9-trusted-otlp-intake`
- [x] AC-2 Only a `spans:write` key is accepted on the OTLP endpoint
- [x] AC-3 The tenant of the key always replaces the tenant in the body
- [x] AC-4 The gateway is the only writer of the spans topic, and no config stamps a tenant
- [x] AC-5 A broken request gives 400; extra attributes are dropped
- [x] AC-6 Kafka records have only the allowlisted attributes and the tenant of the key
- [x] AC-7 The size and span limits give 413; a wrong media type or encoding gives 415
- [x] AC-8 The parallel limit and a Kafka failure give 503
- [x] AC-9 The Intake Limit is for each tenant, from the plan or the override, and is shared by the keys
- [x] AC-10 Topology reads the record of the gateway (golden file)
- [x] AC-11 The OpenTelemetry card manages keys and shows the snippet, the status, and the limit
- [x] AC-12 The default join wait is 24 h
- [x] AC-13 Halcyon samples send through the gateway and start without a key
- [x] AC-14 The ADR, roadmap, runbooks, CONTEXT files, and OpenAPI documents are updated
- [x] AC-15 `./gradlew build` passes
- [x] AC-16 `cd frontend && pnpm lint && pnpm typecheck && pnpm test && pnpm build` passes
- [x] AC-17 `cd seed/halcyon-pay && pnpm typecheck && pnpm test` passes
- [x] AC-18 `cd frontend && pnpm test:e2e` passes
- [x] AC-19 `helm lint infra/helm/cartogra` and `helm lint infra/helm/halcyon --set image.tag=x` pass
- [ ] AC-20 `/code-review` finds no open correctness finding
- [ ] AC-21 `/security-review` finds no open finding above informational, or the PR records an accepted risk

## Verification
- [x] `./gradlew build` passes
- [x] `cd frontend && pnpm lint && pnpm typecheck && pnpm test && pnpm build` passes
- [x] `cd seed/halcyon-pay && pnpm typecheck && pnpm test` passes
- [x] `cd frontend && pnpm test:e2e` passes, after a check of what runs on port 8080
- [x] `helm lint infra/helm/cartogra && helm lint infra/helm/halcyon --set image.tag=x` passes
- [ ] `/code-review` and `/security-review` are done on the final diff
