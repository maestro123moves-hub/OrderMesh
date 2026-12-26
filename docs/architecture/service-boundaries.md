# OrderMesh — Service Boundaries

## 1. Boundary Philosophy

Service boundaries in OrderMesh follow **business ownership of state and invariants**, not database tables or technical layers. Each service is responsible for enforcing its own invariants, validating its own security/tenant context, and owning its own persistence.

Cross-service access happens strictly through public APIs or asynchronous messages—never via shared database tables or cross-service SQL joins.

## 2. Proposed Service Boundaries

| Service | Delivery Phase | Core Responsibilities | Owned Data | Explicitly Does NOT Own |
| :--- | :--- | :--- | :--- | :--- |
| **Inventory Service** | Initial (Increment 1) | Products, pricing, variable metadata, stock quantities, adjustments, reservations, releases, overselling prevention | Products, stock levels, stock movements/ledger, active reservations | Customer orders, payment outcomes, user identity credentials |
| **Order Service** | Future (Increment 2+) | Order creation, lifecycle transitions, order history/tracking, Saga orchestration across Inventory and Payment | Orders, order line items, order status history, Saga state | Live stock counts, product master definitions, payment details |
| **Payment Service** | Future (Increment 2+) | Simulated payment authorisation, rejection, refund recording, configurable failure injection (dev/test only) | Simulated payment records, authorisation/refund history, failure simulation flags | Order lifecycle rules, product pricing authority, real card/bank data |
| **API Gateway** | Future (Added once 2+ services exist) | External routing, edge authentication checks, rate limiting, CORS/header hygiene | Routing/rate-limit config only (no business data) | Business logic, domain persistence, sole tenant-isolation enforcement |

## 3. Why Catalog Is Merged Into Inventory Initially

Separating a Catalog Service from an Inventory Service early introduces real costs with little benefit for OrderMesh:

- **Tightly coupled reads and writes:** Product creation, pricing, SKU management, and initial stock setup form a single cohesive workflow.
- **Unnecessary distributed consistency:** Splitting them would force immediate cross-service synchronization for SKU existence, active status, and product pricing.
- **Extra operational burden:** Another JVM process, database, container, CI path, and test harness without demonstrating a distinct distributed-systems problem.
- **Portfolio focus:** Demonstrating inventory concurrency, transactional outbox, and Saga orchestration adds far more engineering signal than CRUD-splitting products from stock.

### Conditions Justifying Future Extraction of Catalog

Consider extracting a dedicated Catalog Service only if one or more of the following become true:

- Catalog read traffic scales orders of magnitude higher than inventory write/reservation traffic and needs independent scaling or a dedicated read store.
- Rich media, multi-language localization, taxonomy/search indexing, or content-authoring workflows create a distinct team or change cadence.
- Multiple external systems need to ingest or syndicate product catalog data independently of warehouse stock tracking.

## 4. Excluded Services (Initially)

- **Notification Service:** Excluded until a real user-facing notification channel and failure/retry workflow exist. Avoid creating empty placeholder services.
- **Standalone User / Auth Service:** Deferred to a dedicated OAuth2/OIDC identity provider rather than hand-rolling credential storage and token issuance.

## 5. Inter-Service Communication Principles

- **Synchronous communication (HTTP/REST):** Reserved for operations where the caller genuinely needs an immediate answer (e.g., querying product/stock availability before accepting an order request, or client-facing reads). Keep synchronous chains shallow to avoid cascading failures.
- **Asynchronous communication (RabbitMQ — future):** Preferred for multi-step state changes and cross-service workflows (e.g., reserving stock, authorising simulated payment, compensating/releasing stock on failure).
- **No shared runtime libraries for domain models:** Share only minimal, stable contract definitions if needed; avoid coupling service release cycles through bloated "common" modules.
- **Reliability invariants (for async flows):** Producers write events through a **Transactional Outbox**; consumers enforce **idempotent processing** so duplicate delivery never double-reserves stock or double-charges a simulated payment.
- **Snapshot data where appropriate:** When `Order Service` creates an order, it records a snapshot of ordered item details (e.g., SKU, unit price at order time) rather than relying on mutable live product records for historical order totals.

## 6. Service Extraction Triggers

Because OrderMesh starts with `Inventory Service` and progressively introduces `Order Service`, `Payment Service`, and `API Gateway`, each new service should only be created when:

1. The previous service has a working, tested end-to-end business flow.
2. The new boundary represents an independent lifecycle and consistency model (orders vs. inventory; simulated payments vs. orders).
3. Local Docker Compose resource requirements remain reasonable on a single developer machine.
