# Inventory Service — Detailed Design Specification

## 1. Service Purpose & Responsibilities

`Inventory Service` is the first independently deployable business service in **OrderMesh**. It is the single system of record for products, pricing, variable product metadata, stock balances, auditable stock movements, and stock reservations.

**Owns:**
- Product definitions, SKU uniqueness per tenant, pricing/currency, status, and variable metadata.
- Inventory balances (`on_hand_quantity`, `reserved_quantity`, derived `available_quantity`).
- Stock initialization, stock adjustments, and append-only inventory movement history.
- Multi-item stock reservations, commitment/consumption, explicit release, and expiration.
- Idempotency records for mutation operations that require replay safety.

**Does NOT own:**
- Customer order lifecycle or order history (future `Order Service`).
- Simulated payment authorisation, rejection, or refund records (future `Payment Service`).
- Notification workflows (out of scope initially).
- User credentials or token issuance (deferred OAuth2/OIDC Identity Provider).

Future services (`Order Service`, `Payment Service`) must interact with `Inventory Service` strictly through its public API (or future asynchronous commands/events), never by reading or writing its database tables.

## 2. Design Status

- **Status:** **Proposed — awaiting human review** (Phase 1 — Detailed Design).
- **Application implementation:** Not started.
- **ADR governance:** No existing ADR statuses were changed by this design specification. All referenced ADRs remain `Proposed` or `Deferred`.

## 3. Document Set & Canonical Responsibilities

To avoid duplication and drift, each concern has one canonical owner document:

| Document | Canonical Ownership |
| :--- | :--- |
| [README.md](README.md) *(this file)* | Service scope, design status, document map, unresolved decisions/assumptions, **Operational & Non-Functional Baseline** |
| [domain-model.md](domain-model.md) | Domain terminology, quantity math, entity evaluation, business invariants |
| [data-model.md](data-model.md) | PostgreSQL logical schema, tenant-aware keys/constraints, indexes, ledger design, RLS trade-offs, idempotency persistence structure |
| [reservation-lifecycle.md](reservation-lifecycle.md) | Reservation state definitions (`ACTIVE`, `COMMITTED`, `RELEASED`, `EXPIRED`), transitions, multi-item all-or-nothing rules, expiration strategy |
| [concurrency-and-transactions.md](concurrency-and-transactions.md) | Concurrency strategy comparison/recommendation, transaction boundaries, deterministic lock ordering, idempotency transactional atomicity |
| [api-contracts.md](api-contracts.md) | REST endpoints, request/response/error contracts, pagination/filtering, standards, **canonical HTTP idempotency semantics** |
| [security-and-tenancy.md](security-and-tenancy.md) | Authentication, JWT claim validation, RBAC, tenant enforcement, IDOR prevention, secrets handling, audit logging, negative security tests |
| [testing-strategy.md](testing-strategy.md) | Unit, real-PostgreSQL integration, concurrency, expiry-race, security, API, and idempotency test specifications & acceptance criteria |

### Document Relationship Diagram

```mermaid
flowchart LR
    R["README.md (Scope & Ops Baseline)"] --> DM["domain-model.md"]
    DM --> DB["data-model.md"]
    DM --> RL["reservation-lifecycle.md"]
    DB --> CT["concurrency-and-transactions.md"]
    RL --> CT
    DM --> API["api-contracts.md"]
    RL --> API
    CT --> API
    SEC["security-and-tenancy.md"] --> API
    SEC --> DB
    API --> TST["testing-strategy.md"]
    CT --> TST
    RL --> TST
    SEC --> TST
```

## 4. Operational & Non-Functional Baseline

This baseline is calibrated for the first independently runnable service. It intentionally excludes RabbitMQ, Redis, Kubernetes, Eureka, service meshes, and external observability stacks until later roadmap phases justify them.

- **Structured logs:** Emit single-line structured logs (e.g., JSON format in container profiles; readable console format in local dev) containing timestamp (UTC), log level, service name, correlation ID, actor subject (when authenticated), tenant ID (when authenticated), and event summary. Never log bearer tokens, credentials, database passwords, or sensitive payloads.
- **Correlation / request identifiers:** Accept an inbound `X-Correlation-Id` header if present and valid (length/character bounded); otherwise generate a UUID per request. Propagate it into logs, inventory movement audit entries, and echo it back in the response header.
- **Safe error messages:** Return consistent, non-leaking problem responses defined in [api-contracts.md](api-contracts.md#3-standard-error-response). Never expose SQL statements, stack traces, internal class names, or foreign-tenant resource existence.
- **Database connection & transaction management:**
  - Connect using least-privilege PostgreSQL credentials separate from any admin/migration role where practical (per [ADR-0003](../../adr/0003-database-per-service.md)).
  - Use bounded connection pool sizing appropriate for local single-host execution.
  - Keep database transactions short; never execute outbound HTTP or network calls while holding locks (detailed in [concurrency-and-transactions.md](concurrency-and-transactions.md)).
  - Set conservative connection, statement, and lock timeouts so stalled queries fail fast rather than exhausting the pool.
- **Health & readiness behaviour:** Expose distinct liveness (process alive) and readiness (database reachable and migrations applied) checks for Docker Compose health checks and orchestration. Do not expose sensitive environment/config internals publicly.
- **Graceful shutdown:** On termination signal, stop accepting new HTTP requests, allow in-flight transactions a bounded window to complete or roll back cleanly, stop the reservation expiry scheduler safely, and close database connections cleanly.
- **Configuration & secrets:** Externalize all runtime settings (database URL/credentials, pool limits, JWT issuer/JWKS URI, expiry sweep interval, default reservation TTL) via environment variables with safe non-secret defaults only where appropriate. Secret-handling rules live in [security-and-tenancy.md](security-and-tenancy.md#8-configuration--secrets-management).
- **Basic observability:** Start with structured logs and health/readiness endpoints. Add a lightweight metrics endpoint only if useful during implementation; defer distributed tracing backends, centralized log aggregation, and dashboards to Phase 11 of the [development roadmap](../../roadmap/development-roadmap.md).
- **Local Docker Compose compatibility:** Designed to run locally with a single PostgreSQL container via Docker Compose (built-in DNS networking per [ADR-0011](../../adr/0011-docker-compose-networking-versus-service-discovery.md)).
- **ARM64 compatibility (conceptual):** Local development and optional free-tier cloud targets (e.g., ARM-based instances per [ADR-0012](../../adr/0012-optional-cloud-deployment-strategy.md)) may run on ARM64 rather than AMD64. Container builds, JVM base images, and PostgreSQL/test container images selected in Phase 2 should support multi-architecture (`linux/amd64` and `linux/arm64`) manifests to avoid slow emulation. *No image tags or version numbers are specified here.*
- **Resource usage considerations:** Configure container-aware JVM memory limits so `Inventory Service` + PostgreSQL run comfortably on a developer machine without starving future sibling services.
- **Verification:** Operational behaviours (health/readiness, correlation ID propagation, safe errors, clean shutdown/rollback) are verified as described in [testing-strategy.md](testing-strategy.md#7-operational-verification).

## 5. Outstanding Assumptions, Unresolved Decisions & Existing Gaps

All items below remain **Proposed** or **Deferred** until reviewed and approved:

| Item | Status | Impact / Gate |
| :--- | :--- | :--- |
| **Formal approval of ADRs 0001–0014** | `Proposed` / `Deferred` | Required before starting Phase 2 implementation |
| **Build tool (Maven vs. Gradle)** | Proposed in [ADR-0013](../../adr/0013-build-tool-maven-versus-gradle.md) (`Maven + Wrapper`) — awaiting approval | Must be approved before Phase 2 |
| **Schema migration tool (Flyway vs. Liquibase)** | Proposed in [ADR-0014](../../adr/0014-database-migration-tool-flyway-versus-liquibase.md) (`Flyway`) — awaiting approval | Must be approved before Phase 2 |
| **Exact software versions & container image tags** | Dynamically researched in [phase-2-technology-baseline.md](../../implementation/phase-2-technology-baseline.md); some BOM/digest checks pending | Verify and approve before Phase 2 |
| **Concurrency primitive (`SELECT ... FOR UPDATE` vs. conditional `UPDATE`)** | Proposed (`SELECT ... FOR UPDATE`) — awaiting review | Finalize with ADR-0008 review |
| **Idempotency concurrency (`pg_advisory_xact_lock` vs. atomic claim)** | Proposed (`pg_advisory_xact_lock`) — awaiting review | Finalize before Phase 4 |
| **Reservation TTL default & cleanup sweep interval** | Proposed (configurable, e.g., 15-minute default TTL concept) — awaiting review | Finalize before Phase 4 |
| **PostgreSQL Row-Level Security (RLS)** | Optional defense-in-depth — deferred to Phase 5 evaluation | See [data-model.md](data-model.md#4-multi-tenancy--row-level-security-rls-evaluation) |
| **OAuth2/OIDC Identity Provider selection** | `Deferred` (ADR-0010) | Resolved in Phase 5; Phase 3 uses controlled test JWTs |
| **Product pricing ownership** | Confirmed in [system-overview.md](../../architecture/system-overview.md) and [service-boundaries.md](../../architecture/service-boundaries.md) (owned by Inventory Service) | Consistent across existing docs |
| **Tenant identifier format (`VARCHAR` vs. `UUID`)** | Proposed (`VARCHAR(64)` for IdP flexibility) — awaiting review | Confirm before Phase 2 schema migration |
| **Idempotency record retention window** | Proposed (configurable TTL, e.g., 24h concept) — awaiting review | Confirm before Phase 4 |
| **Idempotency replay on lazy expiry** | Client-triggered lazy expiry stores completed `409` record (replayed with `Idempotent-Replayed: true`); sweeper-expired before first client request stores no new record (fresh `409`). See [api-contracts.md](api-contracts.md#6-idempotency-http-contract). | Consistent across design docs |
| **Optional cloud deployment** | Deferred in [ADR-0012](../../adr/0012-optional-cloud-deployment-strategy.md) (`local-first proposed`) | Does not block Phase 2 |
