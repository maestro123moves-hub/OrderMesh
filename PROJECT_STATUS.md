# OrderMesh — Project Status

## Project Name & Objective

**OrderMesh** — An enterprise order processing and inventory management platform built as a GitHub portfolio project by a senior Java backend engineer to demonstrate backend engineering, distributed systems, Spring Boot, relational database design, multi-tenant security, concurrency control, automated testing, and production-oriented development.

Payments are **simulated only** (no real card collection or financial transactions).

## Current Development Phase

- **Current Phase:** Phase 0 — Architecture & Roadmap Planning (Foundation and development roadmap complete; awaiting review)
- **Architecture Documentation Status:** Complete (drafted for review; all ADRs remain `Proposed` or `Deferred`)
- **Roadmap Document:** [development-roadmap.md](docs/roadmap/development-roadmap.md)
- **Application Implementation:** Not started
- **Testing:** Not started
- **Deployment:** Not started

## Approved Architecture Decisions

*None approved yet.* All ADRs are currently **Proposed** or **Deferred** pending formal architecture review:

- [ADR-0001](docs/adr/0001-monorepo-versus-multiple-repositories.md) — Monorepo vs. Multiple Repositories *(Proposed)*
- [ADR-0002](docs/adr/0002-modular-monolith-versus-microservices.md) — Modular Monolith vs. Microservices *(Proposed: Option B — Inventory Service first)*
- [ADR-0003](docs/adr/0003-database-per-service.md) — Database-per-Service *(Proposed: Logical DB-per-service locally)*
- [ADR-0004](docs/adr/0004-postgresql-versus-mongodb-versus-polyglot-persistence.md) — PostgreSQL vs. MongoDB vs. Polyglot *(Proposed: PostgreSQL + JSONB)*
- [ADR-0005](docs/adr/0005-rabbitmq-versus-kafka.md) — RabbitMQ vs. Kafka *(Proposed / Deferred until 2nd service)*
- [ADR-0006](docs/adr/0006-orchestrated-saga-versus-choreography.md) — Orchestrated Saga vs. Choreography *(Proposed / Deferred until multi-service orders)*
- [ADR-0007](docs/adr/0007-transactional-outbox-and-idempotent-processing.md) — Transactional Outbox & Idempotency *(Proposed / Deferred until async messaging)*
- [ADR-0008](docs/adr/0008-inventory-concurrency-and-stock-reservation.md) — Inventory Concurrency & Reservation *(Proposed)*
- [ADR-0009](docs/adr/0009-multi-tenant-data-isolation.md) — Multi-Tenant Data Isolation *(Proposed: Shared DB/schema + `tenant_id`)*
- [ADR-0010](docs/adr/0010-oauth2-oidc-and-identity-provider.md) — OAuth2/OIDC & Identity Provider *(Deferred: protocol proposed, provider TBD)*
- [ADR-0011](docs/adr/0011-docker-compose-networking-versus-service-discovery.md) — Docker Compose Networking vs. Service Discovery *(Proposed)*
- [ADR-0012](docs/adr/0012-optional-cloud-deployment-strategy.md) — Optional Cloud Deployment Strategy *(Deferred: local-first)*

## Completed Work

- Inspected workspace (confirmed clean repo with existing `README.md` preserved untouched).
- Verified latest stable security references: **OWASP Top 10:2025** and **OWASP ASVS v5.0.0** (released May 30, 2025).
- Created architecture overview ([system-overview.md](docs/architecture/system-overview.md)).
- Created service boundaries document ([service-boundaries.md](docs/architecture/service-boundaries.md)).
- Created data & multi-tenancy document ([data-and-tenancy.md](docs/architecture/data-and-tenancy.md)).
- Created ADRs 0001 through 0012 in `docs/adr/` (all statuses preserved as `Proposed` or `Deferred`).
- Created incremental development roadmap ([development-roadmap.md](docs/roadmap/development-roadmap.md)) with 13 phases (Phase 0–Phase 12), sequencing rationale, and project-wide quality gates.
- Created and updated this `PROJECT_STATUS.md` tracking document.

## Pending Work (Remaining Architecture, Design & Implementation)

- Formally review and approve/revise Phase 0 architecture documentation, ADRs 0001–0012, and the development roadmap.
- Confirm unrecorded foundational tool choices before Phase 2: build tool (Maven vs. Gradle — currently referenced as Maven without a formal ADR) and schema migration tool (Flyway vs. Liquibase).
- Produce Phase 1 detailed design specification for `Inventory Service`: domain model, PostgreSQL schema, API contracts, concurrency primitive, and reservation expiration/TTL strategy.
- Verify and pin current compatible stable software versions from official documentation before scaffolding Phase 2 code.
- Execute Phases 2–12 incrementally per [development-roadmap.md](docs/roadmap/development-roadmap.md), updating this file after every completed phase.

## Known Risks & Unresolved Questions

- **Exact Identity Provider (Keycloak vs. managed free-tier IdP):** Deferred until security phase; must balance local RAM footprint, ARM64 compatibility, and offline usability.
- **JVM Memory Budget & ARM Compatibility:** Running multiple Spring Boot services + PostgreSQL + RabbitMQ + optional Keycloak requires tuning container memory limits, especially on developer laptops or free-tier VMs.
- **Oracle Cloud Always Free Limitations:** Subject to regional ARM capacity availability, idle instance reclamation, and resource limits (explicitly optional / non-blocking).
- **Cross-Tenant Leakage Risk:** Shared-database, shared-schema multi-tenancy requires strict repository/service scoping, automated negative tests, and evaluation of PostgreSQL Row-Level Security (RLS).
- **Reservation Expiration:** Unconfirmed/abandoned stock reservations need a clear TTL and cleanup strategy during `Inventory Service` detailed design.
- **Exact Concurrency Primitive:** Choice between atomic conditional SQL `UPDATE` vs. pessimistic `SELECT ... FOR UPDATE` for stock reservations to be finalized during `Inventory Service` detailed design.
- **Software Versions:** Intentionally unpinned during Phase 0; must be verified from official docs before scaffolding code.

## Current Test Status

- **Not started** (no application code or test suites exist yet).

## Last Verified Build Status

- **Not started** (no build files or Maven project exist yet).

## Next Recommended Action

- **Review the development roadmap and Phase 0 documentation**, confirm/record ADR statuses (plus build tool and schema migration tool decisions), and then authorize **Phase 1: Inventory Service Detailed Design Specification**.
- Application implementation remains **Not started**. Do not begin writing code until Phase 1 design is approved.
