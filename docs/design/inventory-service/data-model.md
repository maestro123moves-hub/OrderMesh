# Inventory Service — Relational Data Model (PostgreSQL)

> **Status:** Proposed — awaiting human review.
> Related docs: [README.md](README.md) | [domain-model.md](domain-model.md) | [reservation-lifecycle.md](reservation-lifecycle.md) | [concurrency-and-transactions.md](concurrency-and-transactions.md) | [api-contracts.md](api-contracts.md)
>
> *All SQL blocks below are **illustrative design examples only**. No executable migration files are created here, and no schema migration tool or PostgreSQL version is finalized in this task.*

## 1. Persistence Design Summary

`Inventory Service` owns one logical PostgreSQL database (`inventory`) with isolated, least-privilege application credentials (per [ADR-0003](../../adr/0003-database-per-service.md) and [ADR-0004](../../adr/0004-postgresql-versus-mongodb-versus-polyglot-persistence.md)).

Proposed tables (**6 total**):

1. `products` — product master data, pricing, status, and variable `JSONB` attributes.
2. `inventory_balances` — current stock counts (separated from `products` so stock row locks do not block metadata reads/edits).
3. `inventory_movements` — append-only stock movement ledger (replaces a separate `stock_adjustments` table).
4. `reservations` — multi-item reservation headers, status, and expiry timestamps.
5. `reservation_items` — per-product quantities inside each reservation.
6. `idempotency_records` — replay-safety persistence for mutating operations.

All timestamps use `TIMESTAMPTZ` stored in UTC. `tenant_id` uses `VARCHAR(64)` (**Proposed assumption — awaiting review**, not a finalized requirement) rather than forcing `UUID`, so the future OAuth2/OIDC Identity Provider (ADR-0010) can emit UUIDs, opaque IDs, or organization slugs without unsafe conversions or premature schema coupling. Once the IdP claim format is finalized in Phase 5, column length and validation rules must be re-verified to prevent truncation.

## 2. Entity-Relationship Diagram

```mermaid
erDiagram
    PRODUCTS ||--o| INVENTORY_BALANCES : "has balance"
    PRODUCTS ||--o{ INVENTORY_MOVEMENTS : "has movements"
    RESERVATIONS ||--|{ RESERVATION_ITEMS : "contains"
    PRODUCTS ||--o{ RESERVATION_ITEMS : "reserved by"

    PRODUCTS {
        uuid id PK
        varchar tenant_id
        varchar sku
        varchar name
        numeric unit_price
        char currency
        jsonb attributes
        varchar status
        bigint version
    }

    INVENTORY_BALANCES {
        uuid id PK
        varchar tenant_id
        uuid product_id FK
        bigint on_hand_quantity
        bigint reserved_quantity
    }

    INVENTORY_MOVEMENTS {
        uuid id PK
        varchar tenant_id
        uuid product_id FK
        varchar movement_type
        bigint on_hand_delta
        bigint reserved_delta
        bigint on_hand_after
        bigint reserved_after
        varchar reason
        varchar reference_type
        varchar reference_id
    }

    RESERVATIONS {
        uuid id PK
        varchar tenant_id
        varchar reference_id
        varchar status
        timestamptz expires_at
        timestamptz terminal_at
    }

    RESERVATION_ITEMS {
        uuid id PK
        varchar tenant_id
        uuid reservation_id FK
        uuid product_id FK
        bigint quantity
    }

    IDEMPOTENCY_RECORDS {
        uuid id PK
        varchar tenant_id
        varchar operation
        varchar idempotency_key
        char request_hash
        int response_status
        jsonb response_body
        timestamptz expires_at
    }
```

## 3. Logical Table Definitions

### 3.1 `products`

Stores tenant-owned product definitions, pricing, lifecycle status, and variable attributes (`JSONB`).

| Column | Type | Nullable | Notes |
| :--- | :--- | :---: | :--- |
| `id` | `UUID` | No | Primary key (application-generated or DB UUID) |
| `tenant_id` | `VARCHAR(64)` | No | Immutable owning tenant from trusted JWT claim |
| `sku` | `VARCHAR(64)` | No | Normalized SKU, unique per tenant |
| `name` | `VARCHAR(255)` | No | Required display name |
| `description` | `TEXT` | Yes | Optional product description |
| `unit_price` | `NUMERIC(19, 4)` | No | Non-negative fixed-precision unit price |
| `currency` | `CHAR(3)` | No | Uppercase ISO 4217 code (e.g., `USD`, `INR`, `EUR`) |
| `attributes` | `JSONB` | No | Flexible metadata; defaults to `{}` |
| `status` | `VARCHAR(16)` | No | `ACTIVE`, `INACTIVE`, or `ARCHIVED` |
| `version` | `BIGINT` | No | Optimistic lock counter for metadata edits (starts at `0`) |
| `created_at` | `TIMESTAMPTZ` | No | UTC creation timestamp |
| `updated_at` | `TIMESTAMPTZ` | No | UTC last modification timestamp |

- **Constraints:** `PRIMARY KEY (id)`, `UNIQUE (tenant_id, id)` *(enables tenant-safe composite FKs)*, `UNIQUE (tenant_id, sku)`, `CHECK (unit_price >= 0)`, `CHECK (currency ~ '^[A-Z]{3}$')`, `CHECK (status IN ('ACTIVE', 'INACTIVE', 'ARCHIVED'))`, `CHECK (btrim(sku) <> '' AND btrim(name) <> '')`.
- **Indexes:** B-tree `(tenant_id, status, created_at DESC)` for tenant-scoped listing/filtering; optional GIN index on `attributes` only once real attribute-filtering queries justify its write overhead.

### 3.2 `inventory_balances`

Stores live stock quantities separately from `products` so stock row locks never contend with product metadata updates.

| Column | Type | Nullable | Notes |
| :--- | :--- | :---: | :--- |
| `id` | `UUID` | No | Primary key |
| `tenant_id` | `VARCHAR(64)` | No | Owning tenant |
| `product_id` | `UUID` | No | References same-tenant `products` row |
| `on_hand_quantity` | `BIGINT` | No | Physical stock (`>= 0`) |
| `reserved_quantity` | `BIGINT` | No | Held by `ACTIVE` reservations (`0 <= reserved <= on_hand`) |
| `created_at` | `TIMESTAMPTZ` | No | UTC creation timestamp |
| `updated_at` | `TIMESTAMPTZ` | No | UTC last balance change timestamp |

- **Constraints:** `PRIMARY KEY (id)`, `UNIQUE (tenant_id, product_id)`, `FOREIGN KEY (tenant_id, product_id) REFERENCES products(tenant_id, id)`, `CHECK (on_hand_quantity >= 0)`, `CHECK (reserved_quantity >= 0)`, `CHECK (reserved_quantity <= on_hand_quantity)`.
- **Note on `available_quantity`:** Derived as `on_hand_quantity - reserved_quantity` in queries/responses so it can never drift out of sync with stored columns.
- **Indexes:** Backed by `UNIQUE (tenant_id, product_id)` (primary lookup & lock target).

### 3.3 `inventory_movements`

Immutable, append-only ledger recording every balance mutation. **No separate `stock_adjustments` table is proposed** because a single ledger captures initial stock, manual adjustments, and reservation lifecycle events with one consistent audit trail.

| Column | Type | Nullable | Notes |
| :--- | :--- | :---: | :--- |
| `id` | `UUID` | No | Primary key |
| `tenant_id` | `VARCHAR(64)` | No | Owning tenant |
| `product_id` | `UUID` | No | References same-tenant `products` row |
| `movement_type` | `VARCHAR(32)` | No | `INITIAL_STOCK`, `ADJUSTMENT_INCREASE`, `ADJUSTMENT_DECREASE`, `RESERVATION_CREATED`, `RESERVATION_RELEASED`, `RESERVATION_COMMITTED`, `RESERVATION_EXPIRED` |
| `on_hand_delta` | `BIGINT` | No | Signed change to `on_hand_quantity` |
| `reserved_delta` | `BIGINT` | No | Signed change to `reserved_quantity` |
| `on_hand_after` | `BIGINT` | No | Resulting `on_hand_quantity` snapshot (`>= 0`) |
| `reserved_after` | `BIGINT` | No | Resulting `reserved_quantity` snapshot (`>= 0`) |
| `reason` | `VARCHAR(64)` | Yes | Controlled reason code (required for adjustments) |
| `note` | `VARCHAR(500)` | Yes | Optional operator note |
| `reference_type` | `VARCHAR(32)` | Yes | e.g., `RESERVATION`, `EXTERNAL_REF` |
| `reference_id` | `VARCHAR(128)` | Yes | Reservation UUID or caller external reference |
| `actor_subject` | `VARCHAR(128)` | No | Authenticated subject (`sub` claim) or `SYSTEM_EXPIRY` |
| `correlation_id` | `VARCHAR(64)` | Yes | Request correlation ID for traceability |
| `created_at` | `TIMESTAMPTZ` | No | UTC immutable event timestamp |

- **Constraints:** `PRIMARY KEY (id)`, `FOREIGN KEY (tenant_id, product_id) REFERENCES products(tenant_id, id)`, `CHECK (on_hand_after >= 0 AND reserved_after >= 0 AND reserved_after <= on_hand_after)`, `CHECK (movement_type IN (...))`, `CHECK (on_hand_delta <> 0 OR reserved_delta <> 0 OR movement_type = 'INITIAL_STOCK')`.
- **Indexes:** B-tree `(tenant_id, product_id, created_at DESC)` for movement history queries; B-tree `(tenant_id, reference_type, reference_id)` for reservation traceability.
- **Transactional consistency:** Application code always updates `inventory_balances` and inserts the corresponding `inventory_movements` row inside the **same** PostgreSQL transaction (no separate out-of-band writer). Periodically, ledger totals can be reconciled against `inventory_balances` in verification tests.

### 3.4 `reservations`

Header record representing a multi-item stock hold. Canonical state definitions live in [reservation-lifecycle.md](reservation-lifecycle.md).

| Column | Type | Nullable | Notes |
| :--- | :--- | :---: | :--- |
| `id` | `UUID` | No | Primary key |
| `tenant_id` | `VARCHAR(64)` | No | Owning tenant |
| `reference_id` | `VARCHAR(128)` | Yes | Optional external reference (e.g., future `order_id`) |
| `status` | `VARCHAR(16)` | No | `ACTIVE`, `COMMITTED`, `RELEASED`, or `EXPIRED` |
| `expires_at` | `TIMESTAMPTZ` | No | UTC expiration deadline (must be `> created_at`) |
| `created_by` | `VARCHAR(128)` | No | Authenticated actor subject (`sub` claim) |
| `created_at` | `TIMESTAMPTZ` | No | UTC creation timestamp |
| `updated_at` | `TIMESTAMPTZ` | No | UTC last status change timestamp |
| `terminal_at` | `TIMESTAMPTZ` | Yes | Set when transitioning to `COMMITTED`, `RELEASED`, or `EXPIRED` |

- **Constraints:** `PRIMARY KEY (id)`, `UNIQUE (tenant_id, id)` *(composite FK target)*, `CHECK (status IN ('ACTIVE', 'COMMITTED', 'RELEASED', 'EXPIRED'))`, `CHECK (expires_at > created_at)`, `CHECK ((status = 'ACTIVE' AND terminal_at IS NULL) OR (status <> 'ACTIVE' AND terminal_at IS NOT NULL))`.
- **Indexes:**
  - **Partial index** `(expires_at, id) WHERE status = 'ACTIVE'` — powers fast scheduled expiration sweeps without scanning historical terminal reservations.
  - B-tree `(tenant_id, reference_id)` where `reference_id IS NOT NULL` — lookup by future order ID.
  - B-tree `(tenant_id, status, created_at DESC)` — tenant-scoped administrative queries.

### 3.5 `reservation_items`

Line items linking a reservation to one or more same-tenant products.

| Column | Type | Nullable | Notes |
| :--- | :--- | :---: | :--- |
| `id` | `UUID` | No | Primary key |
| `tenant_id` | `VARCHAR(64)` | No | Owning tenant (redundant for composite FK integrity) |
| `reservation_id` | `UUID` | No | Parent reservation |
| `product_id` | `UUID` | No | Reserved product |
| `quantity` | `BIGINT` | No | Positive integer units reserved |
| `created_at` | `TIMESTAMPTZ` | No | UTC creation timestamp |

- **Constraints:** `PRIMARY KEY (id)`, `UNIQUE (tenant_id, reservation_id, product_id)` *(prevents duplicate product lines)*, `FOREIGN KEY (tenant_id, reservation_id) REFERENCES reservations(tenant_id, id)`, `FOREIGN KEY (tenant_id, product_id) REFERENCES products(tenant_id, id)`, `CHECK (quantity > 0)`.
- **Indexes:** Backed by `UNIQUE (tenant_id, reservation_id, product_id)` plus B-tree `(tenant_id, product_id)` for checking active reservations prior to archiving a product.

### 3.6 `idempotency_records`

Persistence backing for replay-safe mutations. Canonical HTTP semantics live in [api-contracts.md](api-contracts.md#6-idempotency-http-contract); advisory-lock serialization, transactional atomicity, and duplicate-race handling live in [concurrency-and-transactions.md](concurrency-and-transactions.md#5-idempotency--transactional-guarantees).

| Column | Type | Nullable | Notes |
| :--- | :--- | :---: | :--- |
| `id` | `UUID` | No | Primary key |
| `tenant_id` | `VARCHAR(64)` | No | Scopes keys strictly per tenant |
| `operation` | `VARCHAR(48)` | No | Logical operation name (e.g., `CREATE_RESERVATION`, `RELEASE_RESERVATION`, `COMMIT_RESERVATION`) |
| `idempotency_key` | `VARCHAR(128)` | No | Caller-supplied key |
| `request_hash` | `CHAR(64)` | No | Hex SHA-256 fingerprint of canonicalized request payload + path target ID |
| `response_status` | `INTEGER` | No | HTTP status code recorded for replay |
| `response_body` | `JSONB` | No | Serialized response payload returned on replay |
| `resource_id` | `UUID` | Yes | Optional created/affected resource ID for traceability |
| `expires_at` | `TIMESTAMPTZ` | No | Retention deadline for cleanup |
| `created_at` | `TIMESTAMPTZ` | No | UTC creation timestamp |

- **Constraints:** `PRIMARY KEY (id)`, `UNIQUE (tenant_id, operation, idempotency_key)`, `CHECK (btrim(idempotency_key) <> '')`, `CHECK (expires_at > created_at)`.
- **Indexes:** `UNIQUE (tenant_id, operation, idempotency_key)` for fast lookup; B-tree `(expires_at)` for periodic cleanup of expired idempotency rows.
- **All response columns stay `NOT NULL`:** Because [concurrency-and-transactions.md](concurrency-and-transactions.md#5-idempotency--transactional-guarantees) recommends transaction-scoped PostgreSQL advisory locks (`pg_advisory_xact_lock`) over placeholder claim rows, `idempotency_records` rows are only inserted as complete committed responses alongside the business mutation.
- **Retention & data minimization:** Store only the minimal replay response body needed to return an identical API result—never bearer tokens, credentials, secrets, or sensitive personal data. Expired records are purged periodically by a lightweight bounded cleanup job (configurable initial TTL, e.g., 24h proposed — not a finalized business requirement).

## 4. Multi-Tenancy & Row-Level Security (RLS) Evaluation

### Structural Cross-Tenant Prevention (Proposed)
By including `tenant_id` on every table and declaring `UNIQUE (tenant_id, id)` on parent tables (`products`, `reservations`), child tables (`inventory_balances`, `inventory_movements`, `reservation_items`) use **composite foreign keys** referencing `(tenant_id, id)`. This makes it **structurally impossible**—even in the presence of an application bug—to create a reservation item pointing to another tenant's product or balance.

### PostgreSQL Row-Level Security (RLS)
- **Not yet approved** (per [ADR-0009](../../adr/0009-multi-tenant-data-isolation.md), deferred to Phase 5 evaluation).
- **Upside:** Adds a database-enforced safety net if a developer ever writes a query forgetting `WHERE tenant_id = ?`.
- **Trade-offs & operational costs:** Requires setting session variables (`SET LOCAL app.tenant_id = ...`) on every pooled connection/transaction, complicates system-wide background jobs (like cross-tenant reservation expiry sweeps, which require a separate bypass policy/role), and increases migration/testing complexity.
- **Recommendation:** Rely on **mandatory `tenant_id` repository predicates + composite foreign keys + negative cross-tenant integration tests** for Phases 2–4, then re-evaluate RLS during Phase 5 security hardening.

## 5. Illustrative SQL Constraint Highlights

```sql
-- Illustrative design snippet ONLY (not an executable migration)
CREATE TABLE inventory_balances (
    id                UUID        PRIMARY KEY,
    tenant_id         VARCHAR(64) NOT NULL,
    product_id        UUID        NOT NULL,
    on_hand_quantity  BIGINT      NOT NULL,
    reserved_quantity BIGINT      NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL,
    updated_at        TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_inventory_balances_tenant_product UNIQUE (tenant_id, product_id),
    CONSTRAINT fk_inventory_balances_product
        FOREIGN KEY (tenant_id, product_id) REFERENCES products (tenant_id, id),
    CONSTRAINT ck_inventory_on_hand_non_negative   CHECK (on_hand_quantity >= 0),
    CONSTRAINT ck_inventory_reserved_non_negative  CHECK (reserved_quantity >= 0),
    CONSTRAINT ck_inventory_reserved_lte_on_hand   CHECK (reserved_quantity <= on_hand_quantity)
);
```

*Note:* Cross-row invariants (such as "every balance mutation emits a movement row" or "only `ACTIVE` products can be newly reserved") cannot be expressed purely with table `CHECK` constraints and are enforced inside transactional application logic (see [concurrency-and-transactions.md](concurrency-and-transactions.md)).
