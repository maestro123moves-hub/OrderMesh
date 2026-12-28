# ADR-0002: Modular Monolith Versus Independently Deployable Microservices

- **Status:** Accepted
- **Date:** 2026-12-26

## Context

OrderMesh's target architecture comprises four deployable applications (`Inventory Service`, `Order Service`, `Payment Service`, `API Gateway`). The project is developed incrementally by one senior Java backend engineer to demonstrate distributed systems, Spring Boot, security, testing, and production-oriented engineering.

## Problem Being Solved

How should the codebase be structured and deployed initially so we demonstrate real distributed-systems patterns without drowning in premature operational complexity?

## Options Considered

1. **Option A: Modular Monolith first, then extract into microservices** — Build Inventory, Order, and Payment as well-separated modules inside a single Spring Boot deployable, then split them later.
2. **Option B: Inventory Service first, progressively add independently deployable services** — Start with one real deployable (`Inventory Service`), complete and test its flows, then add `Order Service`, `Payment Service`, and finally `API Gateway` one at a time.
3. **Option C: Implement all proposed microservices immediately** — Scaffold all four services, broker, and gateway on Day 1.

## Recommended Decision

**Option B: Start with an independently deployable `Inventory Service` and progressively introduce other independently deployable services.**

*(Note: Honest architectural comparison — for a typical early-stage business product with one developer, Option A is usually the safer default because it eliminates network/distributed-transaction overhead until scale demands it. Option B is recommended here specifically because OrderMesh's primary portfolio objective is demonstrating real distributed-systems engineering, while avoiding the waste and empty scaffolding of Option C.)*

## Technical Justification

- Option C fails every pragmatic check: excessive boilerplate, premature API Gateway, difficult debugging, and slower time to the first working business flow.
- Option A minimizes initial operational cost, but risks never actually completing the extraction phase and hides true distributed-systems mechanics (outbox, Saga, independent DB credentials, async failure handling) behind in-process method calls.
- Option B preserves incremental discipline (one working service and business flow at a time, Catalog merged into Inventory, no empty Notification Service, no API Gateway until multiple services exist) while building real deployable boundaries from the start.

## Advantages

- Delivers a working, thoroughly tested `Inventory Service` quickly without scaffolding unused services.
- Every subsequent service introduces a genuine distributed-systems problem (e.g., Saga orchestration when `Order Service` arrives; failure simulation when `Payment Service` arrives).
- Avoids a risky "big bang" monolith-to-microservices rewrite later.

## Disadvantages and Trade-offs

- Higher eventual local memory/CPU usage, Docker Compose complexity, and integration-testing overhead compared to a modular monolith.
- Cross-service flows require careful contract versioning, idempotency, and observability from the moment the second service is added.

## Conditions Under Which the Decision Should Be Revisited

- Local hardware or free-tier deployment constraints make running multiple JVMs impractical.
- Development velocity stalls on infrastructure plumbing before core business flows are working (in which case temporarily co-locating modules inside one process is acceptable).
