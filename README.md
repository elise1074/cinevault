# CineVault — Film & Talent Catalog

Movie, Cast & Creator catalog built with **Svelte 5 / SvelteKit 2 (TypeScript)** and **3 Spring Boot 4.2 (Kotlin)** microservices.  
**Browser ↔ Backend:** GraphQL API · **Service ↔ Service:** gRPC (Protobuf v3) · **Infrastructure:** PostgreSQL 17, Valkey 8.1, SeaweedFS S3, Nginx Edge CDN.

> **Architecture diagram, decisions & scaling → [docs/ARCHITECTURE_AND_ADRS.md](docs/ARCHITECTURE_AND_ADRS.md)**

---

## Quick Start (Docker Only)

Only **Docker Desktop** (or Docker Engine + Compose v2) is required:

```bash
./start.sh          # Start base stack (8 containers) → http://localhost:3000
./start-scaled.sh   # Start scaled stack (10 containers: 2× catalog & worker)
./stop.sh           # Stop containers (keeps your data)
```
*(Windows: use `start.bat`, `start-scaled.bat`, `stop.bat`.)*

Reset all data for a clean re-seed:
```bash
docker compose -f infra/docker/docker-compose.yml -f infra/docker/docker-compose.scale.yml down -v --remove-orphans
```

---

## Demo Walkthrough

Open **http://localhost:3000** (pre-seeded with **9 films** and **8 cast/creators**):

| Feature | How to test |
| :--- | :--- |
| **Browse, Filter & Sort** | Filter by genre, sort (`Recently Updated`, `Year`, `Title A–Z`, `Rating`); test cursor pagination in GraphiQL with e.g. `movies(first: 4)`. |
| **Search (Typo & Accent-Safe)** | Type `Stilwater` (typo — matches **Movies**) or `Amelie` (accent-free — check **Cast & Crew**). |
| **Auth & Roles (RBAC)** | Click **Sign In** → register a new `VIEWER`, or use **Quick demo login** below. |
| **Movie CRUD & Credits** | Sign in as **Curator/Admin** → open any film to edit metadata or link cast/creators. |
| **Direct S3 Artwork Upload** | In a film's drawer, drop a JPEG/PNG/WebP (≤ 10 MiB) → watch live upload progress & processing status. |
| **Safe Talent Archival** | As **Admin**, try archiving a credited person → see affected films + **Unlink credits & archive**. |

**Demo Accounts** *(password: `cinevault123`)*:

| Role | Email | Can Do |
| :--- | :--- | :--- |
| **Viewer** | `viewer@cinevault.club` | Browse, search, personal Watchlist |
| **Curator** | `curator@cinevault.club` | + Create/edit movies & talent, link credits, upload artwork |
| **Admin** | `admin@cinevault.club` | + Delete movies & archive/detach talent |

---

## Local Endpoints

| Endpoint | Purpose | Credentials |
| :--- | :--- | :--- |
| `http://localhost:3000` | Web App (SvelteKit SSR) | — |
| `http://localhost:3000/graphiql` | GraphiQL Explorer *(after `login`, add `{"Authorization":"Bearer <token>"}` in Headers)* | Demo accounts |
| `127.0.0.1:5433` | PostgreSQL `catalog_db` (pgAdmin / `psql`) | `cinevault` / `cinevault` |
| `http://127.0.0.1:8888` | SeaweedFS Filer UI (`/buckets/cinevault-artwork/`) | — |
| `127.0.0.1:8333` | SeaweedFS S3 API (`cinevault-artwork`) | `cinevault-access-key` / `cinevault-secret-key` |

---

## Repo Map

```text
apps/web/                     # Svelte 5 + SvelteKit 2 UI, Vitest, Playwright E2E
contracts/                    # Shared GraphQL schema + Protobuf v3 gRPC contract
services/graphql-gateway/     # Stateless GraphQL BFF + JWT/cookie auth
services/catalog-service/     # Unified gRPC service: movies, people, credits, watchlists, artwork metadata
services/artwork-worker/      # Background worker: validates & resizes uploaded artwork
infra/                        # Docker Compose, shared service.Dockerfile, Nginx CDN, SeaweedFS
scripts/perf-benchmark.mjs    # 5-scenario HTTP benchmark runner
docs/ARCHITECTURE_AND_ADRS.md # System diagram, architecture decisions & scaling notes
```

---

## Verify, E2E & Benchmarks

Requires **JDK 17 LTS**, **Node 22 LTS**, **pnpm 10+**, and **Python 3** *(Gradle & `protoc` auto-download)*:

```bash
# 1. Full quality gate: ktlint, 57 backend tests (incl. 4 ArchUnit & 5 Postgres Testcontainers), pnpm audit, codegen, svelte-check, ESLint, Prettier, 24 Vitest tests, SSR build
./verify.sh                                        # Windows: verify.bat

# 2. Browser E2E (against live Docker stack on :3000)
(cd apps/web && pnpm exec playwright install chromium && pnpm test:e2e)

# 3. Local HTTP benchmark (SSR, GraphQL batching, CDN cache)
./perf.sh                                          # Full default run (5×200)
./perf.sh --runs 2 --requests 100 --concurrency 12 # Quick sample run
```

<details>
<summary>First-time local JDK 17 / Node 22+ / pnpm 10 installation (macOS, Windows, Linux)</summary>

- **macOS:** `brew install --cask temurin@17 && brew install node@22 && brew link --overwrite node@22 && corepack enable && corepack prepare pnpm@10 --activate`
- **Windows (PowerShell):** `winget install EclipseAdoptium.Temurin.17.JDK && winget install OpenJS.NodeJS.LTS && corepack enable && corepack prepare pnpm@10 --activate`
- **Linux (Debian/Ubuntu):** `sudo apt-get update && sudo apt-get install -y openjdk-17-jdk python3 curl` then install Node 22+ and run `corepack enable && corepack prepare pnpm@10 --activate`.

</details>

---

## How AI Tools Were Used

- **Workflow:** AI assistants (**Gemini Neon**, **Gemini Carbon**, **GPT-6.3 Astra**, **Claude Opus**) assisted with architecture design, UI design & refinement, backend/frontend implementation, and multi-pass peer code review under human direction and review.
- **Verification:** Validated locally with `./verify.sh` and Playwright E2E against the live Docker stack (plus CI in `.github/workflows/ci.yml`).
