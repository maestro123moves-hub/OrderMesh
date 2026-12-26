# ADR-0005: RabbitMQ Versus Apache Kafka

- **Status:** Proposed (deferred until a second business service is introduced)
- **Date:** 2026-12-26

## Context

Once `Order Service` and `Payment Service` are added alongside `Inventory Service`, services will need reliable asynchronous messaging for order processing, Saga commands/replies, and failure compensation.

## Problem Being Solved

Which open-source message broker best fits OrderMesh's workflow-oriented messaging needs, local Docker Compose footprint, and operational complexity?

## Options Considered

1. **RabbitMQ** — Traditional message broker with exchanges, routing keys, dead-letter queues (DLQs), and per-message acknowledgments.
2. **Apache Kafka** — Distributed append-only event streaming log built for high-throughput event retention and replay.
3. **Database-backed polling / HTTP only** — No dedicated broker.

## Recommended Decision

Use **RabbitMQ** when asynchronous cross-service communication is introduced. Do **not** deploy RabbitMQ during the initial single-service `Inventory Service` increment.

## Technical Justification

OrderMesh's core distributed workflows are **command/reply Saga steps and discrete business events**, not high-volume telemetry streaming or multi-day log replay. RabbitMQ provides flexible routing, straightforward retry/dead-letter handling, lower memory footprint than Kafka in local Docker Compose, and a simpler operational model for a single developer.

## Advantages

- Lower resource consumption and simpler local setup than Kafka.
- First-class support for competing consumers, dead-letter queues, and explicit acknowledgments.
- Strong fit for orchestrated Saga command/event messaging.

## Disadvantages and Trade-offs

- Not designed for long-term immutable event-log retention or arbitrary offset replay across many consumer groups.
- Requires careful application-level design for idempotency and outbox publishing (same as Kafka).

## Conditions Under Which the Decision Should Be Revisited

- Business requirements call for event sourcing, long-term replayable event logs, or high-throughput stream analytics.
- Multiple independent downstream consumers need to reprocess historical event streams on demand.
