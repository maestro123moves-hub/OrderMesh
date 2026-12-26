# ADR-0007: Transactional Outbox and Idempotent Message Processing

- **Status:** Proposed (deferred until asynchronous messaging begins)
- **Date:** 2026-12-26

## Context

In a distributed system using PostgreSQL and RabbitMQ, updating a service's database and publishing a message to the broker are two separate network operations. If one succeeds and the other fails (dual-write problem), data becomes silently inconsistent. Additionally, message brokers provide **at-least-once** delivery, meaning duplicate messages can arrive.

## Problem Being Solved

How do we guarantee reliable event/command publishing alongside database commits and prevent duplicate message handling from corrupting inventory, orders, or payments?

## Options Considered

1. **Direct dual-write** — Commit to DB, then immediately publish to RabbitMQ in application code.
2. **Transactional Outbox + Idempotent Consumers** — Write outbound messages into an outbox table in the **same PostgreSQL transaction** as domain changes; a relay/publisher forwards unpublished rows to RabbitMQ. Consumers track processed message IDs/keys and ignore duplicates.
3. **Change Data Capture (CDC) via Debezium + Kafka Connect** — Tail database WAL logs to emit events.

## Recommended Decision

Use the **Transactional Outbox pattern** (with a lightweight polling relay) combined with **Idempotent Message Processing**.

## Technical Justification

Direct dual-writes fail under crashes and network blips—unacceptable for stock reservations and payment workflows. CDC (e.g., Debezium) adds significant operational infrastructure overhead unsuitable for a lightweight local Docker Compose portfolio stack. A polling outbox relay inside PostgreSQL solves the dual-write problem cleanly with zero extra middleware, and idempotent consumers safely handle at-least-once delivery.

## Advantages

- Eliminates lost events when a service crashes between DB commit and broker publish.
- Prevents double stock reservations or duplicate payment authorisations on redelivery.
- Requires no additional infrastructure beyond PostgreSQL and RabbitMQ.

## Disadvantages and Trade-offs

- Introduces slight publishing latency (bounded by polling interval).
- Outbox and processed-message tables require cleanup/retention strategies to avoid unbounded growth.
- Adds schema and application complexity to producers and consumers.

## Conditions Under Which the Decision Should Be Revisited

- Very low publishing latency or high write throughput creates polling pressure on PostgreSQL (at which point CDC or `LISTEN/NOTIFY` may be evaluated).
