# OrderMesh — Project Status

## Project Name & Objective

**OrderMesh** — An enterprise order processing and inventory management platform built as a GitHub portfolio project by a senior Java backend engineer to demonstrate backend engineering, distributed systems, Spring Boot, relational database design, multi-tenant security, concurrency control, automated testing, and production-oriented development.

Payments are **simulated only** (no real card collection or financial transactions).

## Current Development Phase

- **Current Phase:** Phase 2 — Project Foundation, CI & `Inventory Service` Skeleton *(Files created; local build/wrapper/Docker/CI verification pending)*
- **Architecture Documentation Status:** Complete (Phase 2 gating ADRs marked `Accepted`; deferred ADRs preserved as `Proposed`/`Deferred`)
- **Roadmap Document:** [development-roadmap.md](docs/roadmap/development-roadmap.md)
- **Inventory Service Design Set:** [docs/design/inventory-service/](docs/design/inventory-service/README.md)
- **Phase 2 Foundation Guide:** [phase-2-foundation.md](docs/implementation/phase-2-foundation.md)
- **Application Implementation:** Skeleton created (`InventoryServiceApplication`, Actuator health/readiness, Flyway `V1__create_inventory_schema.sql`); **no business features yet**
- **Build Status:** Not executed in agent sandbox (`mvn` and JDK not installed here — pending developer-side wrapper generation & `./mvnw clean verify`)
- **Testing:** Tests written (context, Flyway/Testcontainers, readiness `UP` & isolated `DOWN`); **not yet executed**
- **Local Docker Status:** `compose.yaml` and non-superuser init script created; **not yet executed** (`docker` unavailable in sandbox)
- **CI Status:** `.github/workflows/ci.yml` created; **not yet run on GitHub Actions**
- **Deployment:** Not started

## Approved Architecture Decisions

Accepted for Phase 2 implementation (deferred ADRs preserved unchanged):

- [ADR-0001](docs/adr/0001-monorepo-versus-multiple-repositories.md) — Monorepo vs. Multiple Repositories *(`Accepted`)*
- [ADR-0002](docs/adr/0002-modular-monolith-versus-microservices.md) — Modular Monolith vs. Microservices *(`Accepted`: Option B — Inventory Service first)*
- [ADR-0003](docs/adr/0003-database-per-service.md) — Database-per-Service *(`Accepted`: Logical DB-per-service locally)*
- [ADR-0004](docs/adr/0004-postgresql-versus-mongodb-versus-polyglot-persistence.md) — PostgreSQL vs. MongoDB vs. Polyglot *(`Accepted`: PostgreSQL + JSONB)*
- [ADR-0005](docs/adr/0005-rabbitmq-versus-kafka.md) — RabbitMQ vs. Kafka *(Proposed / Deferred until 2nd service)*
- [ADR-0006](docs/adr/0006-orchestrated-saga-versus-choreography.md) — Orchestrated Saga vs. Choreography *(Proposed / Deferred until multi-service orders)*
- [ADR-0007](docs/adr/0007-transactional-outbox-and-idempotent-processing.md) — Transactional Outbox & Idempotency *(Proposed / Deferred until async messaging)*
- [ADR-0008](docs/adr/0008-inventory-concurrency-and-stock-reservation.md) — Inventory Concurrency & Reservation *(`Accepted`)*
- [ADR-0009](docs/adr/0009-multi-tenant-data-isolation.md) — Multi-Tenant Data Isolation *(`Accepted`: Shared DB/schema + `tenant_id`)*
- [ADR-0010](docs/adr/0010-oauth2-oidc-and-identity-provider.md) — OAuth2/OIDC & Identity Provider *(Deferred: protocol proposed, provider TBD)*
- [ADR-0011](docs/adr/0011-docker-compose-networking-versus-service-discovery.md) — Docker Compose Networking vs. Service Discovery *(`Accepted`)*
- [ADR-0012](docs/adr/0012-optional-cloud-deployment-strategy.md) — Optional Cloud Deployment Strategy *(Deferred: local-first proposed)*
- [ADR-0013](docs/adr/0013-build-tool-maven-versus-gradle.md) — Build Tool: Maven vs. Gradle *(`Accepted`: Maven + Wrapper)*
- [ADR-0014](docs/adr/0014-database-migration-tool-flyway-versus-liquibase.md) — Database Migration Tool: Flyway vs. Liquibase *(`Accepted`: Flyway)*

## Completed Work

- Inspected workspace (confirmed clean repo with existing `README.md` preserved untouched).
- Verified latest stable security references: **OWASP Top 10:2025** and **OWASP ASVS v5.0.0** (released May 30, 2025).
- Created architecture overview ([system-overview.md](docs/architecture/system-overview.md)).
- Created service boundaries document ([service-boundaries.md](docs/architecture/service-boundaries.md)).
- Created data & multi-tenancy document ([data-and-tenancy.md](docs/architecture/data-and-tenancy.md)).
- Created ADRs 0001 through 0012 in `docs/adr/` (all statuses preserved as `Proposed` or `Deferred`).
- Created incremental development roadmap ([development-roadmap.md](docs/roadmap/development-roadmap.md)) with 13 phases (Phase 0–Phase 12), sequencing rationale, and project-wide quality gates.
- Created Phase 1 `Inventory Service` detailed design specification (8 documents under `docs/design/inventory-service/`, all **Proposed — awaiting review**):
  - [README.md](docs/design/inventory-service/README.md) — scope, document ownership map, unresolved decisions, Operational & Non-Functional Baseline.
  - [domain-model.md](docs/design/inventory-service/domain-model.md) — entities vs. ledger evaluation, quantity math, invariants.
  - [data-model.md](docs/design/inventory-service/data-model.md) — 6-table PostgreSQL logical schema, composite tenant-aware FKs, RLS trade-offs, idempotency storage.
  - [reservation-lifecycle.md](docs/design/inventory-service/reservation-lifecycle.md) — `ACTIVE`/`COMMITTED`/`RELEASED`/`EXPIRED` state machine, multi-item all-or-nothing rules, scheduled + lazy expiry strategy.
  - [concurrency-and-transactions.md](docs/design/inventory-service/concurrency-and-transactions.md) — `SELECT ... FOR UPDATE` recommendation, sorted lock order, transaction boundaries, idempotency atomicity.
  - [api-contracts.md](docs/design/inventory-service/api-contracts.md) — REST endpoints, error format, pagination, canonical `Idempotency-Key` HTTP semantics.
  - [security-and-tenancy.md](docs/design/inventory-service/security-and-tenancy.md) — JWT validation, RBAC, tenant isolation, negative security tests, OWASP Top 10:2025 & ASVS v5.0.0 alignment.
  - [testing-strategy.md](docs/design/inventory-service/testing-strategy.md) — unit, real-PostgreSQL integration, concurrency, expiry-race, idempotency, security, operational tests & acceptance criteria.
- Created and updated this `PROJECT_STATUS.md` tracking document.
- Completed **Phase 1 targeted review** (fixed overstated deadlock wording, defined release-after-expiry lazy transition, clarified `committed_quantity` reporting metric, added idempotency data-minimization & `tenant_id` assumption notes).
- Created [ADR-0013](docs/adr/0013-build-tool-maven-versus-gradle.md) (Maven vs. Gradle) and [ADR-0014](docs/adr/0014-database-migration-tool-flyway-versus-liquibase.md) (Flyway vs. Liquibase) — both **Proposed — awaiting human review**.
- Created [phase-2-technology-baseline.md](docs/implementation/phase-2-technology-baseline.md) with live-verified version research, open decision register, container architecture notes, and macOS developer setup checklist.
- Completed **Phase 2A.1 consistency & technology correction pass (`2026-12-29`):**
  - Replaced post-work idempotency check with evaluated advisory-lock (`pg_advisory_xact_lock`, recommended) vs. atomic-claim design including PostgreSQL `23505` tx-abort analysis.
  - Defined global lock hierarchy (`advisory lock -> reservations -> products FOR SHARE/FOR UPDATE -> inventory_balances`) protecting product status transitions.
  - Corrected reservation expiry deadline checks to use **`clock_timestamp()`** after locking balances, with typed-outcome safe HTTP `409` commit boundary.
  - Canonicalized distinct `409 Conflict` Problem Details types/codes for `RESERVATION_EXPIRED` and `IDEMPOTENCY_KEY_REUSED` (removed `410`/`422` alternatives).
  - Updated technology baseline with actual Antigravity execution-environment inspection vs. developer workstation verification, discovered PG `17.12`/`18.7`, and modular Spring Boot 4.x / Testcontainers 2.x coordinates.
  - Refreshed stale references across `docs/design/inventory-service/README.md`, `testing-strategy.md`, `development-roadmap.md`, and `ADR-0012` wording (`local-first confirmed` -> `local-first proposed`). Root `README.md` untouched.

## Pending Work & Phase 2 Approval Gates

### Required Human Approvals Before Phase 2
- [ADR-0001](docs/adr/0001-monorepo-versus-multiple-repositories.md) — Monorepo
- [ADR-0002](docs/adr/0002-modular-monolith-versus-microservices.md) — Progressive service introduction (`Inventory Service` first)
- [ADR-0003](docs/adr/0003-database-per-service.md) — Logical database-per-service
- [ADR-0004](docs/adr/0004-postgresql-versus-mongodb-versus-polyglot-persistence.md) — PostgreSQL
- [ADR-0008](docs/adr/0008-inventory-concurrency-and-stock-reservation.md) — Inventory concurrency design
- [ADR-0009](docs/adr/0009-multi-tenant-data-isolation.md) — Multi-tenant database isolation
- [ADR-0011](docs/adr/0011-docker-compose-networking-versus-service-discovery.md) — Docker Compose networking
- [ADR-0013](docs/adr/0013-build-tool-maven-versus-gradle.md) — Maven & Maven Wrapper
- [ADR-0014](docs/adr/0014-database-migration-tool-flyway-versus-liquibase.md) — Flyway
- `Inventory Service` detailed design (including `tenant_id VARCHAR(64)` assumption, `pg_advisory_xact_lock`, length-prefixed lock key, global lock hierarchy, and lazy-expiry Case A/B policy).

### Intentionally Deferred (Do NOT Block Phase 2)
- [ADR-0005](docs/adr/0005-rabbitmq-versus-kafka.md) — RabbitMQ vs. Kafka *(Phase 8)*
- [ADR-0006](docs/adr/0006-orchestrated-saga-versus-choreography.md) — Orchestrated Saga vs. Choreography *(Phase 8)*
- [ADR-0007](docs/adr/0007-transactional-outbox-and-idempotent-processing.md) — Transactional Outbox *(Phase 8)*
- [ADR-0010](docs/adr/0010-oauth2-oidc-and-identity-provider.md) — Actual OAuth2/OIDC Identity Provider *(Phase 5)*
- [ADR-0012](docs/adr/0012-optional-cloud-deployment-strategy.md) — Optional cloud hosting *(Phase 12, optional)*

### Pre-Implementation Verification Tasks
- Developer-side macOS workstation checks (`java -version`, `git --version`, `docker version`, `docker compose version`).
- Manual inspection of exact Spring Boot `4.2.1` BOM-managed Flyway / PostgreSQL JDBC / JUnit Jupiter / Testcontainers versions and Docker Hub multi-arch image patch tags/digests.
- Execute Phases 2–12 incrementally per [development-roadmap.md](docs/roadmap/development-roadmap.md), updating this file after every completed phase.

## Known Risks & Unresolved Questions

- **Exact Identity Provider (Keycloak vs. managed free-tier IdP):** Deferred until security phase; must balance local RAM footprint, ARM64 compatibility, and offline usability.
- **JVM Memory Budget & ARM Compatibility:** Running multiple Spring Boot services + PostgreSQL + RabbitMQ + optional Keycloak requires tuning container memory limits, especially on developer laptops or free-tier VMs.
- **Oracle Cloud Always Free Limitations:** Subject to regional ARM capacity availability, idle instance reclamation, and resource limits (explicitly optional / non-blocking).
- **Cross-Tenant Leakage Risk:** Shared-database, shared-schema multi-tenancy requires strict repository/service scoping, automated negative tests, and evaluation of PostgreSQL Row-Level Security (RLS).
- **Reservation Expiration & Concurrency:** Designed in [reservation-lifecycle.md](docs/design/inventory-service/reservation-lifecycle.md) and [concurrency-and-transactions.md](docs/design/inventory-service/concurrency-and-transactions.md) (proposed `SELECT ... FOR UPDATE`, `pg_advisory_xact_lock`, `clock_timestamp()`, scheduled sweep + lazy expiry); awaiting human approval and Phase 4 real-PostgreSQL concurrency tests.
- **Software Versions:** Intentionally unpinned during Phase 0; must be verified from official docs before scaffolding code.

## Current Test Status

- **Not started** (no application code or test suites exist yet).

## Last Verified Build Status

- **Not started** (no build files or Maven project exist yet).

## Next Recommended Action

1. On your Mac, generate and verify the Maven Wrapper (`mvn -N wrapper:wrapper -Dmaven=3.9.16 -Dwrapper=3.3.4 -Dtype=bin && chmod +x mvnw && ./mvnw -version`).
2. Copy `.env.example` to `.env`, set local passwords, start PostgreSQL (`docker compose up -d && docker compose ps`), and verify `postgres:18.7-alpine` manifest (`docker buildx imagetools inspect postgres:18.7-alpine`).
3. Run `./mvnw clean verify` to verify compilation, Flyway migration, Testcontainers integration tests, and readiness `UP`/`DOWN` tests.
4. Once green locally and in GitHub Actions, proceed to **Phase 3: Core Product & Inventory Management** (with early JWT Resource Server & tenant isolation harness).
