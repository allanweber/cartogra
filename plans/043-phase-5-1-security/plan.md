# Phase 5.1 security: webhook SSRF pin, notification escape, deleted-tenant keys
Issue: none  ·  Branch: `fix/phase-5-1-security`

## Linked issue
None. Phase 5.1 has no GitHub issue. The PR ticks the three security boxes of `docs/roadmap.md`, "Phase 5.1 — Contract follow-ups".

## Branch name
`fix/phase-5-1-security`, from `main`. One PR for I1, I6, and I7.

## Problem
The Phase 5 gate (`plans/038-phase-5-gate/record.md`, `/improve` table) found three security items with the triage "next-phase". The gate stays closed. These items do not reopen it.

- **I1**: `WebhookNotificationSender.ensurePublicDestination` resolves the host. Then the JDK `HttpClient` resolves the host again. A DNS rebind gives a public address to the check and a private address to the connection. The blocklist also misses carrier-grade NAT, benchmark, reserved, NAT64, and 6to4 ranges.
- **I6**: `BreakingChangeMessage` puts the service name, the spec paths, and other values into Slack and Teams text with no escape. A service name `<!channel>` pings a full Slack channel. A value `<https://evil|Open>` makes a false link. The text has no length limit. `BASE_URL` is `https://cartogra.dev` in the code.
- **I7**: `JdbcApiKeyRepository.findActiveByHash` (gateway) does not filter deleted tenants. No code soft-deletes a tenant today, so the risk is low.

## Solution
- I1: Send webhooks with Apache HttpClient 5. A custom `DnsResolver` resolves the host one time, checks each address against the blocklist, and returns only the checked addresses. The connection uses those addresses. TLS and SNI still use the hostname. Redirects are off.
- I6: `BreakingChangeMessage` keeps the raw values and renders one text for each channel. Each value from outside the code is escaped for the channel and cut to a maximum length. The base URL comes from the configuration.
- I7: Add `t.deleted_at IS NULL` to the gateway lookup.

## Out of scope
- The test endpoint returns the HTTP status of each attempt (record row I1). With the pin, only public hosts give a status. No change.
- A host allowlist for Slack and Teams.
- The Teams payload format (`{"text": ...}`) and the retirement of the Office 365 connectors.
- The registry `api_keys` queries. They use the `tenant_id` of the JWT, not a key lookup.
- I4 and the other Phase 5.1 rows.

## Business rules
### I1: webhook SSRF
- **BR-1**: The webhook client is Apache HttpClient 5 (`org.apache.httpcomponents.client5:httpclient5`), through Spring `HttpComponentsClientHttpRequestFactory`. The root `build.gradle.kts` fixes httpclient5 5.6.5, httpcore5 5.4.4, and httpcore5-h2 5.4.4 in its list of CVE overrides. The BOM version (5.5.2 with httpcore5 5.3.6) has CVE-2026-54399 and CVE-2026-54428.
- **BR-2**: A `DnsResolver` of the webhook client resolves the host and checks each address with BR-4. If one address is blocked, the resolver throws `BlockedDestinationException` and the client opens no connection. If all addresses pass, the resolver returns them, and the client connects only to them. The code does not resolve the host a second time.
- **BR-3**: The client does not follow redirects (`disableRedirectHandling()`). A 3xx response is a final `FAILED` attempt with the code `HTTP_3xx`, and it gets no retry.
- **BR-4**: The blocklist refuses these addresses:
  - The current checks: loopback, link-local, site-local, any-local, multicast, and `fc00::/7`.
  - IPv4: `0.0.0.0/8`, `100.64.0.0/10`, `192.0.0.0/24`, `198.18.0.0/15`, `240.0.0.0/4` (this includes `255.255.255.255`).
  - IPv6: `64:ff9b::/96`, `64:ff9b:1::/48`, `2002::/16`. The full prefix is blocked. The code does not decode the IPv4 address inside it.
  - An IPv4-mapped IPv6 address (`::ffff:a.b.c.d`) is checked as IPv4. Java gives an `Inet4Address` for it, and a unit test confirms this.
- **BR-5**: If `contract.notifications.allow-local-webhooks` is `true` and the host is `localhost` or `127.0.0.1`, the resolver accepts the loopback address. If the flag is `false`, these hosts are blocked, as today.
- **BR-6**: The timeouts do not change: 3 s to connect, and 5 s to read the response.
- **BR-7**: A blocked destination keeps the current result: one `FAILED` attempt with the code `BLOCKED_DESTINATION`, and no retry (T14 of plan 038). The exception from the resolver must arrive at the `BlockedDestinationException` catch, and not at the `RestClientException` catch. Unwrap the cause if Spring wraps it.

### I6: notification text
- **BR-8**: `BreakingChangeMessage` keeps the raw parts and gives `slackText()`, `teamsText()`, and `emailText()`. `BreakingChangeNotifier` sends the text of each channel to its sender.
- **BR-9**: These values come from outside the code, and each one is escaped: the service name, the rule id, the change message, the method, the path, the location, the baseline version, and the consumer names and ids. The fixed text and the contract URL are not escaped.
- **BR-10**: Slack escape: `&` → `&amp;`, `<` → `&lt;`, `>` → `&gt;`. The order is `&` first.
- **BR-11**: Teams escape: put a backslash before each of these characters: `\`, `*`, `_`, `[`, `]`, `(`, `)`, `#`, the backtick, `<`, and `>`. The backslash itself goes first.
- **BR-12**: The email text has no escape. It is plain text.
- **BR-13**: Length limits, the same for all channels:
  - Each value from BR-9 is cut to 200 characters, with `…` at the end. The cut is made before the escape.
  - A maximum of 20 changes. If there are more, the next line is `… and N more`.
  - A maximum of 20 consumer names. If there are more, the list ends with `… and N more`.
  - The full text is cut to 3,500 characters, with `…` at the end. The contract link must stay in the text, so the cut is made on the body before the link line.
- **BR-14**: The base URL comes from `contract.notifications.base-url`, `${FRONTEND_BASE_URL:http://localhost:3006}`, validated with `@NotBlank`. A slash at the end is removed. The constant `BASE_URL` is deleted. The Java code of the contract service has no `cartogra.dev` text after this change.
- **BR-15**: Helm: the contract chart `values.yaml` sets `FRONTEND_BASE_URL: "https://{{ .Values.global.host }}"`, the same as the gateway chart. Compose: the `contract` service gets `FRONTEND_BASE_URL`, with the same value as the gateway.

### I7: deleted tenant
- **BR-16**: `JdbcApiKeyRepository.findActiveByHash` (gateway) adds `AND t.deleted_at IS NULL`. A key of a soft-deleted tenant gets no match, so the request gets a 401.

## Scenarios
### S-1: The connection uses only the checked address (BR-2)
- Given a fake DNS that gives `93.184.216.34` on the first call and `10.0.0.5` on each call after it
- When the sender posts to `https://hooks.example.test/x`
- Then the DNS gets exactly one call
- And the client connects only to `93.184.216.34`

### S-2: A blocked address opens no connection (BR-2, BR-7)
- Given a host that resolves to `100.64.1.1`
- When the sender posts to it
- Then no connection opens
- And one `FAILED` attempt has the code `BLOCKED_DESTINATION`

### S-3: The blocklist ranges (BR-4)
- Each of these addresses is blocked: `0.1.2.3`, `100.64.0.1`, `100.127.255.254`, `192.0.0.8`, `198.18.0.1`, `198.19.255.254`, `240.0.0.1`, `255.255.255.255`, `64:ff9b::a00:1`, `64:ff9b:1::1`, `2002:a00:1::1`, `::ffff:10.0.0.1`, `fd00::1`, `169.254.169.254`, `127.0.0.1`, `10.1.1.1`
- Each of these addresses passes: `100.63.255.255`, `100.128.0.1`, `198.17.255.255`, `198.20.0.1`, `8.8.8.8`, `2606:4700::1111`

### S-4: Redirects are not followed (BR-3)
- Given a local webhook that returns `302` with `Location: http://127.0.0.2/`
- When the sender posts to it
- Then one `FAILED` attempt has the code `HTTP_302`
- And the client sends no request to the `Location`

### S-5: Local webhooks in dev (BR-5)
- Given `allow-local-webhooks: true`
- When the sender posts to a WireMock on `localhost`
- Then the attempt is `SENT`
- Given `allow-local-webhooks: false`
- Then the attempt is `FAILED` with `BLOCKED_DESTINATION`

### S-6: Slack markup is literal (BR-9, BR-10)
- Given a service name `<!channel> & <https://evil|Open>`
- Then `slackText()` has `&lt;!channel&gt; &amp; &lt;https://evil|Open&gt;`
- And `slackText()` has no `<` from a value

### S-7: Teams markup is literal (BR-11)
- Given a path `/a/[x](https://evil)/*b*`
- Then `teamsText()` has `/a/\[x\]\(https://evil\)/\*b\*`
- And the contract URL in `teamsText()` has no backslash

### S-8: Email is raw (BR-12)
- Given the service name of S-6
- Then `emailText()` has the name with no change

### S-9: The limits (BR-13)
- Given a service name of 500 characters
- Then the text has the first 200 characters and `…`
- Given 35 changes
- Then the text lists 20 changes and the line `… and 15 more`
- Given 20 changes, each with a path of 200 characters
- Then each text has 3,500 characters or fewer
- And each text ends with the contract link line

### S-10: The base URL (BR-14)
- Given `contract.notifications.base-url: https://example.test/`
- Then the link is `https://example.test/contracts/<contractId>`
- And a `grep` for `cartogra.dev` in `services/contract/src/main/java` finds nothing

### S-11: The key of a deleted tenant (BR-16)
- Given an active API key of a tenant
- When the tenant gets `deleted_at = now()`
- Then `findActiveByHash` returns empty
- And an OTLP request with the key gets a 401

## Tests
- Unit tests (no containers): `WebhookNotificationSenderTest` for S-3 and the resolver of S-1 and S-2, and `BreakingChangeMessageTest` for S-6 to S-10.
- Integration tests: `WebhookNotificationSenderIT` for S-1, S-2, S-4, and S-5 with WireMock. A gateway IT for S-11.
- No e2e test. No UI changes.

## Files
- `services/contract/build.gradle.kts`: add `httpclient5`. Read `.claude/rules/infra.md` first.
- `services/contract/.../infrastructure/slack/WebhookNotificationSender.java`, and a new resolver class next to it.
- `services/contract/.../config/NotificationWebhookProperties.java`: add `baseUrl`.
- `services/contract/.../domain/BreakingChangeMessage.java`, `BreakingChangeNotifier.java`.
- `services/contract/src/main/resources/application.yml`.
- `infra/helm/cartogra/charts/contract/values.yaml`, `infra/docker-compose/docker-compose.yml`.
- `services/gateway/.../infrastructure/jdbc/JdbcApiKeyRepository.java`.
- `docs/roadmap.md`: tick I1, I6, and I7.

## Changes during execution
- 2026-12-09: BR-1 changed. The BOM gave httpclient5 5.5.2 with httpcore5 5.3.6, and the Trivy scan of the contract image found CVE-2026-54399 and CVE-2026-54428 (HIGH). The user chose to upgrade httpclient5 to 5.6.5. The BOM also fixes the httpcore5 version, so httpcore5 and httpcore5-h2 get 5.4.4 too, in the root list of CVE overrides.
