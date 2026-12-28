# ADR-0003: Database-Per-Service

- **Status:** Accepted
- **Date:** 2026-12-26

## Context

In the target architecture, `Inventory Service`, `Order Service`, and `Payment Service` own distinct business lifecycles and invariants. Running separate physical database containers for every service in local Docker Compose consumes additional RAM.

## Problem Being Solved

How should database ownership and isolation be enforced across services without exhausting local or free-tier cloud resources?

## Options Considered

1. **Shared database & shared tables** — All services read and write the same tables.
2. **Physical database-per-service** — One dedicated database server container per service.
3. **Logical database-per-service** — Separate logical databases and isolated credentials per service, hosted on a shared PostgreSQL server in local dev (and separable in production).

## Recommended Decision

Use **logical database-per-service** locally, with strict per-service credentials and zero cross-database access.

## Technical Justification

A shared schema across services destroys autonomy, encourages hidden SQL joins, and turns every schema migration into a coordinated deployment. Separate logical databases with distinct usernames/passwords achieve the exact same architectural and code-level boundary while keeping local Docker Compose lightweight.

## Advantages

- True service data ownership and independent migrations.
- Low memory overhead in local Docker Compose (one PostgreSQL process for all services).
- Trivial to split a logical database onto its own dedicated server later by changing connection configuration only.

## Disadvantages and Trade-offs

- In local environments, one PostgreSQL server crash affects all services simultaneously (a shared operational failure domain).
- Cross-service reporting and joins cannot be done directly in SQL; they require APIs or future read projections.

## Conditions Under Which the Decision Should Be Revisited

- Production workload isolation, noisy-neighbor contention, or independent backup/restore SLAs require separate physical database instances.
- Compliance rules mandate physical separation of payment or tenant data.
