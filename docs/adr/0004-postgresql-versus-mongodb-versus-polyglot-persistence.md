# ADR-0004: PostgreSQL Versus MongoDB Versus Polyglot Persistence

- **Status:** Accepted
- **Date:** 2026-12-26

## Context

OrderMesh stores products (including pricing and variable metadata), stock quantities, reservations, orders, order line items, and simulated payment records.

## Problem Being Solved

Which database engine(s) best match OrderMesh's data structure, consistency requirements, relationships, and access patterns without introducing unnecessary operational complexity?

## Options Considered

1. **PostgreSQL only (using `JSONB` for variable product attributes)**
2. **MongoDB only**
3. **Polyglot persistence (PostgreSQL for orders/inventory/payments + MongoDB for product documents)**

## Recommended Decision

Use **PostgreSQL** exclusively (with `JSONB` for genuinely variable product metadata). Defer MongoDB.

## Technical Justification

Database selection must follow consistency guarantees and access patterns—not the assumption that "data changes frequently." Inventory reservations, stock adjustments, order lifecycle transitions, and payment records require strong ACID transactions, relational integrity, and row-level concurrency control. MongoDB is unnecessary while Catalog remains inside `Inventory Service`, and PostgreSQL `JSONB` handles flexible product attributes inside the same ACID transaction as stock and pricing columns.

## Advantages

- Single, mature, open-source database engine to learn, secure, test, back up, and run in Docker Compose.
- Strong transactional guarantees for preventing overselling and implementing the Transactional Outbox.
- `JSONB` avoids rigid schema churn for variable product attributes without adding a second data store.

## Disadvantages and Trade-offs

- Deeply nested document querying and full-text search are less specialized than dedicated document or search engines.
- Horizontal write sharding is more involved than MongoDB's native sharding (not relevant at OrderMesh's target scale).

## Conditions Under Which the Decision Should Be Revisited

- Catalog is extracted into its own service with high-read, heterogeneous document access patterns.
- Query latency on variable product attributes or search workloads outgrows PostgreSQL indexing and `JSONB`.
