# Cartogra

[![CI](https://github.com/allanweber/cartogra/actions/workflows/ci.yml/badge.svg)](https://github.com/allanweber/cartogra/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

**Cartogra** is a living service registry and dependency intelligence platform for engineering teams managing distributed systems at scale.

It tracks your services, their owners, dependencies, API contracts, and health — and surfaces actionable intelligence about blast radius, breaking changes, and architectural anti-patterns.

> **Status: early — feedback welcome.** Auth, the service catalog, SCM and Kubernetes discovery, ownership, the dependency graph, drift detection and API contracts work today. Live SCM (Phase 6) and intelligence (Phase 7) are not done. Expect breaking changes before `v1.0`. Questions and ideas go to [Discussions](https://github.com/allanweber/cartogra/discussions); bugs go to [Issues](https://github.com/allanweber/cartogra/issues/new/choose).

**Try it:** [cartogra.dev](https://cartogra.dev). The [guest demo](https://cartogra.dev/demo) opens a read-only tenant with sample data. You do not need an account.

---

## Why Cartogra

Service catalogs go stale because they're updated manually. Cartogra gets the live state from your SCM providers (GitHub, Azure DevOps), your Kubernetes clusters and your OpenTelemetry traces. It finds the drift between declared and observed dependencies. AI-assisted analysis of the graph is planned (Phase 7).

**Core pillars:**

- **Registry** — authoritative source of truth for services, teams, and ownership
- **Topology** — dependency graph with blast radius, cycle, and SPOF detection
- **Contracts** — OpenAPI store, structured diffs, breaking-change detection, consumers from the graph, a CI check and a GitHub Action
- **Intelligence** _(planned)_ — anti-pattern findings and natural language queries powered by Claude

---

## Services

| Service | Port | Role |
| ------- | ---- | ---- |
| `gateway` | 8080 | Auth, routing, tenant injection, rate limiting |
| `registry` | 8081 | Service CRUD, team ownership, temporal history |
| `topology` | 8082 | Dependency graph, blast radius, cycles, SPOFs, observed edges from OTel spans, drift |
| `contract` | 8083 | Contract store, diffs, breaking-change detection, CI check, notifications |
| `intelligence` | 8084 | Anti-pattern findings, NL queries _(planned, no code)_ |
| `ingestion` | 8085 | SCM/K8s sync workers, webhook receivers, spec discovery |
| `frontend` | 3006 | TanStack Start web app |

---

## Quickstart

**Prerequisites:** Docker, JDK 25, Node 22, pnpm

```bash
cp .env.example .env    # set JWT_SECRET, INTERNAL_TOKEN_KEY, CLUSTER_CREDENTIALS_KEY
docker compose -f infra/docker-compose/docker-compose.dev.yml up -d
set -a; . ./.env; set +a
./gradlew bootRun       # all services
cd frontend && pnpm install && pnpm dev    # second terminal
```

Open [http://localhost:3006](http://localhost:3006). Locally, sign-up emails are not sent: the verification code
appears in the `./gradlew bootRun` output as `[TEST MODE] Verification OTP`.

Full setup, ports, env vars and troubleshooting: [docs/runbooks/local-development.md](docs/runbooks/local-development.md).
Production deploy (single-node k3s at `cartogra.dev`): [docs/runbooks/deployment.md](docs/runbooks/deployment.md).

---

## Roadmap

[docs/roadmap.md](docs/roadmap.md) is the plan of record. It shows the done phases, the open phases and the gate of each phase. Work items are [GitHub Issues](https://github.com/allanweber/cartogra/issues).

---

## Documentation

| Doc | Purpose |
| --- | ------- |
| [docs/architecture/system-overview.md](docs/architecture/system-overview.md) | Architecture and service map |
| [docs/architecture/data-model.md](docs/architecture/data-model.md) | Database schema per service |
| [docs/architecture/kafka-topics.md](docs/architecture/kafka-topics.md) | Kafka topic inventory |
| [docs/api/](docs/api/) | OpenAPI specs per service |
| [docs/adr/](docs/adr/) | Architecture Decision Records |
| [docs/runbooks/](docs/runbooks/) | Local development, deployment, connections, incidents |
| [docs/roadmap.md](docs/roadmap.md) | Roadmap |
| [CONTEXT-MAP.md](CONTEXT-MAP.md) | Bounded contexts and domain terms |
| [docs/bip/](docs/bip/) | Build-in-public posts |
| [ci-extensions/github-action/](ci-extensions/github-action/) | GitHub Action for the contract check |
| [AGENTS.md](AGENTS.md) + [.claude/rules/](.claude/rules/) | Project rules for humans and AI agents |
| [CONTRIBUTING.md](CONTRIBUTING.md) | How to contribute |

---

## Tech Stack

Java 25 · Spring Boot 4 · Spring Cloud Gateway · Spring Data JDBC · PostgreSQL · Apache Kafka · Valkey · OpenTelemetry · Grafana Cloud · TanStack Start · shadcn/ui · D3 · Helm · k3s

## Skills

```bash
npx impeccable install
npx skills add shadcn/improve
npx skills add https://github.com/mattpocock/skills --skill improve-codebase-architecture
```

Pinned versions and the full gate-tooling provenance table live in [`CONTRIBUTING.md`](CONTRIBUTING.md#gate-tooling).

---

## License

Apache 2.0 — see [LICENSE](LICENSE).

The core stays Apache 2.0. Future enterprise-only features, if any, will live in a separate `ee/` directory under its own license; the core always builds and runs without it. See [ADR-0031](docs/adr/0031-apache-2-core-hosted-first-monetization.md).
