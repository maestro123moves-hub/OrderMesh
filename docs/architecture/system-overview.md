# OrderMesh — System Overview

## 1. Business Purpose

OrderMesh is an enterprise order processing and inventory management platform designed as a GitHub portfolio project for a senior Java backend engineer. It demonstrates production-oriented backend engineering, distributed systems patterns, relational data modeling, multi-tenant security, concurrency control, failure handling, and automated testing.

Payments are **simulated** only. No real payment processing, card collection, or financial transactions are performed.

## 2. Scope

The eventual platform supports:

- Product management (including pricing and flexible product metadata)
- Inventory management and stock adjustments
- Stock reservations and releases with overselling prevention
- Customer order creation, confirmation, cancellation, and history/tracking
- Simulated payment authorisation, rejection, and refund workflows (with controlled failure simulation in dev/test)
- Administrative operations
- Multi-tenant data isolation across organisations

**Out of scope for this document:** Detailed database schemas, API endpoint definitions, RabbitMQ exchange/queue topologies, event payload contracts, workflow sequence diagrams, software version pinning, installation guides, and deployment scripts.

## 3. Initial Implementation vs. Target Architecture

A core principle of OrderMesh is separating the **eventual target architecture** from the **initial implementation**. Nothing is built solely to satisfy a target diagram.

| Aspect | Initial Implementation (First Increment) | Eventual Target Architecture |
| :--- | :--- | :--- |
| **Deployable Services** | 1 service: `Inventory Service` | 4 services: `API Gateway`, `Inventory Service`, `Order Service`, `Payment Service` |
| **Product / Catalog Data** | Owned by `Inventory Service` | Owned by `Inventory Service` (until justified to split) |
| **API Gateway** | Deferred (clients talk directly to `Inventory Service`) | Introduced once multiple business services exist |
| **Message Broker** | Deferred until cross-service workflows begin | RabbitMQ for asynchronous messaging & Saga/Outbox flows |
| **Databases** | Single PostgreSQL instance with Inventory database | Logical database-per-service with isolated credentials |
| **Identity Provider** | Deferred / TBD during security implementation phase | OAuth2/OIDC provider issuing JWTs (Keycloak vs. managed IdP TBD) |
| **Notifications** | None | Out of scope initially; no empty Notification Service |
| **Local Runtime** | Local PostgreSQL + `Inventory Service` | Full stack runnable locally via Docker Compose |
| **Cloud Deployment** | None | Optional, best-effort (e.g., Oracle Cloud Always Free) |

## 4. Target Architecture Diagram

The diagram below shows the **eventual target state**. Only the **Inventory Service** and its **PostgreSQL** database are part of the initial increment.

```mermaid
flowchart LR
    Client["External Clients / Admin UI"]
    IdP["OAuth2 / OIDC Identity Provider (TBD)"]
    GW["API Gateway (Added with 2+ services)"]

    subgraph Services["OrderMesh Business Services"]
        INV["Inventory Service (Initial Increment)"]
        ORD["Order Service (Future Increment + Saga Orchestrator)"]
        PAY["Payment Service (Future Increment - Simulated)"]
    end

    subgraph Data["Data Stores (Logical DB-per-Service)"]
        INVDB[("Inventory DB (PostgreSQL)")]
        ORDDB[("Order DB (PostgreSQL)")]
        PAYDB[("Payment DB (PostgreSQL)")]
    end

    MQ["RabbitMQ (Future Increment)"]

    Client -- "Authenticate (JWT)" --> IdP
    Client -- "HTTPS + Bearer JWT" --> GW
    GW --> INV
    GW --> ORD
    GW --> PAY

    INV --> INVDB
    ORD --> ORDDB
    PAY --> PAYDB

    ORD <-->|"Async Commands / Events (Outbox)"| MQ
    INV <-->|"Async Commands / Events (Outbox)"| MQ
    PAY <-->|"Async Commands / Events (Outbox)"| MQ
```

## 5. Proposed Service Responsibilities

1. **Inventory Service** *(First to build)*
   - Owns products, product pricing, and variable product metadata.
   - Manages stock quantities, stock adjustments, reservations, and releases.
   - Prevents inventory overselling under concurrent access.
2. **Order Service** *(Future)*
   - Manages the customer order lifecycle (creation, confirmation, cancellation, history, tracking).
   - Coordinates multi-step order processing via an orchestrated Saga.
3. **Payment Service** *(Future)*
   - Simulates payment authorisation, rejection, and refunds.
   - Supports controlled failure simulation in development and testing environments.
4. **API Gateway** *(Future — introduced when multiple business services exist)*
   - Single external entry point for API traffic.
   - Routes requests to downstream business services.
   - Handles edge-level authentication enforcement and rate limiting.
   - Does **not** replace service-level authorization or tenant isolation.

## 6. Major Architectural Principles

- **Incremental delivery:** Complete and thoroughly test one working business flow before starting the next.
- **No speculative services:** Do not create a Catalog Service, Notification Service, or empty scaffolding to fill out a diagram.
- **Prefer simplicity and OSS:** Use free, open-source tooling; introduce infrastructure (brokers, gateways, caches) only when solving a concrete problem.
- **Defense in depth:** Every business service independently validates JWTs, enforces RBAC, and scopes data by `tenant_id`.
- **Reliability by design:** Use transactional outbox, idempotent message handling, and explicit failure/compensation paths once asynchronous workflows are introduced.
- **Local-first reproducibility:** The entire target stack must run locally via Docker Compose; cloud hosting is strictly optional.
- **Version neutrality at architecture phase:** Exact versions of Java, Spring Boot, Spring Cloud, Maven, PostgreSQL, RabbitMQ, Docker, identity providers, and any frontend tooling will be verified from official documentation, checked for compatibility, and pinned via Maven Wrapper during implementation.

## 7. Quality Priorities (In Order)

1. Working software
2. Correct business behaviour
3. Data consistency
4. Security
5. Testability
6. Maintainability
7. Demonstrable engineering depth
8. Free deployment feasibility
