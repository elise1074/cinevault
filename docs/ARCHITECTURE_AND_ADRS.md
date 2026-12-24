# CineVault — Architecture & Decisions

How CineVault works and why each key technical decision was made.

---

## System Diagram

```mermaid
flowchart TB
    Browser["Browser · Svelte 5 (TypeScript)"]

    subgraph Edge["Edge (127.0.0.1:3000)"]
        CDN["Nginx Edge CDN<br/>• Reverse proxy + gzip + security headers<br/>• Disk cache for artwork"]
        Web["SvelteKit 2 SSR<br/>• Renders initial HTML"]
    end

    subgraph BFF["API Edge (Docker-internal)"]
        GW["graphql-gateway<br/>• Stateless GraphQL BFF<br/>• JWT Auth + RBAC + Batching"]
    end

    subgraph Shared["Shared Queue, Sessions & Files"]
        Valkey["Valkey 8.1<br/>• Artwork job queue<br/>• Users & refresh tokens"]
        S3["SeaweedFS S3 (127.0.0.1:8333 / UI :8888)<br/>• staging / originals / thumbs"]
    end

    subgraph Domain["Scalable Services (2× in scaled mode)"]
        CS["catalog-service (gRPC :9090)<br/>Movies, People, Credits, Watchlist"]
        AW["artwork-worker<br/>Validates & resizes artwork"]
    end

    subgraph Data["PostgreSQL 17"]
        CDB[("catalog_db<br/>127.0.0.1:5433")]
    end

    Browser -->|"Pages & GraphQL"| CDN
    Browser -.->|"Direct artwork upload (PUT)"| CDN
    CDN -->|"/"| Web
    CDN -->|"/graphql, /graphiql"| GW
    CDN -->|"/artwork/* (cached)"| S3
    CDN -->|"/cinevault-artwork/staging/* (presigned PUT)"| S3
    Web -->|"SSR GraphQL"| GW

    GW -->|"Auth sessions"| Valkey
    GW -->|"gRPC (round-robin)"| CS

    CS -->|"Queue artwork job"| Valkey
    CS -->|"Presign URL & cleanup"| S3
    CS --> CDB

    AW -->|"Consume & retry jobs"| Valkey
    AW -->|"Read staging / save artwork"| S3
    AW -->|"gRPC (save result / mark failed)"| CS
```

---

## Architecture Decisions

| Decision | Why |
| :--- | :--- |
| **3 Kotlin services + single `catalog_db` (Postgres 17)** | Splits API edge, relational catalog, and CPU-heavy image work while keeping foreign keys and atomic archival in one DB. |
| **GraphQL BFF + internal gRPC (`round_robin`)** | Browser gets one typed GraphQL API (`graphql-gateway`); services talk via binary HTTP/2 gRPC load-balanced across replicas. |
| **Direct S3 upload + Valkey worker + Nginx CDN** | Browser uploads (`PUT`) directly to S3 via presigned URL; `artwork-worker` validates, strips EXIF, and creates thumbnails asynchronously off the API servers, and Nginx caches artwork on disk. |
| **Batched gRPC + keyset cursors + Postgres search** | `@BatchMapping` loads up to 20 movies with credits in **2 gRPC calls** (search in **1**), keyset cursors avoid slow `OFFSET` pagination, and Postgres handles typo/accent-safe search directly. |
| **Memory JWT + rotating `HttpOnly` refresh cookie** | Keeps the 15-min JWT out of `localStorage` (reduces XSS risk), rotates the 7-day Valkey-backed cookie atomically, and enforces RBAC (`VIEWER` / `CURATOR` / `ADMIN`) at the gateway. |

---

## At Scale

- **Database:** Add PostgreSQL read replicas and move write-heavy `user_watchlists` into its own database first.
- **Auth & Search:** Move user accounts out of Valkey into a dedicated auth database; add a dedicated search engine only if the catalog grows very large.
- **Upload reliability:** Add a periodic sweeper to re-queue stale `QUEUED` rows in `artwork_upload_jobs` if a crash occurs between Postgres commit and Valkey publish.
