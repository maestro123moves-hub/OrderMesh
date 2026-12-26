# ADR-0006: Orchestrated Saga Versus Choreography

- **Status:** Proposed (deferred until multi-service order workflow begins)
- **Date:** 2026-12-26

## Context

Placing an order spans multiple services with separate databases: `Order Service` creates the pending order, `Inventory Service` reserves stock, and `Payment Service` authorises a simulated payment. If payment fails or times out, reserved stock must be released and the order marked failed/cancelled. Distributed two-phase commit (2PC) is avoided.

## Problem Being Solved

How should multi-service order processing and compensating actions be coordinated so the workflow remains understandable, observable, and testable?

## Options Considered

1. **Orchestrated Saga** — `Order Service` acts as a central coordinator that persists Saga state and explicitly sends commands / handles replies with `Inventory Service` and `Payment Service`.
2. **Choreography-based Saga** — Services publish domain events and react to each other's events without a central coordinator.

## Recommended Decision

Use an **Orchestrated Saga** owned by `Order Service`.

## Technical Justification

Order processing is a well-defined, stateful business workflow with clear success and compensation branches. Centralizing orchestration in `Order Service` makes the entire flow readable in one place, simplifies timeout handling, avoids cyclic event dependencies between services, and provides clear auditability of Saga state.

## Advantages

- Explicit, centralized state machine; easy to reason about, debug, and test.
- Prevents `Inventory Service` and `Payment Service` from knowing about each other or the overall order workflow.
- Simpler handling of timeouts, retries, and compensating transactions.

## Disadvantages and Trade-offs

- `Order Service` becomes slightly more complex because it owns both order lifecycle and Saga coordination state.
- Risk of turning the orchestrator into a "god service" if domain logic leaks into it (it must only coordinate steps, not perform inventory/payment logic).

## Conditions Under Which the Decision Should Be Revisited

- Numerous loosely coupled downstream consumers need to react independently to order milestones (hybrid approach: orchestrated core order transaction, choreographed downstream side effects).
