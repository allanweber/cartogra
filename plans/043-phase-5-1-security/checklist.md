# Checklist: Phase 5.1 security: webhook SSRF pin, notification escape, deleted-tenant keys
Plan: [plan.md](./plan.md)

## Tasks
- [x] T1 Add `httpclient5` to contract, and move the webhook client to Apache HttpClient 5 with no redirects: S-4 and S-5 pass
- [x] T2 Add the pinned `DnsResolver` and the extended blocklist: S-1, S-2, and S-3 pass
- [x] T3 Add `contract.notifications.base-url`, and set `FRONTEND_BASE_URL` in Helm and compose: S-10 passes
- [x] T4 Render one text for each channel, with the escape and the limits: S-6 to S-9 pass
- [x] T5 Filter deleted tenants in the gateway key lookup: S-11 passes
- [x] T6 Tick I1, I6, and I7 in `docs/roadmap.md`, Phase 5.1

## Acceptance criteria
- [x] AC-1 The rebind test (S-1) passes: the connection uses only the checked address
- [x] AC-2 `<!channel>` in a service name is literal text in the Slack text (S-6)
- [x] AC-3 The Java code of the contract service has no `cartogra.dev` text (S-10)
- [x] AC-4 The API key of a deleted tenant gets a 401 (S-11)

## Verification
- [x] `./gradlew :services:contract:build :services:gateway:build`
- [x] `helm template` of the chart renders `FRONTEND_BASE_URL` for contract
