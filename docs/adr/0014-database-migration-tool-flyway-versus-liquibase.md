# ADR-0014: Database Migration Tool — Flyway Versus Liquibase

- **Status:** Accepted
- **Date:** 2026-12-26

## Context

`Inventory Service` (and future `Order Service` and `Payment Service`) use PostgreSQL with logical database-per-service ownership ([ADR-0003](0003-database-per-service.md), [ADR-0004](0004-postgresql-versus-mongodb-versus-polyglot-persistence.md)). Schema evolution must be versioned, repeatable, and verified automatically against real PostgreSQL during tests and startup.

## Problem Being Solved

Which open-source database migration tool should manage versioned schema changes for `Inventory Service` and future OrderMesh services?

## Options Considered

1. **Flyway (Community / OSS)** — SQL-first versioned migrations (`V1__...sql`), checksum validation, minimal learning curve, native Spring Boot integration.
2. **Liquibase (Community / OSS)** — ChangeLog-driven (XML/YAML/JSON/SQL) migrations, database-agnostic abstractions, built-in rollback tag support (often still manual for complex DDL).

## Recommended Decision

Use **Flyway** with SQL-first versioned migrations *(Proposed — awaiting human approval)*.

## Technical Justification

OrderMesh is standardized on **PostgreSQL** ([ADR-0004](0004-postgresql-versus-mongodb-versus-polyglot-persistence.md)) and intentionally uses PostgreSQL-specific capabilities such as `JSONB`, partial indexes, and `CHECK` constraints. SQL-first Flyway migrations make exact DDL transparent in code reviews (including AI-generated migrations), integrate cleanly with Spring Boot and Testcontainers, and avoid Liquibase's extra abstraction layer. Because OrderMesh favors forward-only expand-and-contract migrations in production-like systems, the absence of automated undo/down scripts in Flyway Community is an acceptable trade-off.

## Advantages

- Direct, reviewable PostgreSQL SQL with full support for `JSONB`, partial indexes, and composite foreign keys.
- Simple naming and checksum-based drift detection.
- Minimal setup and low learning curve with Spring Boot and CI.
- Clean fit for isolated per-service migration directories across future services.

## Disadvantages and Trade-offs

- Automated rollback/undo scripts require either manual compensating forward migrations (recommended) or paid Flyway editions.
- Tied directly to PostgreSQL SQL syntax (intentional trade-off given ADR-0004).

## Conditions Under Which the Decision Should Be Revisited

- Business requirements demand supporting multiple RDBMS vendors from a single migration set.
- Organizational governance requires Liquibase-native changelog policies or automated rollback workflows.
