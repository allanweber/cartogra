# Review: Trusted OTLP intake (plan 037), round 3 (full review)

Base: `0ad1192`, the merge-base of `HEAD` and `origin/main`. Branch: `feat/5.9-trusted-otlp-intake`. The branch has no commits. The change set is `git diff HEAD` and the untracked files of `git status --short`.

`origin/main` is now 2 commits ahead of the merge-base (`d054492`, PR #260, `infra/perf/publish-spans.sh`). Thus `git diff origin/main` shows a reverse change to `publish-spans.sh`. This branch does not touch that file. Rebase the branch before the PR.

This round replaces the round 2 report. Round 2 had the result CHANGES REQUIRED (N-1 major). Section 3 gives the status of each round 2 finding.

## 1. Verdict

**APPROVED**

- No blocker. No major.
- The round 2 major finding N-1 (stalled body) is fixed: `OtlpIntakeIT.stalledBodyGives408AndFreesPermits` passed in 10.2 s.
- Three new minor findings (M-1 to M-3).
- AC-20 and AC-21 stay UNVERIFIED. The `code-review` skill appends its report after this report. No `/security-review` result exists for the final diff.

## 2. Plan coverage

### Tasks

| ID | Result | Evidence |
|---|---|---|
| T1 | PASS | `/home/allan/developer/cartogra/services/registry/src/main/resources/db/migration/V022__otlp_intake_limits.sql:1-16`; `OtlpIntakeLimitMigrationIT.plansHaveIntakeLimitsAndOverridesAreNullable` PASSED (plan values, null overrides, override 0 refused at `:56-61`). |
| T2 | PASS | `/home/allan/developer/cartogra/services/registry/src/main/java/io/cartogra/registry/domain/ApiKeyScope.java:7`; `ApiKeyServiceTest.createsSpansWriteKey`, `ApiKeyControllerIT.memberCannotCreateSpansWriteKey`, `ApiKeyControllerIT.adminCreatesSpansWriteKeyWithOneAuditEvent` PASSED. |
| T3 | PASS | `/home/allan/developer/cartogra/services/registry/src/main/java/io/cartogra/registry/domain/ApiKeyService.java:97-103` (`ApiKeyScope.parse`, `PageResult`); `/home/allan/developer/cartogra/services/registry/src/main/java/io/cartogra/registry/infrastructure/jdbc/JdbcApiKeyRepository.java:58-83` (`= ANY(scopes)` in list and count); `ApiKeyControllerIT.listFiltersByScope` PASSED. |
| T4 | PASS | `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/config/ApiKeyAllowlist.java:15,19`; `ApiKeyAllowlistTest.otlpTracesNeedsSpansWrite` and `otlpPathConstantIsTheAllowlistedPath` PASSED. |
| T5 | PASS | `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/infrastructure/jdbc/JdbcApiKeyRepository.java:27-41` (one query, joins `tenants` and `billing_plans`, `COALESCE`); `JdbcApiKeyRepositoryIT.findActiveByHashReturnsIntakeLimitWithOverride` PASSED. |
| T6 | PASS | `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/config/OtlpIntakeFilter.java:69-100` (tenant bucket, tenant permit, gateway permit, `finally`); `RateLimitFilter.java:57-61`; `SecurityConfig.java:74-75`; `OtlpIntakeFilterTest` (11 tests) PASSED. |
| T7 | PASS | `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpRequestDecoder.java:86-109` (415, 413 before the read, bounded wire and gzip streams); `OtlpRequestDecoderTest` (22 tests) PASSED, with `gzipBombStopsAtTheDecodedLimit` and `bodyOverTheLimitGives413WithoutReadingMore`. The hand decoder in place of `OtlpJsonRequest` is in "Changes during execution" (2026-12-01). |
| T8 | PASS | `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpSpanSanitizer.java:40-141`; `OtlpSpanSanitizerTest` (9 tests) PASSED. |
| T9 | PASS | `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/config/KafkaConfig.java:22-36` (`acks=all`, timeouts from `send-timeout`); `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/infrastructure/kafka/OtlpSpanRecordWriter.java:53-116`; `OtlpSpanRecordWriterTest` (6 tests) PASSED. A scratch probe with the broker at `localhost:1` and a 2 s send timeout gave 503 after 2.3 s for 1 record and for 3 records, so the 503 time does not grow with the record count. |
| T10 | PASS | `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/api/OtlpIntakeController.java:35-47` (`@AuthenticationPrincipal ApiKey`, BR-8 bodies); `GlobalExceptionHandler.java:98-107`; `SecurityConfig.java:104-106`; `OtlpIntakeIT` (7 tests) PASSED against a Kafka Testcontainer. |
| T11 | PASS | `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/domain/Tenant.java:30-35`; `PlanResponse.java:21-25`; `TenantControllerIT.tenantShowsEffectiveIntakeLimit` PASSED. |
| T12 | PASS | `OtlpSpanParserTest.readsGatewayRecord` PASSED. No parser code changed; only the comments of `SpanLinkConfig.java:13` and `OtelSpanWorker.java:30`. |
| T13 | PASS | `/home/allan/developer/cartogra/services/topology/src/main/resources/db/migration/V019__create_span_intake_stats.sql:1-16`; `JdbcSpanIntakeStatsRepository.java:24-35` (throttled upsert); `SpanIntakeStatsRepositoryIT.touchIsThrottledToOneMinute`, `RowLevelSecurityIT.theSpanIntakeStatsSeeOnlyTheBoundTenant` PASSED. |
| T14 | PASS | `/home/allan/developer/cartogra/services/topology/src/main/java/io/cartogra/topology/domain/ObservedDependencyService.java:108`; `ObservedDependencyServiceTest.ingestTouchesIntakeStatsOncePerBatch` PASSED. |
| T15 | PASS | `SpanIntakeStatusController.java`, `SpanIntakeStatusService.java` (three queries, no loop); `JdbcDependencyRepository.java:70-78`; `SpanIntakeStatusControllerIT.returnsLastSpanAndCounts` and `aTenantWithoutSpansGetsNullAndZeros` PASSED. |
| T16 | PASS | `SpanLinkProperties.java:14`; `services/topology/src/main/resources/application.yml:58`; `SpanLinkPropertiesTest.defaultTtlIsTwentyFourHours` PASSED. |
| T17 | PASS | `helm lint infra/helm/cartogra` passed. `rg -n 'kafka\|CARTOGRA_TENANT_ID\|no-self' infra/helm/cartogra/charts/collector` has no match (rc 1). The `collector:` block of `values-production.yaml` has no match. |
| T18 | PASS | `docker compose -f infra/docker-compose/docker-compose.dev.yml config -q` rc 0. `docker-compose.yml` gives rc 0 only with values for its required secrets (see section 4). The `rg` search of `otel-collector.yml` has no match. `rg CARTOGRA_TENANT_ID infra/ seed/` has no match. |
| T19 | PASS | `/home/allan/developer/cartogra/seed/halcyon-pay/app/tracing.ts:21-27,39-48`; `server.ts:78-88`; `tracing.test.ts › sends the API key header and skips the exporter without a key` passed; seed `pnpm typecheck && pnpm test` rc 0 (92 tests). |
| T20 | PASS | `helm lint infra/helm/halcyon --set image.tag=x` passed. The render has 21 Deployments and 21 `optional: true` Secret volumes. `HALCYON_OTLP_API_KEY` occurs 42 times. The volume form is in "Changes during execution". |
| T21 | PASS | `/home/allan/developer/cartogra/frontend/src/components/ApiKeyCreateDialog.tsx:46-48,103`; `useApiKeys.ts:8-15`; `ApiKeyCreateDialog.test.tsx › sends the fixed scope` passed. |
| T22 | PASS | `settings.connections.tsx:67,139-142,347-350`; `OtelIntakeDialog.tsx`; `OtelIntakeSnippet.tsx:6-14`; `OtelIntakeDialog.test.tsx › lists keys, creates one, and shows the snippet once` and `shows no create or revoke control to a member` passed. |
| T23 | PASS | `/home/allan/developer/cartogra/frontend/src/components/OtelIntakeStatus.tsx:10-14,30-80`; `OtelIntakeStatus.test.tsx › shows last span, counts, and limit` and `shows the limit per second for Business` passed. |
| T24 | PASS | `settings.connections.test.tsx › opens the OpenTelemetry dialog` passed. |
| T25 | PASS | `pnpm test:e2e`: `otel-intake.spec.ts` passed (11 passed, 2.0 min, services of this round on 8080). |
| T26 | PASS | Same run: `demo-flow.spec.ts` passed. |
| T27 | PASS | The four OpenAPI files parse as OpenAPI 3.1.0. `POST /api/otlp/v1/traces` has 200, 400, 401, 403, 408, 413, 415, 429, 503 and `apiKeyAuth`. `/span-intake/status` is in the Topology file. `GatewayEnvelopeContractTest` (3 tests) and `ContractEnvelopeContractTest` PASSED. |
| T28 | PASS | `rg -q 'ADR-0035' docs/adr/0029-observed-edges-from-otel-spans.md docs/adr/README.md` rc 0. |
| T29 | PASS | The `rg` check of T29 rc 0. |
| T30 | PASS | `application.yml:71-72`; `SecurityConfig.java:80` (ERROR dispatch); `GatewayErrorController.java:31-45`; `OtlpRequestDecoder.java:102-105`; `OtlpIntakeIT.stalledBodyGives408AndFreesPermits` PASSED (two stalled requests get 408 `OTLP_TIMEOUT` in less than 12 s, a third request gets 503 while they wait, then 200). `slowBodyGives408AfterTheReadTimeout` and `blockedReadThatTimesOutGives408` PASSED. See M-1 for a side effect. |
| T31 | PASS | `OtlpRequestDecoder.java:276-286,496-515`; `OtlpRequestDecoderTest.wrongShapeJsonGives400`, `knownFieldWithWrongWireTypeGives400`, `nullShapesInJsonAreAccepted`, `unknownProtobufFieldIsSkipped` PASSED. See M-3 for trailing content. |
| T32 | PASS | `OtlpIntakeIT.kafkaFailureGives503WithRetryAfter` PASSED (503, `Retry-After: 5`, envelope with a 32-hex `traceId`). The code is not compared with `SERVICE_UNAVAILABLE` (M-2). |
| T33 | PASS | `/home/allan/developer/cartogra/services/gateway/src/test/java/io/cartogra/gateway/OtlpIntakeIT.java:530-558`: the read waits for the assignment (fails after 15 s), reads to `endOffsets`, and asserts that it reached them. |
| T34 | PASS | `SpanLinkPropertiesTest.applicationYmlDefaultIsTwentyFourHours` and `ObservedDependencyServiceTest.parkedHalfExpiresAfterTwentyFourHours` PASSED. |
| T35 | PASS | `OtlpIntakeFilter.java:106-123` (count in `ConcurrentHashMap.compute`, entry removed at 0); `OtlpIntakeFilterTest.tenantPermitEntryIsRemovedWhenIdle`, `tenantPermitEntryIsRemovedWhenTheChainFails`, `parallelLimitHoldsUnderConcurrency` PASSED. |
| T36 | PASS | `ObservedDependencyService.java:98-101` (touch before `TENANT_UNKNOWN`; no touch for a missing or malformed tenant); `ObservedDependencyServiceTest.unknownTenantTouchesLastSpanThenQuarantines`, `OtelSpanWorkerIT.unknownTenantIsDeadLettered` (DLQ, counter, `last_span_at`), `OtelSpanWorkerIT.batchWithoutTenantIsDeadLetteredWithReasonAndWritesNothing` (no row), `OtelIntakeStatus.test.tsx › shows the register hint when spans arrive with no edges` PASSED. |
| T37 | PASS | `git diff HEAD -U0 -- services/gateway \| rg '^\+\s*//'` has no match. The untracked Java files of `services/` and `shared/` have no line comment. `spring-kafka-test` is gone from `services/gateway/build.gradle.kts`. `./gradlew :services:gateway:test --rerun` rc 0. |
| T38 | PASS | `/home/allan/developer/cartogra/frontend/src/components/OtelIntakeDialog.tsx:22-75` uses `useTable` and `table.FlexRender`, the same pattern as `settings.api-keys.tsx:93,134`. The `OtelIntakeDialog.test.tsx` tests and e2e `otel-intake.spec.ts` passed. |
| T39 | PASS | The check of T39 rc 0. ADR-0035 has 512 MiB (`:21`), the hand decoder (`:31`), the NetworkPolicy (`:19`), the OOM exit (`:29`), the 408 (`:27-28`), and the hint (`:53`). |

### Business rules

| ID | Result | Evidence |
|---|---|---|
| BR-1 | PASS | T17 and T18 searches. The only producer of the topic in the services is `OtlpSpanRecordWriter.java:32,67`. Helm collector traces go to `nop`; the dev collector traces go to Tempo. |
| BR-2 | PASS | `ApiKeyAuthenticationFilter` (unchanged) and `SecurityConfig.java:104-106`; `OtlpIntakeIT.refusesWrongCredentials` (revoked 401, `ci:check` 403, JWT 403, no key 401, no record); trailing slash in `ApiKeyAllowlistTest`. |
| BR-3 | PASS | `OtlpRequestDecoderTest` (415, 413 by `Content-Length`, by bytes read, by gzip output, by spans, by attributes, 408); `OtlpIntakeIT.refusesOversizeAndBrokenRequests`, `stalledBodyGives408AndFreesPermits`. |
| BR-4 | PASS | `OtlpSpanSanitizerTest` (IDs, kind, `service.name`, type, length, control character); `OtlpRequestDecoderTest.wrongShapeJsonGives400`; `OtlpIntakeIT.refusesOversizeAndBrokenRequests`. Gap: trailing content after the JSON object gives 200 (M-3). |
| BR-5 | PASS | `OtlpAttributeAllowlist.java:14-19`; `OtlpIntakeIT.writesMinimisedRecordWithKeyTenant` compares the full record and checks for no body tenant, URL, statement, name, event, or link. |
| BR-6 | PASS | `KafkaConfig.java:27-34`; `OtlpSpanRecordWriterTest` (golden file, split below the limit, three failure forms); `OtlpIntakeIT.kafkaFailureGives503WithRetryAfter`. |
| BR-7 | PASS | `OtlpIntakeFilter.java:81-99`; `OtlpIntakeFilterTest.appliesTenantBucketAndParallelLimit`, `oneTenantAtItsParallelLimitDoesNotBlockAnotherTenant`, `parallelLimitHoldsUnderConcurrency`; `OtlpIntakeIT.stalledBodyGives408AndFreesPermits` (503 while permits are held). |
| BR-8 | PASS | `OtlpIntakeIT.writesMinimisedRecordWithKeyTenant` (empty protobuf body) and `jsonAndProtobufGiveSameRecord` (`{}`). |
| BR-9 | PASS | `OtlpIntakeFilter.java:75-80`; `IntakeLimit.java:17-19`; `OtlpIntakeIT.tenantBucketIsSharedByKeys` (10 times 200, 2 times 429 with `Retry-After`, the tenant bucket in Redis, no key bucket). |
| BR-10 | PASS | T2 tests; `ApiKeyService` create rules unchanged. |
| BR-11 | PASS | `ApiKeyControllerIT.listFiltersByScope`. |
| BR-12 | PASS | `SpanIntakeStatsRepositoryIT.touchIsThrottledToOneMinute`; `ObservedDependencyServiceTest.ingestTouchesIntakeStatsOncePerBatch`. |
| BR-13 | PASS | `SpanIntakeStatusControllerIT` (2 tests); the gateway route `/api/v1/**` admits `GUEST` (`SecurityConfig.java:107`). |
| BR-14 | PASS | `SpanLinkPropertiesTest` (2 tests); `ObservedDependencyServiceTest.parkedHalfExpiresAfterTwentyFourHours`. |
| BR-15 | PASS | `TenantControllerIT.tenantShowsEffectiveIntakeLimit`. |
| BR-16 | PASS | `OtelIntakeDialog.test.tsx`, `OtelIntakeStatus.test.tsx`, e2e `otel-intake.spec.ts`. |
| BR-17 | PASS | T17 and T18 searches; `values-production.yaml` `collector:` block has no tenant. |
| BR-18 | PASS | `tracing.test.ts`; Halcyon chart render. |
| BR-19 | PASS | T28, T29, and T39 checks. |

### Scenarios

| ID | Result | Evidence |
|---|---|---|
| S-1 | PASS | T17 and T18 searches have no match. |
| S-2 | PASS | `OtlpIntakeIT.writesMinimisedRecordWithKeyTenant`: gzip protobuf with tenant B, `http.url`, `db.statement`, an event, a link, and a name; 200, empty body, one record with key A, the exact minimised JSON. |
| S-3 | PASS | `OtlpIntakeIT.jsonAndProtobufGiveSameRecord` (JSON without gzip, `{}`, record equal to the protobuf record). |
| S-4 | PASS | `OtlpIntakeIT.refusesWrongCredentials`, with `assertNoRecord` that reads to the end offsets (T33). |
| S-5 | PASS | `OtlpIntakeIT.refusesOversizeAndBrokenRequests` (5 MiB, 9 MiB gzip, 5001 spans, `text/plain`, `br`). |
| S-6 | PASS | Same test: 15-byte traceId named in the body, zero spanId, kind 9, no `service.name`, 300 characters, garbage protobuf, bad JSON, no record. |
| S-7 | PASS | `OtlpSpanSanitizerTest.keepsOnlyTheAllowlistAndSetsTheTenantOfTheKey`; the IT bodies have `telemetry.sdk.name` and get 200 with only allowlisted attributes. |
| S-8 | PASS | `OtlpSpanRecordWriterTest.recordOfTheFixtureEqualsTheGoldenFile` and `OtlpSpanParserTest.readsGatewayRecord`. |
| S-9 | PASS | `OtlpIntakeIT.kafkaFailureGives503WithRetryAfter` (HTTP seam); `OtlpSpanRecordWriterTest.sendThatNeverCompletesGives503AfterTheTimeout`. |
| S-10 | PASS | `OtlpIntakeFilterTest.appliesTenantBucketAndParallelLimit` (503, `Retry-After: 1`, chain not called). |
| S-11 | PASS | `OtlpIntakeIT.tenantBucketIsSharedByKeys`. |
| S-12 | PASS | `JdbcApiKeyRepositoryIT.findActiveByHashReturnsIntakeLimitWithOverride`; `TenantControllerIT.tenantShowsEffectiveIntakeLimit`. |
| S-13 | PASS | `ApiKeyControllerIT.adminCreatesSpansWriteKeyWithOneAuditEvent`; `ApiKeyServiceTest.createsSpansWriteKey`. |
| S-14 | PASS | `ApiKeyControllerIT.memberCannotCreateSpansWriteKey`. |
| S-15 | PASS | `ApiKeyControllerIT.listFiltersByScope`. |
| S-16 | PASS | `SpanIntakeStatsRepositoryIT.touchIsThrottledToOneMinute`. |
| S-17 | PASS | `SpanIntakeStatusControllerIT.returnsLastSpanAndCounts` (3 live and 1 deleted edge, 2 open and 1 dismissed name) and `aTenantWithoutSpansGetsNullAndZeros`. |
| S-18 | PASS | `ObservedDependencyServiceTest.parkedHalfExpiresAfterTwentyFourHours`; `SpanLinkPropertiesTest.applicationYmlDefaultIsTwentyFourHours`. |
| S-19 | PASS | `OtelIntakeDialog.test.tsx`; e2e `otel-intake.spec.ts` (snippet with origin, header, sampler; key shown one time; row in the list). |
| S-20 | PASS | `OtelIntakeStatus.test.tsx › shows last span, counts, and limit`. |
| S-21 | PASS | e2e `otel-intake.spec.ts` (random body tenant, edge count +1 in the e2e tenant, last span, 401 after the revoke); `demo-flow.spec.ts`. |
| S-22 | PASS | `tracing.test.ts`. |
| S-23 | PASS | ADR-0035, the ADR-0029 amendment (`:23`), roadmap 5.9 (`/home/allan/developer/cartogra/docs/roadmap.md:190`). |

### Acceptance criteria

| ID | Result | Evidence |
|---|---|---|
| AC-1 | PASS | `plan.md:2`; the current branch. |
| AC-2 | PASS | S-4. |
| AC-3 | PASS | S-2, S-21. |
| AC-4 | PASS | S-1, BR-17. |
| AC-5 | PASS | S-6, S-7. |
| AC-6 | PASS | S-2. |
| AC-7 | PASS | S-5. |
| AC-8 | PASS | S-9, S-10. |
| AC-9 | PASS | S-11, S-12. |
| AC-10 | PASS | S-8. |
| AC-11 | PASS | S-19, S-20, S-21. |
| AC-12 | PASS | S-18. |
| AC-13 | PASS | S-22. |
| AC-14 | PASS | T27, T28, T29, T39. |
| AC-15 | PASS | `./gradlew build --continue --rerun-tasks`: all modules except the gateway tests passed (1568 PASSED). The 7 `OtlpIntakeIT` tests failed because the Kafka Testcontainer did not start (`sh: /tmp/testcontainers_start.sh: Text file busy`, exit 126), an environment fault. `./gradlew :services:gateway:test --rerun` then gave rc 0: 237 PASSED, 0 FAILED, 0 SKIPPED. |
| AC-16 | PASS | `pnpm lint && pnpm typecheck && pnpm test && pnpm build` rc 0 (62 files, 536 tests). |
| AC-17 | PASS | seed rc 0 (8 files, 92 tests). |
| AC-18 | PASS | `pnpm test:e2e`: 11 passed (2.0 min). |
| AC-19 | PASS | Both `helm lint` commands passed. |
| AC-20 | UNVERIFIED | The `code-review` skill runs after this report. |
| AC-21 | UNVERIFIED | No `/security-review` result for the final diff. |

## 3. Findings

### Status of the round 2 findings

| ID | Status | Evidence |
|---|---|---|
| N-1 (major, stalled body) | FIXED | T30. `stalledBodyGives408AndFreesPermits` PASSED in 10.2 s. |
| N-2 (minor, audit changes not logged) | FIXED | `plan.md:734-737` record the limits, the NetworkPolicy, the OOM exit, and the `ApiKey` principal. |
| N-3 (minor, wrong-shape JSON gives 200) | FIXED | T31. |
| F-2 (minor, "No spans yet" for a tenant without nodes) | FIXED | T36. |
| F-3 (minor, no HTTP test of the Kafka 503) | FIXED | T32 (see M-2 for a weak assertion). |
| F-4 (minor, `assertNoRecord` can pass without a read) | FIXED | T33. |
| F-5 (minor, S-18 test) | FIXED | T34. |
| F-6 (minor, stale docs) | FIXED | T39 check rc 0. |
| F-7 (minor, deviations not logged) | FIXED | `plan.md:732-733`; `spring-kafka-test` removed. |
| Code review: inline comments, raw table, tenant permit map | FIXED | T37, T38, T35. |

### M-1 (minor): the 10 s socket timeout also cuts the keep-alive time of all gateway connections from 60 s to 10 s

- Location: `/home/allan/developer/cartogra/services/gateway/src/main/resources/application.yml:71-72`.
- Problem: Spring Boot uses `server.tomcat.connection-timeout` as the keep-alive timeout when `server.tomcat.keep-alive-timeout` is not set. Thus T30 changes the idle close of each gateway connection, not only the read of a stalled body. Traefik sends `/api` straight to the gateway (rendered `Ingress cartogra`). Traefik keeps idle upstream connections for longer than 10 s (90 s by default). A POST that Traefik sends on a connection at the moment that Tomcat closes it can fail with 502, and Traefik does not send a POST again. The risk existed with 60 s, but the window now occurs six times as often. ADR-0035:28 and `services/gateway/CONTEXT.md:121` record the read timeout, but not this keep-alive effect.
- Evidence: on the local gateway of this round, an idle keep-alive connection after `GET /actuator/health` was closed by the server after 11.0 s (`ka` probe in the scratchpad, section 6). Round 2 measured the old timeout at 60 s.
- Fix: set `server.tomcat.keep-alive-timeout` explicitly, above the idle time of Traefik (for example `${GATEWAY_KEEP_ALIVE_TIMEOUT:120s}`). This keeps the 10 s read bound of T30. Record the value in ADR-0035 and the gateway CONTEXT.md.

### M-2 (minor): the Kafka 503 test does not check the error code

- Location: `/home/allan/developer/cartogra/services/gateway/src/test/java/io/cartogra/gateway/OtlpIntakeIT.java:227`.
- Problem: the test asserts that `error.code` is not blank. T32 "Done when" asks for the envelope of `GlobalExceptionHandler`. The test also passes if another handler writes a different code.
- Fix: assert `error.code` equal to `SERVICE_UNAVAILABLE` and the message of `OtlpSpanRecordWriter.unavailable`.

### M-3 (minor): OTLP/JSON with trailing content after the object gives 200

- Location: `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpRequestDecoder.java:324-326`.
- Problem: the decoder checks the closing `}` of the top object, but it does not check that no token follows. BR-4 says that a body that is not a valid `ExportTraceServiceRequest` gives 400. A client with a broken exporter (for example two objects in one body) gets 200, and only the first object is stored.
- Evidence: a scratch call of `OtlpRequestDecoder.decode` (`Trail.java` in the scratchpad) accepted `{"resourceSpans":[]} not json` and `{"resourceSpans":[]}{"x":`.
- Fix: after the top `END_OBJECT`, require `parser.nextToken() == null`, else throw `OtlpIntakeException.malformed`. Add a case to `OtlpRequestDecoderTest.wrongShapeJsonGives400`.

## 4. Checklist problems

- AC-20, AC-21, and the `/code-review` Verification line are not ticked. That is correct.
- T18 and the Verification line name `docker compose ... config -q` for `docker-compose.yml`. Without values for the required secrets (`CARTOGRA_APP_PASSWORD`, `JWT_SECRET`, and others), the command fails, also with `.env.example`. With dummy values it gives rc 0. The tick is acceptable, but the plan does not say how to run the check.
- The T37 check (`git diff HEAD`) does not see untracked files. I ran the search on the untracked Java files too: no match. One `//` comment is in `/home/allan/developer/cartogra/frontend/src/components/OtelIntakeStatus.tsx:34`. `.claude/rules/frontend.md` has no comment rule, so this is not a defect.
- AC-15: the full build of this round failed once on a Testcontainers start fault (see AC-15). The tick stays valid after the gateway rerun.
- No tick without evidence. No passed item without a tick.

## 5. Out-of-plan changes

No change touches an item of "Out of scope". `infra/perf/publish-spans.sh` shows in `git diff origin/main` only because `origin/main` moved ahead; this branch does not change it.

These changes are not in the `Files` list of a task:

- `/home/allan/developer/cartogra/services/gateway/src/main/java/io/cartogra/gateway/api/GatewayErrorController.java`, `/home/allan/developer/cartogra/services/gateway/src/test/java/io/cartogra/gateway/api/GatewayErrorControllerTest.java`, `/home/allan/developer/cartogra/services/gateway/src/test/java/io/cartogra/gateway/ErrorEndpointIT.java`, `SecurityConfig.java:80` (ERROR dispatch), and `application-integration-test.yml:47-49`. The `Change` of T30 names them, and `plan.md:741` records them.
- `/home/allan/developer/cartogra/infra/helm/cartogra/charts/kafka/templates/networkpolicy.yaml`, `charts/kafka/values.yaml:14-25`, and `values-production.yaml:16` (`-XX:+ExitOnOutOfMemoryError`). `plan.md:735-736` record them as user decisions. The NetworkPolicy admits each workload that the render connects to `kafka:9092` (gateway, registry, topology, contract, ingestion, and kafka).
- `OtlpAttributeAllowlist.java`, `ErrorCodes.OTLP_TIMEOUT`, and `OtlpIntakeProperties` fields `maxAttributes`, `maxConcurrentPerTenant`, `readTimeout` (`plan.md:734`).
- From round 1, still true: `AbstractGatewayIT.java` (`max_connections=300`, `seedTenant`), `AppConfig.java:26`, `JdbcTenantRepository.java:49-67`, `TenantResponse.java:11`, `test-schema.sql`, the `ApiKey` constructor change in four gateway tests, `UnresolvedSpanServiceServiceTest.java:45`, and `ApiKeyControllerIT.java`.

Assertion changes in existing tests: the TTL changes from 5 min to 24 h (`UnresolvedSpanServiceServiceTest.java:45`, `ObservedDependencyServiceTest`) have BR-14. The new `scope` argument in `ApiKeyServiceTest` has BR-11. The `ApiKey` constructor changes add only the `IntakeLimit` argument (BR-9). The new assertions in `OtelSpanWorkerIT` have BR-12 and T36.

## 6. Commands that I ran

| Command | Result |
|---|---|
| `git status --short`; `git diff --stat origin/main`; `git log HEAD..origin/main`; diffs of the changed files | 76 changed files and the untracked files. `origin/main` is 2 commits ahead (`publish-spans.sh` only). |
| `ss -ltnp`; `docker ps` | Nothing on 8080 to 8085 before the run. The compose infra of the user runs. |
| `./gradlew build --continue --rerun-tasks` | rc 1 after 4 min 32 s: 1568 PASSED, 9 FAILED lines (the 7 `OtlpIntakeIT` tests and the task lines), 0 SKIPPED. Cause: the Kafka Testcontainer did not start (`Text file busy`, exit 126). All other modules passed. |
| `./gradlew :services:gateway:test --rerun` | rc 0, 1 min 58 s: 237 PASSED, 0 FAILED, 0 SKIPPED. `OtlpIntakeIT` 7 of 7 PASSED. |
| `cd frontend && pnpm lint && pnpm typecheck && pnpm test && pnpm build` | rc 0 (62 files, 536 tests). |
| `pnpm vitest run` of the four named frontend test files, verbose | 29 passed, with each named test of T21 to T24 and T36. |
| `cd seed/halcyon-pay && pnpm typecheck && pnpm test`; `vitest run test/tracing.test.ts` | rc 0 (92 tests); the named test passed. |
| `helm lint infra/helm/cartogra`; `helm lint infra/helm/halcyon --set image.tag=x` | Both passed. |
| `helm template infra/helm/halcyon --set image.tag=x` with `rg -c` | 42 `HALCYON_OTLP_API_KEY`, 21 `optional: true`, 21 Deployments. |
| `helm template t infra/helm/cartogra -f values-production.yaml --set alerting.email.to=x@example.com` with a YAML scan | NetworkPolicies and Kafka clients as in section 5; the gateway has `SPRING_KAFKA_BOOTSTRAP_SERVERS: kafka:9092`; `/api` goes from Traefik to the gateway. |
| `docker compose -f infra/docker-compose/docker-compose.dev.yml config -q` | rc 0 (no container started). |
| `docker compose -f infra/docker-compose/docker-compose.yml config -q` | rc 1 without the required secrets; rc 0 with dummy values (no container started). |
| `rg` checks of T17, T18, T28, T29, T37, T39; `rg CARTOGRA_TENANT_ID infra/ seed/` | As specified; no match where none is expected. |
| Python YAML scan of the four OpenAPI files | All OpenAPI 3.1.0; intake responses and paths as in T27. |
| Scratch `Probe.java` (`OtlpSpanRecordWriter` with the broker at `localhost:1`, send timeout 2 s) | 503 after 2315 ms (1 record) and 2325 ms (3 records). |
| Scratch `Trail.java` (`OtlpRequestDecoder.decode` on JSON with trailing content) | Both trailing-content bodies accepted (M-3). |
| `./gradlew bootRun --parallel` (dev profile, compose infra of the user) | Five services started; stopped after the checks; ports free after. |
| Scratch keep-alive probe against `localhost:8080` | The gateway closed an idle keep-alive connection after 11.0 s (M-1). |
| `cd frontend && pnpm test:e2e` | 11 passed (2.0 min), with `otel-intake.spec.ts` and `demo-flow.spec.ts`. |

## Code review

Fixed point: `origin/main`. Diff: `git diff origin/main` and the untracked files. Note: HEAD is behind `origin/main` (#260), so the diff shows `infra/perf/publish-spans.sh` as a reverse change. The branch does not change that file.

### Standards

The diff breaks no AGENTS.md rule:

- **SecurityContextHolder:** the new uses are only in filters (`OtlpIntakeFilter.java:73`, `RateLimitFilter.java:57`).
- **Query in a loop:** none on a request path. The gateway key lookup is one JOIN query. `touch()` runs only in the Kafka worker.
- **PageResult:** the registry list endpoint still uses `PageResult`.
- **PII:** no new field shows PII.
- **Kafka envelope:** the spans topic is an exception that ADR-0029 documents.

**Hard violations** (backend.md: "NEVER return `null`", use `Optional` when the value can be absent):

1. `services/gateway/src/main/java/io/cartogra/gateway/api/GatewayErrorController.java:52-61`: `findIntakeException` returns `null`.
2. `services/gateway/src/main/java/io/cartogra/gateway/infrastructure/kafka/OtlpSpanRecordWriter.java:203-206`: `currentTraceparent` returns `null`.
3. `services/gateway/src/main/java/io/cartogra/gateway/domain/OtlpRequestDecoder.java:487`: `scalarText` returns `null`. It is `@Nullable`, but the rule has no exception for that. Minor.

**Possible violation:**

4. AGENTS.md says that controllers take `@AuthenticationPrincipal Actor`. `OtlpIntakeController.java:37` takes `@AuthenticationPrincipal ApiKey`. An API key is not a user, so this is a gap in the rule more than a breach. The user must decide.

**Judgement calls (baseline smells):**

5. Duplicated Code: the OTLP path check is in four places: `OtlpIntakeFilter.isOtlpPath`, `GatewayErrorController.isOtlpPath` (73-78), `SecurityConfig` (`OTLP_TRACES_PATH, OTLP_TRACES_PATH + "/"`), and the `@PostMapping` of `OtlpIntakeController`.
6. Duplicated Code: the code that writes the error envelope with `X-Trace-Id` and `Retry-After` is in three places: `GlobalExceptionHandler.handleOtlpIntake`, `GatewayErrorController.respond`, and `OtlpIntakeFilter.writeBusy`.
7. Duplicated Code: the rule "the tenant override wins over the plan" is in two places: the SQL `COALESCE` in `gateway/infrastructure/jdbc/JdbcApiKeyRepository.java:28-29`, and `Tenant.intakeLimit()`.
8. Data Clumps: `IntakeBatch.Span` and `SanitizedBatch.Span` have the same fields (`traceId, spanId, parentSpanId, kind, attributes`).
9. Duplicated Code: `frontend/src/components/OtelIntakeDialog.tsx:41-198` copies the columns, the table markup, and the revoke `ConfirmDialog` from `routes/_authenticated/settings.api-keys.tsx`.
10. Duplicated Code: `formatLastSpan` in `OtelIntakeStatus.tsx:269-277` repeats the logic of `relativeTime` in `lib/audit-format.ts:107`.
11. Primitive Obsession: `'spans:write'` is in `ApiKeyCreateDialog.tsx:15` and in `OtelIntakeDialog.tsx:20`. The `scope` parameters of the registry `list` method and of the repository are plain nullable `String` values with no annotation.

Total: 11 (3 hard, 1 rule gap, 7 judgement calls). Worst: #5. A change to the path can update the security matcher and miss the filter or the error controller.

### Spec

The main path matches the spec: BR-1 to BR-19, the accepted amendments, and the named tests of T1 to T39 are in the diff.

**(a) Missing or partial:**

1. T38: "Done when: The tests pass and `OtelIntakeDialog.tsx` has no raw `<table>`." The dialog uses `useTable`, but it still renders raw `<table>/<tr>/<td>` at `frontend/src/components/OtelIntakeDialog.tsx:141`, the same as `settings.api-keys.tsx:134`. Fix the code or the check, and record the decision in `## Changes during execution`.

**(b) Scope creep:** none. The `spans:write` checkbox (decision 19), `GatewayErrorController` (T30 amendment of 2026-12-01), the Kafka NetworkPolicy, and `ExitOnOutOfMemoryError` (amendments of 2026-12-01) are all in the spec.

**(c) Implemented, but looks wrong:**

2. The amendment says: "It is defense in depth, not the trust model of decision 2." The comment at `infra/helm/cartogra/charts/kafka/values.yaml:14-15` says that the policy "is what makes the gateway the only writer of cartogra.observability.spans". ADR-0035:19 has the correct statement.
3. BR-4: "An allowlisted string value is longer than 256 characters, or has a control character" is a fault. `addFirstOfKey` (`OtlpRequestDecoder.java:292`) keeps the first copy of each key and drops the other copies silently. The sanitizer (`OtlpSpanSanitizer.java:772-782`) checks only the copy that it keeps. Thus a request with a bad duplicate gets 200, not 400. The bad value is not stored, so the risk is low.
4. `OtlpIntakeFilter.java:71-74` does not check `spans:write` before it uses the tenant bucket and the permits. Only the filter order makes it correct, because `ApiKeyAuthenticationFilter.java:76` rejects a wrong scope first. This is a weak guard, not a defect.

Total: 4 (1 partial, 0 scope creep, 3 questionable). Worst: #3, duplicate allowlisted attributes skip the checks of BR-4.

**Summary:** Standards: 11 findings. The worst is #5, the OTLP path check in four places. Spec: 4 findings. The worst is #3, duplicates skip BR-4.
