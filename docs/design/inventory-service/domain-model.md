# Inventory Service — Domain Model & Business Invariants

> **Status:** Proposed — awaiting human review.
> Related docs: [README.md](README.md) | [data-model.md](data-model.md) | [reservation-lifecycle.md](reservation-lifecycle.md) | [api-contracts.md](api-contracts.md)

## 1. Domain Concepts & Persistence Evaluation

Not every domain concept warrants a separate database table. Below is the evaluation for each core concept in `Inventory Service`.

| Domain Concept | Role | Representation Decision | Trade-off Summary |
| :--- | :--- | :--- | :--- |
| **Product** | Aggregate root representing a sellable item, its pricing, status, and variable attributes | Persisted entity (`products`) | Clean identity, tenant-scoped SKU uniqueness, independent lifecycle & metadata edits |
| **Inventory Balance** | Current quantitative stock state for a single product | Persisted entity (`inventory_balances`) | Separates high-contention lock target (stock counts) from low-contention product metadata edits |
| **Stock Adjustment** | Command/operation increasing or decreasing on-hand stock with a reason and actor | **Domain command + movement ledger entry** (no separate `stock_adjustments` table) | Eliminates redundant dual records; one append-only ledger covers adjustments *and* reservations with a unified audit trail. Trade-off: adjustment-specific queries filter by `movement_type`. |
| **Inventory Movement** | Immutable record of any event changing `on_hand_quantity` or `reserved_quantity` | Persisted append-only ledger (`inventory_movements`) | Guarantees complete auditability and reconciliation between historical events and live balance |
| **Reservation** | Time-bounded hold over one or more products (optionally linked to an external reference such as a future order ID) | Aggregate root (`reservations`) | Owns reservation status (`ACTIVE`, `COMMITTED`, `RELEASED`, `EXPIRED`) and `expires_at` |
| **Reservation Item** | Quantity of a specific product held within a reservation | Child entity (`reservation_items`) | Enables multi-product all-or-nothing reservations matching real customer orders |

### Conceptual Domain Diagram

```mermaid
classDiagram
    class Product {
        +UUID id
        +String tenantId
        +String sku
        +String name
        +String description
        +Money price
        +Map attributes
        +ProductStatus status
        +Long version
    }

    class InventoryBalance {
        +UUID id
        +String tenantId
        +UUID productId
        +Long onHandQuantity
        +Long reservedQuantity
        +availableQuantity() Long
    }

    class InventoryMovement {
        +UUID id
        +String tenantId
        +UUID productId
        +MovementType type
        +Long onHandDelta
        +Long reservedDelta
        +Long onHandAfter
        +Long reservedAfter
        +String reason
        +String referenceType
        +String referenceId
        +String actorSubject
        +String correlationId
    }

    class Reservation {
        +UUID id
        +String tenantId
        +String referenceId
        +ReservationStatus status
        +Instant expiresAt
        +Instant terminalAt
    }

    class ReservationItem {
        +UUID id
        +String tenantId
        +UUID reservationId
        +UUID productId
        +Long quantity
    }

    Product "1" --> "0..1" InventoryBalance : tracked by
    Product "1" --> "*" InventoryMovement : audited by
    Reservation "1" *-- "1..*" ReservationItem : contains
    ReservationItem "*" --> "1" Product : reserves
```

## 2. Product Model

- **Identity:** Server-generated `UUID` primary key.
- **Tenant ownership:** Immutable `tenant_id` assigned exclusively from the authenticated caller's trusted JWT claim on creation. Ordinary updates **cannot** change `tenant_id`.
- **SKU uniqueness:** Non-blank, trimmed, normalized (uppercase comparison/storage convention proposed) `sku`, unique **per tenant** (`(tenant_id, sku)`). Two different tenants may legitimately use the same SKU.
- **Name & description:** Required non-blank `name`; optional `description`.
- **Variable product attributes:** Stored as a structured key-value document using PostgreSQL `JSONB` (e.g., color, weight, dimensions, category-specific specs). Core queryable/transactional columns (SKU, price, currency, status) stay strongly typed relational columns—never buried inside `JSONB`.
- **Price & currency ownership:** Per [system-overview.md](../../architecture/system-overview.md) and [service-boundaries.md](../../architecture/service-boundaries.md), `Inventory Service` owns product pricing. Represented as non-negative fixed-precision decimal (`unit_price`) paired with a 3-letter ISO 4217 `currency` code.
  - *Note:* When future `Order Service` creates an order, it must **snapshot** unit price and currency onto the order line item so later product price edits never alter historical orders.
- **Statuses:**
  - `ACTIVE` — eligible for inventory operations and new reservations.
  - `INACTIVE` — temporarily paused; cannot receive *new* reservations, but existing `ACTIVE` reservations may still be committed, released, or expired.
  - `ARCHIVED` — soft-retired terminal-like state; cannot receive *new* reservations or stock increases; retained for historical audit and movement integrity.
- **Update & deletion rules:**
  - Ordinary updates modify `name`, `description`, `unit_price`, `currency`, and `attributes` (using optimistic concurrency control via `version`).
  - **SKU immutability (proposed):** Disallow changing `sku` after inventory balance exists (or restrict to admin correction before any movement), preventing confusion in external references and historical logs.
  - **Hard deletion is forbidden** once a product has an inventory balance, movement history, or any reservation. Lifecycle retirement uses `INACTIVE` or `ARCHIVED`.
  - Transitioning a product to `ARCHIVED` is rejected while any `ACTIVE` reservation exists for it (must be committed, released, or expired first) or while `on_hand_quantity > 0` (must be adjusted to zero first, preserving clean inventory accounting).

## 3. Inventory Quantity Definitions

All quantities are **whole integer counts** (`BIGINT`). Never use floating-point types for stock.

| Term | Meaning | Stored or Derived? | Allowed Values |
| :--- | :--- | :--- | :--- |
| **On-hand stock** (`on_hand_quantity`) | Physical units currently held in inventory and not yet committed/consumed | Stored (`inventory_balances`) | `>= 0` |
| **Reserved stock** (`reserved_quantity`) | Units currently held by `ACTIVE` reservations (subset of on-hand stock) | Stored (`inventory_balances`) | `>= 0` and `<= on_hand_quantity` |
| **Available stock** (`available_quantity`) | Units free to be reserved by new requests | **Derived** (computed) | `>= 0` |
| **Committed / consumed stock** | Historical reporting metric: cumulative units permanently removed from `on_hand_quantity` when reservations reach `COMMITTED` (not a live inventory balance column) | Historical sum from `inventory_movements` (`RESERVATION_COMMITTED`) | Derived reporting metric only; never maintained independently as a balance column |
| **Stock adjustment** | Deliberate manual or system-authorized delta to `on_hand_quantity` with a reason code | Command producing `inventory_movements` entry | Non-zero signed delta |

### Fundamental Mathematical Relationships

$$\text{available\_quantity} = \text{on\_hand\_quantity} - \text{reserved\_quantity}$$

$$0 \le \text{reserved\_quantity} \le \text{on\_hand\_quantity}$$

**Effect of every operation on balances:**

| Operation | `on_hand_delta` | `reserved_delta` | `available_quantity` change |
| :--- | :---: | :---: | :---: |
| Initialize stock (`Q >= 0`) | `+Q` | `0` | `+Q` |
| Stock adjustment increase (`+D`) | `+D` | `0` | `+D` |
| Stock adjustment decrease (`-D`) | `-D` | `0` | `-D` *(allowed only if `on_hand - D >= reserved`)* |
| Reservation created (`R > 0`) | `0` | `+R` | `-R` *(allowed only if `available >= R`)* |
| Reservation committed (`R > 0`) | `-R` | `-R` | `0` |
| Reservation released (`R > 0`) | `0` | `-R` | `+R` |
| Reservation expired (`R > 0`) | `0` | `-R` | `+R` |

## 4. Stock Adjustment Rules

- **Stock initialization:** Permitted once per product (creates the `inventory_balances` row and an `INITIAL_STOCK` movement if initial quantity is provided, or starts at zero). Subsequent calls are rejected (conflict) so initialization cannot silently overwrite live stock.
- **Stock increase (`ADJUSTMENT_INCREASE`):** Adds a positive integer delta to `on_hand_quantity`.
- **Stock decrease (`ADJUSTMENT_DECREASE`):** Subtracts a positive magnitude from `on_hand_quantity`. Rejected if `on_hand_quantity - magnitude < reserved_quantity`.
- **Zero adjustment:** Rejected (`quantity_delta != 0`).
- **Required reason:** Every adjustment requires a controlled reason code (e.g., `RESTOCK`, `DAMAGED`, `SHRINKAGE`, `RETURN_RECEIVED`, `CYCLE_COUNT_CORRECTION`, `MANUAL_CORRECTION`). Optional free-text note and optional external `reference_id` support operational reconciliation.
- **Authorized actors:** Restricted to privileged inventory roles (`INVENTORY_WRITE` / `INVENTORY_ADMIN`; see [security-and-tenancy.md](security-and-tenancy.md#3-role-based-access-control-rbac)). Standard readers cannot adjust stock.
- **Auditability:** Every accepted balance change appends an immutable `inventory_movements` row recording actor subject, tenant, reason, correlation ID, deltas, and post-change balance snapshot (`on_hand_after`, `reserved_after`). Movement rows are never updated or deleted by application code.

## 5. Business Invariants

| ID | Invariant | Enforced By |
| :--- | :--- | :--- |
| **INV-01** | `on_hand_quantity >= 0` always. | PostgreSQL `CHECK` constraint + application validation |
| **INV-02** | `reserved_quantity >= 0` always. | PostgreSQL `CHECK` constraint + application validation |
| **INV-03** | `reserved_quantity <= on_hand_quantity` always (equivalently, `available_quantity >= 0`). | PostgreSQL `CHECK` constraint + transactional lock |
| **INV-04** | Stock adjustments never reduce `on_hand_quantity` below `reserved_quantity`. | Transactional application check + DB `CHECK` constraint |
| **INV-05** | Reservation item `quantity > 0` always. | PostgreSQL `CHECK` constraint + API validation |
| **INV-06** | `sku` is unique within a `tenant_id` (different tenants may share SKUs). | PostgreSQL `UNIQUE (tenant_id, sku)` |
| **INV-07** | A product's `tenant_id` cannot be changed after creation. | Application layer (omitted from update contract) |
| **INV-08** | A reservation item must reference a product belonging to the **same** `tenant_id` as the reservation. | Composite foreign key `(tenant_id, product_id)` + service check |
| **INV-09** | Every mutation to `inventory_balances` records a matching `inventory_movements` row in the **same** database transaction. | Transactional application logic |
| **INV-10** | A reservation contains at least one item and no duplicate `product_id` lines. | `UNIQUE (tenant_id, reservation_id, product_id)` + API/service validation |
| **INV-11** | Multi-item reservations are atomic (all-or-nothing): no partial stock holds if any line lacks available stock. | Single database transaction |
| **INV-12** | Only `ACTIVE` reservations may transition to `COMMITTED`, `RELEASED`, or `EXPIRED`; terminal states never transition again. | Transactional conditional check + DB status `CHECK` constraint |
| **INV-13** | Only `ACTIVE` products may accept *new* reservations. | Transactional application check |
| **INV-14** | Products with `ACTIVE` reservations or non-zero `on_hand_quantity` cannot be `ARCHIVED`. | Transactional application check |
| **INV-15** | `unit_price >= 0` and `currency` is a valid 3-letter uppercase code. | PostgreSQL `CHECK` constraint + API validation |
