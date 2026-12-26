# ADR-0012: Optional Cloud Deployment Strategy

- **Status:** Deferred (local-first confirmed; cloud deployment optional and best-effort)
- **Date:** 2026-12-26

## Context

The primary delivery requirement for OrderMesh is a completely runnable local stack via Docker Compose. Optional free cloud hosting—such as Oracle Cloud Always Free (ARM instances) or free-tier hosted database/messaging services—may be explored later to showcase a live demo.

## Problem Being Solved

How should cloud deployment be positioned relative to architecture and resource decisions so the project never depends on paid services or unreliable free-tier capacity?

## Options Considered

1. **Local-first (Docker Compose) + optional best-effort cloud deployment**
2. **Cloud-native managed platform from Day 1** — Rely on hosted databases, brokers, and container platforms during development.
3. **Always-on paid cloud infrastructure** — Rejected to keep costs zero.

## Recommended Decision

Treat **local Docker Compose execution as the primary delivery target**. Keep **cloud deployment strictly optional and best-effort** (Oracle Cloud Always Free or free hosted alternatives evaluated later). Do not create cloud accounts or provision resources during architecture phase.

## Technical Justification

Free cloud tiers carry practical risks outside the developer's control: strict memory/CPU caps, regional ARM capacity shortages, idle instance reclamation policies, and evolving free-tier limits. Running multiple JVMs alongside PostgreSQL, RabbitMQ, and potentially Keycloak demands careful container memory limits and ARM64 image compatibility. Making cloud optional guarantees the project remains fully demonstrable locally regardless of provider changes.

## Advantages

- Zero mandatory cloud cost or vendor lock-in.
- Consistent, reproducible environment for any reviewer cloning the repository.
- Allows exploring ARM64 builds and tuned JVM container limits without blocking core development.

## Disadvantages and Trade-offs

- No guaranteed always-on public URL unless the developer later provisions and maintains a free-tier host.
- Free-tier VMs may require stripping optional containers (e.g., managed IdP instead of self-hosted Keycloak) to stay inside RAM budgets.

## Conditions Under Which the Decision Should Be Revisited

- Core services (`Inventory`, `Order`, `Payment`, `API Gateway`) run reliably via local Docker Compose and the developer decides to publish a live demo.
- Resource profiling shows exact RAM/CPU requirements per container under load.
