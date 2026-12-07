# Cartogra — Build in Public (BIP) Format Guide

This file is the canonical reference for all BIP artifacts. Every BIP planning session must cover all applicable channels.

## Posts

68 posts: 0 published, 49 draft, 19 planned. The list is in build order. Update the row when you add a post, change its channels, or publish it.

- **planned:** the story is not done. The file is an outline.
- **draft:** the text is ready to publish.
- **published:** the post is live. The file has a `published_at` date.

| Task | Post | Status | Blog | X | Instagram | LinkedIn | Video |
|---|---|---|:-:|:-:|:-:|:-:|:-:|
| 0.0-01 | [Why Service Catalogs Drift (And How to Stop It)](0.0-01-why-service-catalogs-drift.md) | draft | ✓ | ✓ | ✓ | ✓ |  |
| 0.0-02 | [ADRs and Building in Public: Documenting the Decisions, Not Just the Code](0.0-02-adrs-and-build-in-public.md) | draft | ✓ | ✓ | ✓ | ✓ |  |
| 0.0-03 | [README Diagram and Project Board Update](0.0-03-readme-diagram-and-project-board.md) | draft |  | ✓ | ✓ | ✓ |  |
| 0.0-04 | [Problem Framing Video Outline](0.0-04-problem-framing-video-outline.md) | draft |  |  |  |  | ✓ |
| 0.0-05 | [Cartogra Is Built in Public: Where It Started](0.0-05-building-in-public-starts.md) | draft | ✓ | ✓ |  | ✓ |  |
| 0.0-06 | [Cartogra Architecture Deep Dive: Data Model and Kafka](0.0-06-architecture-data-model.md) | draft | ✓ | ✓ |  | ✓ |  |
| 0.0-07 | [PostgreSQL vs. a Graph Database](0.0-07-postgresql-vs-graph-db.md) | draft | ✓ | ✓ | ✓ | ✓ | ✓ |
| 0.0-08 | [Spring Data JDBC: Why Explicit SQL Beats ORM Magic](0.0-08-spring-data-jdbc-rationale.md) | draft | ✓ | ✓ | ✓ | ✓ | ✓ |
| 0.0-09 | [SCM Provider SPI ADR](0.0-09-scm-spi-adr.md) | draft | ✓ | ✓ | ✓ | ✓ | ✓ |
| 0.0-10 | [GitHub vs Azure DevOps Provider Comparison](0.0-10-provider-comparison.md) | draft | ✓ | ✓ | ✓ | ✓ | ✓ |
| 0.0-11 | [Every API Response Carries a Trace ID — Here's Why, and How](0.0-11-envelope-and-trace-id.md) | draft | ✓ | ✓ | ✓ | ✓ | ✓ |
| 0.0-12 | [Auth Lives in the Gateway, and Nowhere Else](0.0-12-auth-lives-in-the-gateway.md) | draft | ✓ | ✓ |  | ✓ |  |
| 0.0-13 | [Rate Limits That Know Who Is Calling](0.0-13-rate-limiting-in-the-gateway.md) | draft | ✓ | ✓ | ✓ | ✓ |  |
| 0.0-14 | [The Registry That Reads the Repo: What Heals, and What Does Not Yet](0.0-14-self-healing-registry.md) | draft | ✓ | ✓ |  | ✓ |  |
| 0.0-15 | [Multi-Tenancy and History Tables: The Data Model Decisions That Age Well](0.0-15-multi-tenant-temporal-versioning.md) | draft | ✓ | ✓ | ✓ | ✓ | ✓ |
| 0.0-16 | [One Registry for GitHub Teams and Azure DevOps Teams — No Compromises](0.0-16-enterprise-scm-multi-provider.md) | draft | ✓ | ✓ | ✓ | ✓ | ✓ |
| 0.0-17 | [Here's What Cartogra Actually Looks Like (and the Full API Docs)](0.0-17-catalog-ui-screenshots-openapi.md) | draft | ✓ | ✓ | ✓ | ✓ | ✓ |
| 0.0-18 | [Circuit Breakers at the Proxy Layer, Not the Client Layer](0.0-18-gateway-circuit-breakers.md) | draft | ✓ | ✓ | ✓ | ✓ | ✓ |
| 0.3 | [Deleting ADRs Breaks More Than Docs](0.3-deleting-adrs-breaks-more-than-docs.md) | draft |  | ✓ |  | ✓ |  |
| 0.5 | [Your Backlog Is Lying to You](0.5-your-backlog-is-lying.md) | draft | ✓ | ✓ |  | ✓ |  |
| 1.1 | [A Read Model From Kafka Events, Not a Synchronous Call](1.1-read-model-from-kafka-events.md) | draft | ✓ | ✓ |  | ✓ |  |
| 1.1 | [UUIDv5 and a Dedupe Table: A Projection That Survives Replay](1.1-uuidv5-and-a-dedupe-table.md) | draft |  | ✓ |  |  |  |
| 1.4 | [A Force-Directed Graph in Plain D3, Not Cytoscape](1.4-force-graph-in-plain-d3.md) | draft |  | ✓ |  | ✓ | ✓ |
| 2.1 | [Blast Radius in One Recursive CTE](2.1-blast-radius-recursive-cte.md) | draft | ✓ | ✓ |  | ✓ |  |
| 2.2 | [60 Seconds: Click a Service, See What Breaks](2.2-click-a-service-see-what-breaks-clip.md) | draft |  | ✓ | ✓ |  | ✓ |
| 2.4 | [A SPOF Score Is a Heuristic — Ship the Threshold](2.4-spof-heuristic-threshold-in-payload.md) | draft |  | ✓ |  | ✓ |  |
| 2.6 | [Refreshing a Graph Without Stalling Writers](2.6-graph-refresh-without-stalling-writers.md) | draft | ✓ | ✓ |  | ✓ |  |
| 3.1 | [Turning OTel Spans into Graph Edges](3.1-otel-spans-to-graph-edges.md) | draft | ✓ | ✓ |  |  |  |
| 3.2 | [Seed Data Is Product Storytelling: Designing a Fake Company That Shows Real Value](3.2-seed-data-as-product-storytelling.md) | draft | ✓ | ✓ | ✓ | ✓ | ✓ |
| 3.3 | [Declared vs Observed: The Gap Is the Product](3.3-declared-vs-observed-gap.md) | draft | ✓ | ✓ |  | ✓ | ✓ |
| 3.3 | [Drift Is a Workflow, Not an Alert](3.3-drift-as-a-workflow.md) | draft |  | ✓ |  | ✓ |  |
| 3.4 | [The ADR We Reversed Before We Built It](3.4-the-adr-we-reversed.md) | draft |  | ✓ |  | ✓ |  |
| 3.7 | [Kafka Edges Join on the Topic Name, and Never Forget](3.7-kafka-edges-join-on-the-topic.md) | draft |  | ✓ |  | ✓ |  |
| 4.0 | [Why the Core Stays Apache 2.0, and Where the Money Comes From](4.0-apache-2-core-hosted-first.md) | draft | ✓ | ✓ |  | ✓ |  |
| 4.1 | [One Audit Trail for Five Services: One Port, One Topic, One Owner](4.1-cross-service-audit-trail.md) | draft | ✓ | ✓ | ✓ | ✓ |  |
| 4.3 | [Guest Mode Without an Anonymous Auth Path](4.3-guest-mode-without-anonymous-path.md) | draft |  | ✓ |  | ✓ |  |
| 4.5 | [We Called It a Demo, So We Accepted Demo Risks](4.5-production-on-one-node.md) | draft | ✓ | ✓ |  | ✓ |  |
| 4.5 | [One Link, Three Questions: Cartogra Is Public](4.5-the-demo-link.md) | draft |  | ✓ | ✓ | ✓ |  |
| 5.0 | [Six Months of Row-Level Security That Protected Nothing](5.0-rls-that-protected-nothing.md) | draft | ✓ | ✓ |  | ✓ |  |
| 5.2 | [Structured Diffs Over OpenAPI: Canonical Form, spec_hash, and Why Text Diff Fails](5.2-structured-diffs-over-openapi.md) | draft | ✓ | ✓ |  | ✓ |  |
| 5.3 | [The Breaking-Change Rule Set, in Full, With the Cases We Chose Not to Flag](5.3-breaking-change-rule-set.md) | draft | ✓ | ✓ |  | ✓ |  |
| 5.4 | [A Lost Event Is a Permanent Error: Our Transactional Outbox](5.4-transactional-outbox.md) | draft | ✓ | ✓ |  | ✓ |  |
| 5.5 | [Hashing and Scoping Tenant API Keys](5.5-hashing-and-scoping-api-keys.md) | draft |  | ✓ |  | ✓ |  |
| 5.6 | [Shipping a GitHub Action That Blocks a Merge on Your Own API](5.6-github-action-blocks-a-merge.md) | draft | ✓ | ✓ |  | ✓ |  |
| 5.6 | [Screen Recording: PR Blocked, Affected Consumers Named](5.6-pr-blocked-recording.md) | draft |  | ✓ |  | ✓ | ✓ |
| 5.7 | [Notifications Without a Kafka Topic](5.7-notifications-without-a-topic.md) | draft |  | ✓ |  | ✓ |  |
| 5.8 | [When the Spec Arrives Before Its Service](5.8-a-spec-before-its-service.md) | draft |  | ✓ |  | ✓ |  |
| 5.9 | [An 8 KiB Request Held 208 MiB of Heap: Trusted OTLP Intake in the Gateway](5.9-an-8-kib-body-held-208-mib.md) | draft | ✓ | ✓ |  | ✓ |  |
| 5.10 | [Kafka Orders Only Within a Topic: One Topic for Each Entity](5.10-kafka-orders-only-within-a-topic.md) | draft |  | ✓ |  | ✓ |  |
| 6.1 | [Repository Identity: Why a Path Is Not a Key](6.1-a-path-is-not-a-key.md) | planned |  | ✓ |  | ✓ |  |
| 6.2 | [From a 15-Minute Poll to Events: the Poll as a Safety Net](6.2-the-poll-as-a-safety-net.md) | planned |  | ✓ |  | ✓ |  |
| 6.5 | [A GitHub App or a Token: What a Security Team Accepts](6.5-a-github-app-or-a-token.md) | planned | ✓ | ✓ |  | ✓ |  |
| 7.2 | [Evidence First, Narrative Second: an LLM That Explains but Does Not Invent](7.2-evidence-first-narrative-second.md) | planned | ✓ | ✓ |  | ✓ |  |
| 7.2 | [Tracking Tokens and Latency for Each Tenant Request](7.2-tokens-and-latency-per-tenant.md) | planned |  | ✓ |  | ✓ |  |
| 7.3 | [The Trust Model Users Need Before They Believe an AI Finding](7.3-the-trust-model-for-ai-findings.md) | planned | ✓ | ✓ |  | ✓ |  |
| 7.4 | [Natural Language Over PostgreSQL: Allowlists, Bound Parameters, Row Limits, Timeouts](7.4-nl-over-postgres-with-guards.md) | planned | ✓ | ✓ |  | ✓ |  |
| 7.4 | [NL Query Demo Against the Live Halcyon Tenant](7.4-nl-query-demo.md) | planned |  | ✓ |  | ✓ | ✓ |
| 7.6 | [Endpoint-Level Consumers: Name Only the Services That Call the Changed Operation](7.6-endpoint-level-consumers.md) | planned |  | ✓ |  | ✓ |  |
| 7.8 | [v3 Is Published, v2 Is Deployed](7.8-published-is-not-deployed.md) | planned |  | ✓ |  | ✓ |  |
| 8.0 | [Flyway in a Multi-Service Monorepo That Shares One Postgres](8.0-flyway-in-a-monorepo.md) | planned | ✓ | ✓ |  | ✓ |  |
| 8.4 | [A Direct Call That Skips the Gateway Is Refused](8.4-direct-calls-are-refused.md) | planned |  | ✓ |  | ✓ |  |
| 8.5 | [A Real DLQ Incident](8.5-a-real-dlq-incident.md) | planned |  | ✓ |  | ✓ |  |
| 8.6 | [The Observability Stack That Answers "What Is Broken" in Under a Minute](8.6-what-is-broken-in-a-minute.md) | planned | ✓ | ✓ |  | ✓ |  |
| 8.7 | [Before and After: k6 Numbers From Index and View Tuning](8.7-k6-before-and-after.md) | planned |  | ✓ |  | ✓ |  |
| 8.9 | [Cartogra Traces Itself](8.9-cartogra-traces-itself.md) | planned |  | ✓ |  | ✓ |  |
| 9.0 | [The Data-Architecture Retrospective: the Schema at Launch Against the Schema on Day One](9.0-data-architecture-retrospective.md) | planned | ✓ | ✓ |  | ✓ |  |
| 9.0 | [Launch Post: the Live Link and How to Try It](9.0-launch-post.md) | planned | ✓ | ✓ |  | ✓ |  |
| 9.1 | [Metering a B2B Platform on Plan Limits That Already Existed](9.1-metering-on-plan-limits.md) | planned | ✓ | ✓ |  | ✓ |  |

---

## Standard Output Channels

| Channel | Format | Length | Notes |
|---------|--------|--------|-------|
| Blog post | Long-form article | 600–1000 words | Published to personal blog or dev.to |
| Twitter/X thread | Threaded tweets | 4–8 tweets | First tweet = hook; thread tells the story |
| Instagram carousel | Slide deck + caption | 5–8 slides + 150–200 word caption | Slide 1 = hook visual; last slide = CTA |
| LinkedIn article/post | Professional post | 300–500 words | Professional framing; ends with engagement question |
| Video outline | Script/talking points | 5–10 min | Optional; screencast or talking-head format |

All five channels should be considered for every BIP task. Mark a channel as "N/A" only when the content genuinely doesn't fit (e.g., a code-heavy topic may skip Instagram).

---

## File Naming Convention

```
docs/bip/{task-id}-{slug}.md
```

The `{task-id}` puts the files in build order:

| Task id | Use it for | Example |
|---|---|---|
| `0.0-NN` | A piece from before the roadmap (May–July 2026). `NN` is the build order. | `0.0-01-why-service-catalogs-drift.md` |
| `{phase}.{story}` | A piece tied to one roadmap story. | `5.3-breaking-change-rule-set.md` |
| `{phase}.0` | A piece of a phase that is not tied to one story. | `5.0-rls-that-protected-nothing.md` |

More than one piece can have the same task id (for example, two `3.3` pieces). The slug makes the name unique.

---

## Frontmatter

Every BIP draft file must start with:

```markdown
---
title: "<Human-readable title>"
task: "<task id, e.g. 5.3 or 0.0-12>"
channels: [blog, twitter, instagram, linkedin, video]
status: draft  # planned | draft | published
---
```

Set `status: published` and add a `published_at` date when content goes live.

---

## Per-Channel Guidelines

### Blog Post

- **Hook:** Open with a concrete problem or surprising stat — not a definition.
- **Body:** Problem → root cause → naive fix → the real fix → how Cartogra approaches it.
- **CTA:** End with a link to the repo, a follow request, or a question.
- **Length:** 600–1000 words. Lean on subheadings. No walls of text.

### Twitter/X Thread

- **Tweet 1 (hook):** Must stand alone. Bold claim, surprising stat, or provocative question. Max 240 chars.
- **Tweets 2–N:** Each tweet should be a complete thought. Number them (2/ 3/ …) if the thread exceeds 5.
- **Last tweet:** Repo link + follow CTA.
- **Avoid:** Filler tweets ("as I was saying…"). Every tweet earns its place.

### Instagram Carousel

- **Slide 1 (hook):** Large text, bold statement. Must stop the scroll. No body copy.
- **Slides 2–N:** One idea per slide. Mix short text + simple diagram or code snippet.
- **Last slide:** Clear CTA — "Follow @cartogra_dev" or "Link in bio."
- **Caption:** 150–200 words. Summarize the carousel content. Include 3–5 hashtags at the end.
- **Visual note:** Describe the visual layout in the draft so the designer (or Canva template) is unambiguous.

### LinkedIn Article/Post

- **Tone:** More professional than Twitter. Engineers, platform teams, CTOs are the audience.
- **Structure:** 1-sentence hook → 2–3 short paragraphs → question or CTA.
- **Avoid:** Bullet-list-only posts. Mix prose and bullets.
- **End:** Close with a question to drive engagement comments.

### Video Outline

- Mark optional at the top: `> **Optional — do not block the checklist task on this.**`
- **Format:** Segment-by-segment with estimated durations.
- **Hook (0:00–0:30):** Show the pain, not the solution.
- **Problem (0:30–2:00):** Explain what goes wrong and why.
- **Approach (2:00–4:00):** Explain the design decision.
- **Demo (4:00–7:00):** Show it working. Real terminal/browser, no slides.
- **CTA (7:00–end):** Repo link, follow, next episode teaser.

---

## Marking BIP Tasks Done

`docs/roadmap.md` (§2, rule 6) treats content as **listed, never gating**: each phase names the
posts worth writing under "Worth writing about," and none of them block that phase's gate. A BIP
piece is done — worth crossing off your own tracking, informally — when:

1. The `docs/bip/{task-id}-{slug}.md` file exists with all applicable channels drafted.
2. Content is marked `status: draft` at minimum (published = bonus).

A piece "waiting to publish" still counts as done once the draft is complete. Use the task ids of
the "File Naming Convention" section.

`status: planned` is for a story that is not done yet. A planned file is an outline: the hook, the
angle, and the facts to collect. Do not write the full draft before the story ships. Write it from
the code, not from the outline.


---

## References

- [roadmap.md](../roadmap.md)
