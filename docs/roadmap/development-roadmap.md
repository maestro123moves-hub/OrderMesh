# OrderMesh — Development Roadmap

## 1. Purpose & Planning Grounding

This roadmap defines the incremental engineering sequence for **OrderMesh**, from the current architecture foundation documentation to a working, tested, locally runnable, portfolio-ready platform.

**Sources of truth:**
- [system-overview.md](../architecture/system-overview.md)
- [service-boundaries.md](../architecture/service-boundaries.md)
- [data-and-tenancy.md](../architecture/data-and-tenancy.md)
- [ADR-0001 through ADR-0014](../adr/)
- [Inventory Service Detailed Design](../design/inventory-service/README.md)
- [Phase 2 Technology Baseline](../implementation/phase-2-technology-baseline.md)
- [PROJECT_STATUS.md](../../PROJECT_STATUS.md)

**Status constraints:**
- No ADR statuses are changed by this document. All ADRs remain `Proposed` or `Deferred` until formally approved.
- No software versions are selected or hardcoded here. Exact compatible stable versions must be verified from official sources and pinned during implementation preparation (Phase 2 and each phase that introduces a new technology).
- No calendar dates or duration estimates are assigned. Progress is gated by objective exit criteria.
- Payments are **simulated only**; no real payment gateway, card collection, or financial transactions are ever introduced.
- Detailed `Inventory Service` technical design (tables, SQL, endpoint paths, payloads, reservation state machine) is intentionally excluded and belongs in Phase 1.

---

## 2. Recommended Development Sequence

```mermaid
flowchart TD
    P0["Phase 0: Architecture & Roadmap (Docs Complete)"]
    P1["Phase 1: Inventory Service Design Spec (Docs Complete; Awaiting Approval)"]
    P2["Phase 2: Repo, Build, CI & Inventory Skeleton"]
    P3["Phase 3: Core Product & Inventory + Early Security Harness"]
    P4["Phase 4: Reservations, Release & Concurrency Protection"]
    P5["Phase 5: Real OAuth2/OIDC IdP & Security Hardening"]
    P6["Phase 6: Order Service (Sync Vertical Slice)"]
    P7["Phase 7: Payment Service (Simulated)"]
    P8["Phase 8: RabbitMQ, Outbox, Idempotency & Saga"]
    P9["Phase 9: API Gateway"]
    P10["Phase 10: Frontend (React & TypeScript)"]
    P11["Phase 11: Quality, Observability & Production Readiness"]
    P12["Phase 12: Local Delivery, Optional Cloud & Portfolio Polish"]

    P0 --> P1 --> P2 --> P3 --> P4 --> P5 --> P6 --> P7 --> P8 --> P9 --> P10 --> P11 --> P12
```

*Why this order?* It delivers one working, tested business capability at a time, enforces tenant isolation and security invariants early without blocking domain work on an unresolved IdP, introduces PostgreSQL and concurrency testing directly inside `Inventory Service`, defers RabbitMQ/Saga/API Gateway until genuine cross-service workflows exist, and delays the frontend until backend contracts stabilize.

---

## 3. Sequencing Decisions & Rationale

| Question | Recommended Sequence & Rationale |
| :--- | :--- |
| **When should the first `Inventory Service` become independently runnable?** | **Phase 2**, as a minimal health-checkable skeleton connected to local PostgreSQL with schema migrations and CI running before any business features are added. |
| **When should PostgreSQL and a migration tool (e.g., Flyway) be introduced?** | **Phase 2**, alongside the `Inventory Service` skeleton, so every schema change is versioned and tested against real PostgreSQL from the first domain feature. *(Note: existing docs do not formally record a Flyway vs. Liquibase ADR; confirm that choice before Phase 2 starts.)* |
| **When should database-level concurrency testing happen?** | **Phase 4**, immediately when stock reservation and release behavior is implemented—never deferred to late performance testing. |
| **How early should tenant isolation be implemented and tested?** | **Phase 3**, from the very first product and inventory operations. Retrofitting `tenant_id` scoping after features exist risks subtle cross-tenant leaks across queries and tests. |
| **Authentication before or after the first functional inventory endpoints?** | **Hybrid (Recommended):** Enforce **Spring Security Resource Server JWT validation, `tenant_id` claim extraction, and RBAC** in **Phase 3** using mocked/test JWTs (as noted in ADR-0010), *before* exposing functional inventory operations as complete. Defer choosing and wiring the **real Identity Provider** (Keycloak vs. managed free-tier OIDC IdP) to **Phase 5**. *Trade-off:* Adds modest test-security setup in Phase 3, but prevents building tenant-blind endpoints that must be rewritten later—without stalling domain work on IdP RAM/ARM evaluation. |
| **When should `Order Service` and `Payment Service` be introduced?** | **`Order Service` in Phase 6** (only after `Inventory Service` is stable and secured). **`Payment Service` in Phase 7** (once order creation and lifecycle exist to consume simulated payment outcomes). |
| **What must be working before RabbitMQ and Saga are introduced?** | **All three business services** (`Inventory`, `Order`, `Payment`) must have stable domain logic, isolated logical databases/credentials, independent tenant/auth enforcement, and passing integration tests (**Phases 3–7**) before introducing RabbitMQ, Transactional Outbox, idempotency, and Saga orchestration (**Phase 8**). |
| **When should the `API Gateway` be added?** | **Phase 9**, after multiple business services exist and cross-service workflows work end-to-end. Adding it earlier creates routing boilerplate without solving a real problem. |
| **At what point should the frontend begin?** | **Phase 10**, once backend service boundaries, contracts, authentication flow, and gateway entry point are stable enough to avoid rework. |
| **Which automated tests should exist from the first implementation increment?** | **From Phase 2:** clean build, unit test harness, service startup/health smoke test, and database migration verification against real PostgreSQL (e.g., Testcontainers). **From Phase 3:** repository/service/API integration tests and negative cross-tenant/RBAC tests. |
| **When should observability and performance testing become meaningful?** | Basic correlation IDs and structured logs start with distributed flows (**Phase 8**). Dedicated metrics/tracing evaluation, concurrent load testing, and performance testing happen in **Phase 11**, once the full multi-service flow exists to measure. |
| **Independent vs. blocked tasks?** | **Independent (can run in parallel when approved):** Phase 11 portfolio security/lint research, ADR review discussions, and IdP comparison notes (before Phase 5). **Strictly sequential:** Inventory domain before reservations; real DB before concurrency tests; Inventory + Order + Payment before RabbitMQ/Saga; stable APIs before Frontend. |

---

## 4. Phased Roadmap

### Phase 0 — Architecture Foundation & Development Roadmap *(Documentation Complete; Awaiting Approval)*

1. **Objective:** Establish a reviewed architectural baseline and an incremental delivery plan before writing application code.
2. **Scope:** Architecture overview, service boundaries, data and multi-tenancy strategy, ADRs 0001–0012, development roadmap, and `PROJECT_STATUS.md`.
3. **Prerequisites:** Initial repository with `README.md`.
4. **Technology:** Markdown documentation and Mermaid diagrams only.
5. **Implementation deliverables:** `docs/architecture/*.md`, `docs/adr/*.md`, `docs/roadmap/development-roadmap.md`, `PROJECT_STATUS.md`.
6. **Testing strategy:** Manual peer/developer review for internal consistency, completeness, and adherence to scope restrictions.
7. **Acceptance criteria:** All required architecture documents, ADRs, roadmap, and status tracking exist; zero code/build/config files are introduced; unresolved choices are explicitly labeled.
8. **Exit gate:** Developer formally reviews the architecture docs, approves or updates relevant ADR statuses, and authorizes Phase 1.
9. **Risks and dependencies:** Unresolved ADRs (especially build tool choice, migration tool choice, ADR-0002, ADR-0008, ADR-0009, ADR-0010) must be tracked cleanly rather than silently assumed.

---

### Phase 1 — Inventory Service Detailed Design Specification

1. **Objective:** Produce a precise, implementation-ready technical design for `Inventory Service` before scaffolding code.
2. **Scope:** Domain model and invariants; product/pricing/metadata (`JSONB`) design; stock ledger and adjustment rules; reservation lifecycle and expiration/TTL strategy; chosen concurrency primitive (resolving ADR-0008 details); PostgreSQL schema design; REST contract overview and error conventions; tenant-scoping and authorization rules; audit logging events.
3. **Prerequisites:** Phase 0 reviewed; ADR-0001, ADR-0002, ADR-0003, ADR-0004, ADR-0008, and ADR-0009 approved or explicitly agreed for Increment 1.
4. **Technology:** Documentation only (Markdown, Mermaid diagrams).
5. **Implementation deliverables:** Detailed `Inventory Service` design specification document(s) under `docs/design/` (or equivalent approved path) and updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Design walkthrough checking edge cases: overselling, duplicate requests, expired reservations, invalid adjustments, and cross-tenant identifier probing.
7. **Acceptance criteria:** Every `Inventory Service` invariant, failure mode, reservation expiration behavior, and tenant boundary is unambiguously specified so Phase 2–4 implementation needs no guesswork.
8. **Exit gate:** Developer approves the `Inventory Service` design specification and confirms readiness to verify/pin software versions for Phase 2.
9. **Risks and dependencies:** Leaving reservation expiration or concurrency strategy ambiguous here will cause rework in Phase 4.

---

### Phase 2 — Project Foundation, CI & Inventory Service Skeleton

1. **Objective:** Create a reproducible monorepo build, CI verification pipeline, local PostgreSQL runtime, and a minimal runnable `Inventory Service` skeleton.
2. **Scope:**
   - Monorepo directory structure and coding/testing conventions.
   - Verify and pin compatible stable versions from official documentation (Java, Spring Boot, build tool, PostgreSQL, schema migration tool, Testcontainers).
   - Confirm build tool (proposed in [ADR-0013](../adr/0013-build-tool-maven-versus-gradle.md) — Maven + Wrapper; awaiting approval).
   - Confirm schema migration tool (proposed in [ADR-0014](../adr/0014-database-migration-tool-flyway-versus-liquibase.md) — Flyway; awaiting approval).
   - Initial GitHub Actions CI running clean builds and automated tests on pushes/PRs.
   - Local PostgreSQL via Docker Compose with isolated database/credentials for `Inventory Service`.
   - Minimal runnable `Inventory Service` with health check and initial schema migration execution.
3. **Prerequisites:** Phase 1 design approved; Phase 2 gating ADRs approved (`ADR-0001`, `ADR-0002`, `ADR-0003`, `ADR-0004`, `ADR-0008`, `ADR-0009`, `ADR-0011`, `ADR-0013`, `ADR-0014`). Deferred decisions (`ADR-0005`, `ADR-0006`, `ADR-0007`, `ADR-0010`, `ADR-0012`) do **not** block Phase 2.
4. **Technology:** Java, Spring Boot, Maven Wrapper (or approved build tool wrapper), PostgreSQL, schema migration tool (e.g., Flyway — pending explicit confirmation), Docker Compose, GitHub Actions, JUnit/Testcontainers.
5. **Implementation deliverables:** Monorepo skeleton, pinned build configuration + wrapper, initial CI workflow, local Docker Compose file for PostgreSQL, runnable `Inventory Service` skeleton, startup/health check, updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Clean reproducible build via wrapper; CI execution verification; automated integration test verifying application startup, database connectivity, and clean migration execution against a real PostgreSQL container.
7. **Acceptance criteria:**
   - A fresh clone builds and runs automated tests cleanly using only the repository wrapper.
   - Local PostgreSQL starts cleanly via Docker Compose and `Inventory Service` connects using non-admin credentials.
   - Initial migration applies cleanly on an empty database and application health check reports healthy.
   - GitHub Actions CI runs and reports actual pass/fail results.
8. **Exit gate:** Clean CI run verified, version pinning recorded with official source URLs, and code reviewed before starting domain features.
9. **Risks and dependencies:** Unverified dependency compatibility or missing ARM64 image support for local Docker tooling.

---

### Phase 3 — Core Product & Inventory Management (with Early Tenant Isolation & Auth Harness)

1. **Objective:** Deliver the first complete, tenant-isolated business capabilities of `Inventory Service`: products, pricing, variable metadata, stock initialization, stock adjustments, and availability queries.
2. **Scope:**
   - Product creation, retrieval, update, validation, and variable metadata support (using PostgreSQL `JSONB` where justified).
   - Inventory initialization, controlled stock adjustments (preventing invalid/negative stock), and stock availability lookup.
   - Stateless JWT Resource Server enforcement (using test/mocked JWTs until Phase 5 selects a real IdP).
   - Trusted `tenant_id` extraction strictly from verified JWT claims (never trusting client headers/body overrides).
   - Role-based access control (RBAC) for administrative vs. standard operations.
   - Consistent, non-leaking error handling and input validation.
3. **Prerequisites:** Phase 2 exit gate passed; Phase 1 design approved; ADR-0009 agreed.
4. **Technology:** Spring Boot Web/Data/Validation, Spring Security OAuth2 Resource Server (test JWT issuer/decoder for tests), PostgreSQL (`JSONB`), schema migrations, Testcontainers.
5. **Implementation deliverables:** Product and inventory domain/persistence/API layers, security configuration for JWT + RBAC + tenant context, error-handling layer, comprehensive unit and integration tests, updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Unit tests for domain validation and invariants; PostgreSQL-backed integration tests for persistence and `JSONB` behavior; API integration tests; **negative security tests** verifying unauthenticated, unauthorized-role, forged-header, and cross-tenant requests are rejected without leaking foreign-tenant existence.
7. **Acceptance criteria:**
   - Products and variable attributes can be created, updated, validated, and retrieved reliably within the caller's tenant.
   - Invalid stock adjustments (e.g., causing negative stock or invalid quantities) are rejected without corrupting persisted inventory state.
   - A tenant cannot retrieve, modify, or infer the existence of another tenant's products or inventory.
   - Supplying a spoofed tenant identifier in request headers/body/params never overrides the authenticated JWT claim.
   - Unauthenticated requests and insufficient-role administrative requests are rejected.
8. **Exit gate:** All acceptance tests pass against real PostgreSQL, security negative tests pass, and code is reviewed.
9. **Risks and dependencies:** Deferring real IdP integration means test JWT generation must strictly mirror realistic issuer/signature/claim validation so Phase 5 stays a configuration change rather than a rewrite.

---

### Phase 4 — Stock Reservations, Release Lifecycle & Concurrency Protection

1. **Objective:** Implement reliable stock reservation, release, and expiration behaviors that prevent overselling under concurrent access.
2. **Scope:**
   - Stock reservation reducing available quantity atomically.
   - Explicit reservation release restoring available quantity without double-release corruption.
   - Reservation expiration/TTL handling so abandoned pending reservations do not lock stock indefinitely.
   - Database-level concurrency control (short transaction using the primitive selected in Phase 1 / ADR-0008, backed by DB constraints).
   - Tenant isolation enforced across all reservation/release operations.
   - Idempotent safety for repeated release/expiration attempts where required.
3. **Prerequisites:** Phase 3 exit gate passed; concurrency primitive and expiration strategy finalized in Phase 1.
4. **Technology:** Same as Phase 3 (no Redis or external locking infrastructure).
5. **Implementation deliverables:** Reservation domain/persistence/API/expiration logic, DB-level constraints and concurrency controls, multi-threaded concurrency test suite, updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Unit tests for lifecycle transitions; PostgreSQL integration tests for reserve/release/expire flows; **deterministic multi-threaded concurrency integration tests** firing competing reservation requests for scarce stock against real PostgreSQL; negative cross-tenant reservation/release tests.
7. **Acceptance criteria:**
   - Concurrent reservation attempts against limited stock **never** cause available quantity to become negative or oversell beyond initial stock.
   - Releasing an active reservation restores the exact reserved quantity once; repeated release attempts do not inflate stock.
   - Expired reservations release their held stock cleanly according to the designed TTL policy.
   - A tenant cannot reserve, view, or release another tenant's stock or reservations.
   - No outbound network calls are executed while holding database row locks.
8. **Exit gate:** Concurrency test suite passes repeatedly without flakiness; full `Inventory Service` baseline is reviewed and stabilized before introducing Phase 5.
9. **Risks and dependencies:** Lock contention or deadlock risk if multi-item reservations acquire locks in inconsistent order (must be addressed in design and tested).

---

### Phase 5 — Real OAuth2/OIDC Identity Provider & Security Hardening

1. **Objective:** Resolve ADR-0010, integrate a real OAuth2/OIDC identity provider, and harden `Inventory Service` before multiplying the service count.
2. **Scope:**
   - Evaluate and decide Identity Provider (self-hosted Keycloak vs. managed free-tier OIDC provider), considering RAM budget, ARM64 support, and local offline usability.
   - Configure issuer/JWKS integration, roles, and trusted `tenant_id` claim mapping.
   - Externalize secrets/configuration (zero hardcoded credentials).
   - Structured security audit logging (without logging tokens/secrets).
   - Evaluate optional PostgreSQL Row-Level Security (RLS) defense-in-depth layer.
   - Baseline OWASP Top 10:2025 and OWASP ASVS v5.0.0 review for `Inventory Service`.
3. **Prerequisites:** Phase 4 exit gate passed; ADR-0010 resolved and recorded.
4. **Technology:** Selected OAuth2/OIDC identity provider (TBD), Spring Security OAuth2 Resource Server, Docker Compose (if self-hosted).
5. **Implementation deliverables:** Updated ADR-0010, IdP local configuration/integration notes, live JWT validation in `Inventory Service`, audit logging, end-to-end authenticated smoke tests, updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Real token acquisition + authenticated API tests; expired/wrong-issuer/tampered-token rejection tests; role and multi-tenant negative tests; audit-log verification ensuring sensitive fields are excluded.
7. **Acceptance criteria:**
   - `Inventory Service` rejects missing, expired, malformed, and wrong-issuer/wrong-audience JWTs from the real IdP flow.
   - Valid tokens carrying distinct tenant claims and roles enforce expected access and isolation end-to-end.
   - No credentials, signing keys, or secrets are hardcoded in source control.
   - Local stack RAM usage remains practical on the developer machine.
8. **Exit gate:** ADR-0010 updated, real-IdP end-to-end verification recorded, and security baseline reviewed.
9. **Risks and dependencies:** Self-hosted Keycloak increases local Docker RAM footprint and startup time; managed IdPs introduce external account/internet dependency.

---

### Phase 6 — Order Service (Synchronous Vertical Slice)

1. **Objective:** Introduce the second independently deployable service (`Order Service`) with isolated data ownership and basic synchronous validation against `Inventory Service`.
2. **Scope:**
   - Logical `order` database with isolated database credentials (no access to `inventory` database).
   - Order creation, lifecycle transitions, order history, and retrieval.
   - Snapshotting ordered item details (e.g., SKU, unit price at order time) so historical totals remain immutable.
   - Synchronous lookup/validation against `Inventory Service` for product/availability checks with bounded timeouts and safe failure handling.
   - Idempotency protection for duplicate order submission where required.
   - Independent JWT validation, RBAC, and `tenant_id` isolation inside `Order Service`.
   - Service-level CI build/test integration and Docker Compose wiring via built-in DNS (ADR-0011).
3. **Prerequisites:** Phase 5 exit gate passed; ADR-0003 and ADR-0011 approved.
4. **Technology:** Java, Spring Boot, PostgreSQL (logical `order` DB), schema migrations, HTTP client with timeouts, Docker Compose, Testcontainers.
5. **Implementation deliverables:** `Order Service` application, migrations, isolated DB credentials, sync client + failure handling, tests, Docker Compose entry, updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Unit tests for order state transitions and validation; PostgreSQL integration tests; service integration tests mocking `Inventory Service` failures/timeouts; cross-tenant negative tests; end-to-end local multi-service smoke test.
7. **Acceptance criteria:**
   - `Order Service` runs independently using its own database credentials and cannot query `Inventory Service`'s database.
   - Orders can be created, retrieved, and tracked with immutable item/price snapshots.
   - Invalid orders or unavailable `Inventory Service` dependencies fail cleanly without leaving corrupted state.
   - A tenant cannot view, cancel, or modify another tenant's orders.
   - Duplicate order submission with the same idempotency key does not create duplicate orders.
8. **Exit gate:** Both services build, pass tests in CI, run together locally via Docker Compose DNS, and pass review.
9. **Risks and dependencies:** Tight synchronous coupling will be intentionally replaced by async Saga orchestration for multi-step order processing in Phase 8.

---

### Phase 7 — Payment Service (Simulated Payments & Failure Injection)

1. **Objective:** Introduce the third independently deployable service (`Payment Service`) providing strictly simulated payment authorisation, rejection, and refund records with controlled dev/test failure simulation.
2. **Scope:**
   - Logical `payment` database with isolated credentials.
   - Simulated payment authorisation, rejection, and refund recording (no real gateways, card numbers, or financial data).
   - Safe, profile-restricted failure simulation controls (enabled **only** in dev/test; disabled and rejected outside those profiles).
   - Idempotent handling of repeated authorisation/refund requests.
   - Independent JWT validation, RBAC, and `tenant_id` isolation inside `Payment Service`.
   - CI integration and Docker Compose DNS wiring.
3. **Prerequisites:** Phase 6 exit gate passed.
4. **Technology:** Java, Spring Boot, PostgreSQL (logical `payment` DB), schema migrations, Docker Compose, Testcontainers.
5. **Implementation deliverables:** `Payment Service` application, migrations, isolated DB credentials, simulated payment outcomes, environment-guarded failure injection, tests, Docker Compose entry, updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Unit tests for payment outcome rules; integration tests verifying simulated success, rejection, refund, and idempotency; **negative security tests** confirming failure simulation cannot be enabled or invoked in production-like profiles and enforcing cross-tenant isolation.
7. **Acceptance criteria:**
   - Simulated authorisation, rejection, and refund flows persist accurate payment history independently of `Order Service` and `Inventory Service`.
   - Duplicate authorisation/refund requests do not create duplicate ledger records.
   - Failure simulation works deterministically in dev/test profiles and is demonstrably disabled under non-dev/test configuration.
   - No real card/banking fields or external payment providers exist anywhere in the codebase.
   - Cross-tenant access to simulated payment records is blocked.
8. **Exit gate:** All three business services run cleanly, pass CI and negative tests, and are reviewed before introducing distributed messaging.
9. **Risks and dependencies:** Ensuring failure simulation flags never leak into production-like defaults (OWASP A02:2025 – Security Misconfiguration).

---

### Phase 8 — Distributed Workflows: RabbitMQ, Transactional Outbox, Idempotency & Orchestrated Saga

1. **Objective:** Replace fragile cross-service multi-step coordination with reliable asynchronous messaging, compensating transactions, and end-to-end traceability.
2. **Scope *(in internal dependency order)*:**
   1. **Correlation IDs & baseline structured logging** across `Order`, `Inventory`, and `Payment` so distributed traces are debuggable immediately.
   2. **RabbitMQ broker integration** in local Docker Compose (resolving ADR-0005).
   3. **Transactional Outbox + polling relay** inside participating services to eliminate dual-writes (resolving ADR-0007).
   4. **Idempotent message consumers** preventing duplicate processing under at-least-once delivery.
   5. **Retry policies & dead-letter queues (DLQs)** for transient vs. poison messages.
   6. **Orchestrated Saga** owned by `Order Service` coordinating: pending order -> stock reservation -> simulated payment -> confirmation, **and** compensating actions (releasing reserved stock / refunding or cancelling) on rejection or timeout (resolving ADR-0006).
3. **Prerequisites:** Phases 6 and 7 exit gates passed; ADR-0005, ADR-0006, and ADR-0007 approved.
4. **Technology:** RabbitMQ, Spring AMQP, PostgreSQL (outbox & processed-message tables), Docker Compose, Testcontainers (RabbitMQ + PostgreSQL).
5. **Implementation deliverables:** RabbitMQ Docker Compose configuration, outbox/relay and idempotency components, retry/DLQ handling, Saga orchestrator state persistence and compensation paths, correlation ID propagation, integration/failure-scenario test suite, updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Real RabbitMQ + PostgreSQL integration tests covering:
   - Happy path end-to-end order confirmation.
   - Insufficient stock failure (no payment attempted).
   - Simulated payment rejection (reserved stock is compensated/released; order ends cancelled/failed).
   - Duplicate message redelivery (no double reserve, no double payment record).
   - Broker unavailability during commit (outbox retains and later publishes event without loss).
   - Message timeout / poison message routing to DLQ.
7. **Acceptance criteria:**
   - Killing/disconnecting RabbitMQ during a DB commit never loses an outbound business event once the broker recovers.
   - Replaying any command or event message does not double-reserve stock or duplicate payment records.
   - Payment rejection reliably triggers stock release and updates order status to a terminal failure/cancelled state.
   - Poison messages land in DLQ rather than looping infinitely.
   - Every cross-service workflow shares a traceable correlation ID in logs.
8. **Exit gate:** All failure and compensation scenarios pass deterministically against real RabbitMQ and PostgreSQL; full distributed flow is reviewed.
9. **Risks and dependencies:** Outbox growth requires a retention/cleanup note; message schema evolution requires disciplined contract compatibility; Saga timeouts must be tuned carefully to avoid false compensations.

---

### Phase 9 — API Gateway

1. **Objective:** Introduce a single external entry point once multiple business services and distributed workflows are working.
2. **Scope:**
   - External routing to `Inventory`, `Order`, and `Payment` services.
   - Edge-level JWT validation, rate limiting, CORS, and secure header hygiene.
   - Correlation ID generation/forwarding at the edge.
   - **Explicit limitation:** Business services continue to independently validate JWTs, RBAC, and `tenant_id` isolation.
3. **Prerequisites:** Phase 8 exit gate passed.
4. **Technology:** Spring Cloud Gateway (version verified/pinned when phase starts), Docker Compose.
5. **Implementation deliverables:** `API Gateway` application, routing/rate-limit configuration, CI integration, Docker Compose wiring, integration tests, updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Route forwarding tests, unauthenticated request rejection at edge, rate-limit enforcement tests, and verification that bypassing the gateway directly to a service still enforces JWT/RBAC/tenant isolation.
7. **Acceptance criteria:**
   - External clients reach all three business services through one gateway entry point with working correlation IDs.
   - Excessive requests trigger configured rate-limit responses.
   - Direct calls to a downstream service without valid auth or with a cross-tenant claim are still rejected by the service itself.
8. **Exit gate:** Gateway + all three services + RabbitMQ + PostgreSQL (+ IdP if self-hosted) pass end-to-end smoke tests locally.
9. **Risks and dependencies:** Additional JVM memory footprint in local Docker Compose; version alignment between Spring Boot and Spring Cloud must be verified from official docs before adding dependencies.

---

### Phase 10 — Frontend Application (React & TypeScript)

1. **Objective:** Deliver a clean web UI demonstrating OrderMesh's business workflows without distracting from backend engineering depth.
2. **Scope:**
   - Product and inventory management views (create/update products, adjustments, availability).
   - Order placement, order history, and lifecycle/tracking views.
   - Administrative views appropriate to user roles.
   - OAuth2/OIDC login integration matching the chosen IdP.
   - Clear API error handling (including simulated payment failures and insufficient stock).
3. **Prerequisites:** Phase 9 exit gate passed; backend API contracts and IdP flow stable.
4. **Technology:** React, TypeScript, standard open-source frontend tooling (exact tooling and versions verified at phase start).
5. **Implementation deliverables:** Frontend application in monorepo, container/Compose integration (if appropriate), UI tests/smoke checks, updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Component/unit tests for core state and error handling; automated smoke/E2E verification of primary login -> inventory -> order placement -> failure/cancellation flows.
7. **Acceptance criteria:**
   - Authenticated users can manage products/inventory (per role), place orders, view order history/status, and observe clear errors on stock shortage or simulated payment failure.
   - Tokens are handled securely without exposing secrets or allowing cross-tenant UI state leakage.
   - Full workflow runs locally against the `API Gateway`.
8. **Exit gate:** Primary user journeys demonstrated cleanly end-to-end with zero blocking UI or API contract mismatches.
9. **Risks and dependencies:** Browser CORS/redirect configuration with the selected IdP; avoid over-investing in visual polish over functional clarity.

---

### Phase 11 — Quality, Observability & Production Readiness

1. **Objective:** Validate reliability, security, observability, and operational debuggability across the complete platform before finalizing portfolio delivery.
2. **Scope:**
   - Contract testing between services where justified (e.g., REST/message contract compatibility checks).
   - End-to-end automated system tests covering full happy-path and compensation flows.
   - Concurrent load testing for `Inventory Service` reservation hotspots and performance baseline measurement.
   - Observability: structured logging, health/readiness endpoints, metrics, and distributed tracing evaluation (introduce monitoring containers only to demonstrate a concrete capability and stay within local RAM limits).
   - Dependency vulnerability scanning and container image scanning.
   - Structured **OWASP Top 10:2025** and **OWASP ASVS v5.0.0** verification review (documenting findings honestly; no claims of official certification).
   - Operational troubleshooting and recovery documentation (e.g., inspecting DLQs, verifying outbox lag, resetting local dev data).
3. **Prerequisites:** Phase 10 (or Phase 9 if frontend is temporarily paused) exit gate passed.
4. **Technology:** Testing/load-testing tools, dependency/container scanners, OpenTelemetry/Micrometer or equivalent observability tooling (exact choices & versions verified at phase start).
5. **Implementation deliverables:** Contract/E2E/load test suites, recorded performance/concurrency benchmark summary, observability setup (if justified), security scan configs and remediation log, operational runbooks, updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Execute full unit, integration, contract, E2E, concurrency, and load tests; capture actual metrics/results; run security and container scans and record unresolved findings honestly.
7. **Acceptance criteria:**
   - Load testing confirms zero overselling under sustained concurrent reservation requests.
   - Critical and high security scan findings are either remediated or explicitly documented with rationale.
   - An engineer can diagnose a failed order workflow end-to-end using correlation IDs, logs, health endpoints, and DLQ inspection docs.
   - Skipped, mocked, or unexecuted tests are explicitly disclosed.
8. **Exit gate:** Verification report reviewed; known limitations and non-blocking gaps clearly documented.
9. **Risks and dependencies:** Heavy observability stacks (e.g., full ELK/Prometheus/Grafana/Tempo) can overwhelm local RAM; keep observability lightweight and purposeful.

---

### Phase 12 — Local Delivery, Optional Cloud Evaluation & Portfolio Presentation

1. **Objective:** Ensure anyone cloning OrderMesh can run, understand, and evaluate the entire platform cleanly—and optionally evaluate a zero-cost cloud demo.
2. **Scope:**
   - Verify full one-command local Docker Compose startup from a clean clone (building on incremental Compose files from earlier phases).
   - Upgrade GitHub Actions CI into a complete CI verification and security-scanning pipeline.
   - Reproducible setup/execution documentation and API usage examples.
   - Improve `README.md`, finalize architecture diagrams, capture screenshots/demo material, and verify all ADRs accurately reflect the built system.
   - **Optional:** Evaluate Oracle Cloud Always Free (ARM64) or free hosted alternatives per ADR-0012 (strictly optional and best-effort; never a blocker).
3. **Prerequisites:** Phase 11 exit gate passed.
4. **Technology:** Docker Compose, GitHub Actions, Markdown/Mermaid documentation (optional free cloud host if evaluated).
5. **Implementation deliverables:** Final verified local Docker Compose stack, full CI/security pipeline, polished `README.md`, API examples, screenshots/demo notes, cloud feasibility note (if evaluated), final updated `PROJECT_STATUS.md`.
6. **Testing strategy:** Clean-machine / fresh-clone verification of local startup, build, test, and primary end-to-end demo flows.
7. **Acceptance criteria:**
   - Fresh-clone setup instructions bring up the full local OrderMesh stack reliably using free, open-source software only.
   - Portfolio documentation clearly communicates business flows, architecture decisions, trade-offs, failure handling, concurrency strategy, and security controls.
   - CI pipeline builds, tests, and scans all services with green, accurately reported results.
   - Optional cloud deployment status is clearly stated as either verified or intentionally deferred—never blocking completion.
8. **Exit gate:** Final developer sign-off that the project accurately demonstrates senior-level Java backend engineering and every design choice can be defended clearly in an interview.
9. **Risks and dependencies:** Oracle Cloud Always Free ARM capacity shortages, idle instance reclamation, and RAM limits (ADR-0012).

---

## 5. Project-Wide Quality Gates

These rules apply across **every** implementation phase without exception:

1. **Independent verification required:** No phase is accepted solely because an AI coding agent reports completion. Code, tests, and outputs must be manually reviewed by the developer.
2. **Clean reproducible build:** Where a build exists, the project must compile cleanly from scratch using the repository's build wrapper.
3. **Real test execution & honest reporting:** Automated tests must actually be executed and their real pass/fail output recorded. Tests that are skipped, disabled, mocked, or not executed must be explicitly labeled—never reported as passing.
4. **Real database & broker integration tests:** Persistence, migration, concurrency, outbox, and Saga behavior must be verified against real containerized PostgreSQL/RabbitMQ instances (e.g., Testcontainers), not solely in-memory substitutes or mocks.
5. **Negative security testing mandatory:** Every security-sensitive or tenant-scoped feature requires negative tests (unauthenticated access, wrong role, forged tenant header, cross-tenant ID probing, tampered/expired JWTs, disabled dev-only flags).
6. **Fix before advancing:** Defects discovered during review or testing must be resolved before starting the next dependent increment.
7. **No disguised placeholders:** Temporary mocks, stubbed integrations, or hardcoded responses must never be presented as completed production-like capabilities.
8. **ADR governance:** Any change to an architectural decision or boundary requires documenting or updating an ADR—no silent drift.
9. **Continuous status accuracy:** `PROJECT_STATUS.md` and relevant docs must be updated at the end of every phase to match actual implementation, test, and build state.
10. **Version verification discipline:** Whenever a new tool, runtime, or dependency is introduced, verify its stable compatible version from official documentation, record the source URL, and pin it in the repository.
11. **Reproducible acceptance proof:** Every phase must document a clear, repeatable command or verification procedure proving its acceptance criteria.
12. **Interview defensibility:** Every implemented pattern, class boundary, SQL constraint, and trade-off must remain clear enough that the developer can explain *why* it exists and *how* it fails.

---

## 6. Unresolved Decisions & Gaps Carried Forward

The following items are **not** finalized by the existing architecture documents or this roadmap and must be resolved at the indicated gate:

| Item | Current Status | Must Be Resolved Before |
| :--- | :--- | :--- |
| **Formal approval of ADRs 0001–0014** | All `Proposed` or `Deferred` | Phase 1 / relevant introducing phase |
| **Build tool (Maven vs. Gradle)** | Proposed in [ADR-0013](../adr/0013-build-tool-maven-versus-gradle.md) (`Maven + Wrapper`) — awaiting approval | Phase 2 |
| **Schema migration tool (Flyway vs. Liquibase)** | Proposed in [ADR-0014](../adr/0014-database-migration-tool-flyway-versus-liquibase.md) (`Flyway`) — awaiting approval | Phase 2 |
| **Concurrency primitive, idempotency lock & reservation TTL** | Proposed (`SELECT ... FOR UPDATE`, `pg_advisory_xact_lock`, configurable TTL) — awaiting approval | Phase 4 |
| **PostgreSQL Row-Level Security (RLS)** | Optional defense-in-depth (ADR-0009) | Phase 5 |
| **OAuth2/OIDC Identity Provider selection** | `Deferred` (Keycloak vs. managed free-tier IdP — ADR-0010) | Phase 5 |
| **Observability / tracing stack** | Not yet selected | Phase 8 (basic logs) / Phase 11 (full stack) |
| **Contract testing & load-testing tooling** | Not yet selected | Phase 11 |
| **Frontend tooling details beyond React/TypeScript** | Not yet selected | Phase 10 |
| **Optional cloud deployment (Oracle Cloud Always Free vs. other)** | `Deferred` (ADR-0012) | Phase 12 (optional) |
| **Exact software versions** | Intentionally unpinned | Phase 2 & each phase introducing new tech |
