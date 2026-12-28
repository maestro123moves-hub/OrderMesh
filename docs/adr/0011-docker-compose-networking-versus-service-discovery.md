# ADR-0011: Docker Compose Networking Versus Service Discovery Infrastructure

- **Status:** Accepted
- **Date:** 2026-12-26

## Context

In the eventual target architecture, OrderMesh runs up to four Spring Boot services plus PostgreSQL, RabbitMQ, and (optionally) an identity provider inside Docker Compose on a single machine.

## Problem Being Solved

Should OrderMesh introduce dedicated service discovery infrastructure (such as Netflix Eureka or HashiCorp Consul) for inter-service routing?

## Options Considered

1. **Docker Compose built-in DNS networking** — Services address each other via stable service names and environment-configured base URLs.
2. **Dedicated service registry (e.g., Eureka / Consul)** — Extra runtime container(s) plus client registration/heartbeat libraries inside every service.
3. **Kubernetes** — Full orchestration, service discovery, and autoscaling.

## Recommended Decision

Use **Docker Compose built-in DNS networking** (with externalized environment configuration). Do **not** add Eureka, Consul, or Kubernetes.

## Technical Justification

Docker Compose already provides reliable DNS-based service discovery inside a shared bridge network. Adding Eureka or Consul introduces extra JVM/agent memory, startup ordering fragility, heartbeat lag, and Spring Cloud dependency overhead without solving a real problem for a 4-service stack. Kubernetes is equally disproportionate for local-first portfolio execution.

## Advantages

- Zero additional service-discovery containers or RAM overhead.
- Simpler startup order, fewer failure modes, and cleaner configuration.
- Easy to migrate to Kubernetes DNS or cloud-managed service discovery later without changing application code.

## Disadvantages and Trade-offs

- Does not provide dynamic client-side load balancing across arbitrary ephemeral instances (acceptable when running single replicas locally).
- Service endpoint configuration relies on disciplined environment variable management.

## Conditions Under Which the Decision Should Be Revisited

- OrderMesh is deployed onto a multi-node cluster with dynamically scaled, ephemeral instances where platform DNS does not suffice.
- A specific future requirement calls for demonstrating Kubernetes deployment manifests.
