# OrderMesh — Data Architecture & Multi-Tenancy

## 1. Database Technology Evaluation

Database selection must follow data structure, consistency guarantees, relationships, and access patterns—never popularity or vague assumptions that "data changes frequently."

### PostgreSQL
- **Strengths for OrderMesh:** Strong ACID transactions, row-level locking and constraints for preventing inventory overselling, clear relational modeling for orders/line items/reservations/payments, mature Spring Boot/JPA support, built-in `JSONB` with indexing for flexible attributes, and strong reporting/querying capabilities.
- **Limitations:** Horizontal sharding is more complex than single-node operation (not required at OrderMesh's scale); requires deliberate indexing and migration discipline.

### MongoDB
- **Strengths:** Natural fit for deeply nested, heterogeneous documents with independent access patterns and flexible schemas.
- **Limitations for OrderMesh:** Inventory reservation, order state transitions, and payment records are inherently relational and strongly transactional. Introducing MongoDB alongside PostgreSQL adds another container, backup/test setup, JVM driver, and memory footprint—plus cross-store consistency complexity—for no clear win in the initial platform.

### PostgreSQL `JSONB` as an Alternative
- For variable product attributes (e.g., dimensions, color, technical specs, custom metadata), PostgreSQL `JSONB` provides schema flexibility inside the same ACID transaction as core product and stock columns, without introducing a second database engine.

### Recommendation
- **Initial implementation & core target state:** Use **PostgreSQL** as the sole database engine across Inventory, Order, and Payment services. Use `JSONB` where variable product metadata is genuinely needed.
- **Polyglot persistence:** Deferred. Only revisit MongoDB (or a dedicated search engine) if real document-oriented or full-text search requirements outgrow PostgreSQL `JSONB` and indexing.

## 2. Database Ownership Evolution

| Stage | Topology | Credentials & Isolation |
| :--- | :--- | :--- |
| **Initial Increment** (`Inventory Service` only) | Single PostgreSQL instance with one `inventory` database | Least-privilege application user (separate from admin/migration user where practical) |
| **Target Microservices** (`Inventory`, `Order`, `Payment`) | **Logical database-per-service** (separate databases inside one PostgreSQL server container in local Docker Compose; optionally separate instances in production) | Distinct database name, username, and password per service; no service may connect to another service's database |

Running separate logical databases on a single PostgreSQL server locally keeps memory usage manageable while strictly enforcing code- and credential-level database-per-service isolation.

## 3. Data Consistency Considerations

- **Within a service:** Rely on local ACID PostgreSQL transactions for invariants (e.g., stock decrement + reservation record creation + outbox record insertion in one atomic transaction).
- **Across services (future):** Do not use distributed two-phase commit (2PC). Combine an **orchestrated Saga** (owned by `Order Service`), a **Transactional Outbox**, and **idempotent consumers** for eventual consistency with explicit compensating actions (e.g., releasing reserved stock if simulated payment is rejected).
- **Concurrency:** `Inventory Service` must enforce non-overselling invariants at the database transaction level (evaluated in [ADR-0008](../adr/0008-inventory-concurrency-and-stock-reservation.md)).

*Note: Detailed table designs, column lists, constraints, and migrations are intentionally deferred to a later design phase.*

## 4. Multi-Tenant Data Isolation Strategy

OrderMesh targets a **shared-database, shared-schema** multi-tenant model using a `tenant_id` discriminator.

### Why Shared-Database, Shared-Schema?
- **Database-per-tenant** creates excessive migration, connection-pool, and local Docker overhead for an open-source portfolio project.
- **Schema-per-tenant** complicates migrations and Hibernate/JPA routing while offering marginal benefit unless strict regulatory separation is needed.
- **Shared-database, shared-schema** keeps migrations, indexing, and automated testing straightforward—while placing a strict engineering burden on application-level and database-level enforcement so no cross-tenant leak can occur.

### Required Enforcement Layers (Defense in Depth)

1. **Trusted tenant identity:** Derive `tenant_id` exclusively from a verified, authenticated JWT claim issued by the OAuth2/OIDC provider—never trust a client-supplied header, query parameter, or request body field to override tenant scope.
2. **Service-level enforcement (not gateway-only):** The API Gateway is not a sufficient boundary. Every business service independently validates the JWT, extracts `tenant_id`, and enforces tenant scoping in its own domain/application layer.
3. **Tenant-aware data access:** Every tenant-owned business record carries `tenant_id`. All reads, updates, and deletes must be scoped by `tenant_id` (and uniqueness constraints should be scoped appropriately per tenant where business rules require it).
4. **Role-based access control (RBAC) & ownership:** Combine tenant checks with explicit role/permission checks and resource ownership verification before acting on any record.
5. **Cross-tenant access prevention:** Automated integration tests must explicitly verify that Tenant A cannot read, reserve, update, cancel, or infer the existence of Tenant B's resources.
6. **Optional hardening:** PostgreSQL Row-Level Security (RLS) can be evaluated during implementation as an extra safety net behind application-level scoping.
7. **Secure error handling:** Return consistent, non-leaking error responses (e.g., avoid disclosing whether a foreign-tenant identifier exists, and never expose stack traces or SQL details).
8. **Audit logging:** Record security-relevant actions (tenant ID, actor subject, action, resource ID, outcome, timestamp, correlation ID) without logging secrets, tokens, or sensitive payloads.

## 5. Security Standards Alignment

Security design and verification will reference the latest stable OWASP standards verified at the time of writing:

- **OWASP Top 10:2025** (official release at [owasp.org](https://owasp.org/Top10/)): particularly relevant categories for OrderMesh include:
  - **A01:2025 – Broken Access Control** (now incorporates SSRF) — critical for multi-tenant isolation, RBAC, and resource ownership.
  - **A02:2025 – Security Misconfiguration** — secure defaults, Docker/Spring hardening, disabling dev failure-simulation flags outside dev/test.
  - **A03:2025 – Software Supply Chain Failures** — pinned dependencies, verified official versions, vulnerability scanning.
  - **A04:2025 – Cryptographic Failures** — TLS in transit, secret handling, no hardcoded credentials.
  - **A05:2025 – Injection** — parameterized queries and strict input validation.
  - **A06:2025 – Insecure Design** — threat-model-aware Saga compensation, overselling protection, tenant boundary enforcement.
  - **A07:2025 – Authentication Failures** — standards-based OAuth2/OIDC JWT validation rather than custom auth.
  - **A08:2025 – Software or Data Integrity Failures** — idempotent message validation and trusted event boundaries.
  - **A09:2025 – Security Logging & Alerting Failures** — structured audit logging with correlation IDs.
  - **A10:2025 – Mishandling of Exceptional Conditions** — deterministic error handling, safe fallbacks, and clean Saga failure recovery.
- **OWASP ASVS v5.0.0** (released May 30, 2025, official project at [asvs.owasp.org](https://asvs.owasp.org/)): used as a structured verification checklist during security implementation and review.

*OrderMesh uses these standards to guide engineering rigor; it does **not** claim official OWASP certification or guaranteed complete security.*

## 6. Identity Provider Selection (Deferred)

Authentication will follow standard **OAuth2 / OIDC** with stateless JWT validation at each service. The choice of identity provider (e.g., self-hosted Keycloak vs. a managed free-tier OIDC provider) is intentionally **deferred** to the security implementation phase so it can be evaluated against memory footprint, ARM compatibility, and local Docker Compose ergonomics.
