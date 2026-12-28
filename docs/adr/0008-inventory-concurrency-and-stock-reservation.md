# ADR-0008: Inventory Concurrency and Stock Reservation Strategy

- **Status:** Accepted
- **Date:** 2026-12-26

## Context

`Inventory Service` is the system of record for stock levels. Under concurrent order requests for the same SKU, two requests could read the same available quantity, both assume sufficient stock exists, and oversell the product.

## Problem Being Solved

How should `Inventory Service` guarantee that available stock never goes negative and reservations remain consistent under high concurrency?

## Options Considered

1. **In-memory locking (`synchronized` / JVM locks)** — Fails across multiple service instances and restarts.
2. **Optimistic locking (version column)** — Detects concurrent updates at commit time and forces retry on conflict.
3. **Pessimistic row-level locking (`SELECT ... FOR UPDATE`)** — Locks the target inventory row for the duration of the short reservation transaction.
4. **Atomic conditional SQL update** — Update stock with a predicate verifying sufficient quantity (e.g., `available >= requested`) and check affected row count.
5. **Distributed locking (e.g., Redis Redlock)** — Adds an extra external dependency.

## Recommended Decision

Use **database-level concurrency control inside a short PostgreSQL transaction**: **atomic conditional update** or **pessimistic row-level locking** for reservation writes, backed by non-negative database constraints. Optimistic locking remains acceptable for low-contention product metadata edits.

*(Exact SQL strategy and reservation expiration mechanics will be finalized during the `Inventory Service` detailed design phase.)*

## Technical Justification

In-memory locks break horizontally. Redis distributed locks add unnecessary infrastructure and failure modes when PostgreSQL already provides ACID row-level guarantees. On hot SKUs, optimistic locking causes excessive retry storms, whereas atomic conditional updates or short pessimistic locks serialize updates cleanly at the source of truth with minimal latency.

## Advantages

- Strong overselling prevention guaranteed even across multiple `Inventory Service` replicas.
- Zero external locking infrastructure required.
- Easy to verify deterministically using multi-threaded integration tests against real PostgreSQL.

## Disadvantages and Trade-offs

- Holding locks for too long degrades throughput (transactions must remain short and never perform outbound HTTP or broker calls while holding a row lock).
- Reservation holds require an expiration/release strategy so abandoned pending orders do not lock stock indefinitely.

## Conditions Under Which the Decision Should Be Revisited

- Extreme flash-sale contention on single SKUs causes database row-lock bottlenecks that require partitioning, queueing, or specialized reservation buffers.
