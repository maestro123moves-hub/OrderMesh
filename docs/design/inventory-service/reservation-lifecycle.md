# Inventory Service — Reservation Lifecycle & State Machine

> **Status:** Proposed — awaiting human review.
> Related docs: [README.md](README.md) | [domain-model.md](domain-model.md) | [data-model.md](data-model.md) | [concurrency-and-transactions.md](concurrency-and-transactions.md) | [api-contracts.md](api-contracts.md)

## 1. Canonical Reservation States

These exact state names are used consistently across domain code, database constraints, API contracts, and tests:

| State | Terminal? | Meaning | Stock Impact |
| :--- | :---: | :--- | :--- |
| **`ACTIVE`** | No | Stock is currently reserved and awaiting commitment, release, or expiration. | `reserved_quantity` holds item quantities (`available` reduced). |
| **`COMMITTED`** | Yes | Reservation has been permanently consumed (e.g., confirmed order). | Both `on_hand_quantity` and `reserved_quantity` decremented. |
| **`RELEASED`** | Yes | Reservation was explicitly cancelled/released before consumption or expiry. | `reserved_quantity` decremented; stock returns to `available`. |
| **`EXPIRED`** | Yes | Reservation passed `expires_at` without being committed or released; held stock was reclaimed. | `reserved_quantity` decremented; stock returns to `available`. |

No transition is ever allowed **out of** a terminal state (`COMMITTED`, `RELEASED`, `EXPIRED`).

## 2. State Transition Diagram

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : Reserve (all items available)
    ACTIVE --> COMMITTED : Commit (before expires_at)
    ACTIVE --> RELEASED : Explicit Release
    ACTIVE --> EXPIRED : Expired (now >= expires_at)
    COMMITTED --> [*]
    RELEASED --> [*]
    EXPIRED --> [*]
```

## 3. Transition Rules & Invalid Transitions

| Current State | Requested Action | Result |
| :--- | :--- | :--- |
| *(none)* | Create reservation | `ACTIVE` if all products exist in tenant, are `ACTIVE`, and have sufficient available stock; otherwise rejected with no hold created. |
| `ACTIVE` (and `clock_timestamp() < expires_at` after locks) | Commit | Transitions to `COMMITTED`; sets `terminal_at`; decrements `on_hand` and `reserved`; appends `RESERVATION_COMMITTED` movements. |
| `ACTIVE` (and `clock_timestamp() >= expires_at` after locks) | Commit | **Rejected** (`409 Conflict` / `RESERVATION_EXPIRED`). Inline lazy expiry transitions the row to `EXPIRED`, releases stock once, commits `409` idempotency record, and returns conflict cleanly. |
| `ACTIVE` (and `clock_timestamp() < expires_at` after locks) | Release | Transitions to `RELEASED`; sets `terminal_at`; decrements `reserved`; appends `RESERVATION_RELEASED` movements. |
| `ACTIVE` (and `clock_timestamp() >= expires_at` after locks) | Release | **Rejected** (`409 Conflict` / `RESERVATION_EXPIRED`). Inline lazy expiry transitions the row to `EXPIRED` (not `RELEASED`), releases stock once, commits `409` idempotency record, and returns conflict cleanly so release and expiry cannot yield conflicting terminal states. |
| `ACTIVE` (and `clock_timestamp() >= expires_at` after locks) | Expire (cleanup sweep) | Transitions to `EXPIRED`; sets `terminal_at`; decrements `reserved`; appends `RESERVATION_EXPIRED` movements. |
| `COMMITTED` | Commit *(without existing matching replay key)* | Rejected as invalid state transition (`409 Conflict`). *(Existing matching `Idempotency-Key` takes precedence and replays stored response per [api-contracts.md](api-contracts.md#6-idempotency-http-contract).)* |
| `COMMITTED` | Release or Expire | **Rejected / no-op for expiry** (already consumed; stock is never restored by release or expiry after commit). |
| `RELEASED` | Commit or Release *(without existing matching replay key)* | Rejected as invalid state transition (`409 Conflict`). *(Expiry sweep ignores non-`ACTIVE` rows.)* |
| `EXPIRED` | Commit or Release *(without existing matching replay key)* | Rejected as invalid state transition (`409 Conflict RESERVATION_EXPIRED`). *(If the sweeper expired it before the client's first call, no mutation and no new idempotency record are created — fresh `409`, no `Idempotent-Replayed: true`.)* |

## 4. Multi-Item All-or-Nothing Reservations

Future customer orders routinely span multiple products. Therefore, reservations support **1 to N distinct product lines** inside a single atomic unit:

- **All-or-nothing semantics:** Either **every** requested line item is reserved together, or **none** are reserved and the entire transaction rolls back. Partial reservations are not supported (they complicate order UX and create silent stranded holds).
- **Duplicate product lines:** Rejected at request validation (`400 Bad Request`). Each `product_id` may appear at most once per reservation (backed by `UNIQUE (tenant_id, reservation_id, product_id)`).
- **Deterministic processing order:** Line items are sorted by ascending `product_id` before locking/updating `products` and `inventory_balances` rows to significantly reduce deadlock risk on concurrent multi-item reservations (detailed in [concurrency-and-transactions.md](concurrency-and-transactions.md#2-global-lock-hierarchy--deadlock-mitigation)).

## 5. Expiration Strategy

### Options Evaluated

| Option | Pros | Cons | Verdict |
| :--- | :--- | :--- | :--- |
| **A. Periodic DB polling / scheduled cleanup inside `Inventory Service`** | Zero new infrastructure (no RabbitMQ/Redis); bounded batches; recovers abandoned holds even if no client reads them again. | Small delay between `expires_at` and actual stock reclamation (bounded by sweep interval). | **Recommended (combined with lazy check)** |
| **B. Lazy expiry only (on read/commit/reserve)** | Simple; zero background threads. | Abandoned holds stay locked indefinitely if nobody touches that reservation/product again. | Insufficient alone |
| **C. Distributed delayed message queue / TTL broker** | Event-driven expiry timing. | Premature infrastructure (RabbitMQ is deferred until Phase 8 per ADR-0005). | Rejected for initial service |

### Recommended Design (**Proposed — awaiting review**)

Combine **Periodic Scheduled Cleanup** with **Lazy Expiry Guard on Commit**:

1. **Timestamp semantics:** `expires_at` is calculated server-side as `created_at + ttl` in **UTC** (`TIMESTAMPTZ`). Clients may optionally request a bounded TTL (clamped to configured min/max); otherwise the service applies its configured default TTL (conceptually e.g. 15 minutes — exact value awaiting review).
2. **Scheduled cleanup sweep:** A lightweight scheduler inside `Inventory Service` periodically queries expired `ACTIVE` reservations (`status = 'ACTIVE' AND expires_at <= clock_timestamp()`) in **bounded batches**, claiming each row with `FOR UPDATE SKIP LOCKED` so multiple service instances never double-process the same reservation. After acquiring the lock, the sweeper **revalidates** `status = 'ACTIVE' AND clock_timestamp() >= expires_at` before mutating state.
3. **Atomic per-reservation expiry transaction:** Each claimed reservation is expired in its own short transaction: revalidate `status = 'ACTIVE' AND clock_timestamp() >= expires_at`, lock `products` (`FOR SHARE`, sorted), lock `inventory_balances` (`FOR UPDATE`, sorted), set `status = 'EXPIRED'` and `terminal_at = clock_timestamp()`, decrement `reserved_quantity`, and append `RESERVATION_EXPIRED` movement rows.
4. **Retry & failure isolation:** Because each reservation expires in its own transaction, a failure on one row rolls back only that reservation and leaves it `ACTIVE` for the next sweep cycle to retry safely.
5. **Lazy expiry guard on commit and release (wall-clock check after ALL locks):** Commit and release acquire the advisory lock, check existing `idempotency_records` first (replaying if matched), lock the `reservations` row (`FOR UPDATE`), confirm `status = 'ACTIVE'`, lock `products` (`FOR SHARE`, sorted), lock `inventory_balances` (`FOR UPDATE`, sorted), and **only then** evaluate `clock_timestamp() >= expires_at` (never `now()`, which is stale after waiting on locks). If expired, the service transitions the row to `EXPIRED`, decrements `reserved_quantity` once, appends `RESERVATION_EXPIRED` movements, **persists the completed `409` idempotency record**, returns a typed outcome so the transaction **commits cleanly**, and lets the API layer return `409 Conflict` (`RESERVATION_EXPIRED`). *(If the sweeper already expired the reservation before the client's first request, no mutation and no new idempotency record are created — fresh `409`, no `Idempotent-Replayed: true`.)*
6. **Protection against double release:** Only the single transaction that observes `status = 'ACTIVE'` while holding the reservation row lock can transition it to `EXPIRED`, `RELEASED`, or `COMMITTED`. Any competing transaction sees the terminal state after lock acquisition and does not decrement `reserved_quantity` a second time.

### Competing Commit / Release vs. Expiry Sequence

```mermaid
sequenceDiagram
    participant Client as Caller (Commit or Release)
    participant Sweeper as Expiry Scheduler
    participant DB as PostgreSQL

    Note over DB: Sweep scan selects candidate R (ACTIVE, expires_at <= clock_timestamp())
    par Concurrent Attempt
        Client->>DB: BEGIN; Advisory Lock; SELECT R FOR UPDATE
    and
        Sweeper->>DB: BEGIN; SELECT R FOR UPDATE SKIP LOCKED
    end

    alt Sweeper acquires lock first
        Sweeper->>DB: Revalidate ACTIVE & clock_timestamp() >= expires_at
        Sweeper->>DB: Lock products (FOR SHARE) & balances (FOR UPDATE)
        Sweeper->>DB: Update R -> EXPIRED; decrement reserved; insert movement; COMMIT
        Client->>DB: Lock acquired -> observes R.status == EXPIRED (no mutation, no idempotency write)
        Client-->>Client: Fresh 409 RESERVATION_EXPIRED (no Idempotent-Replayed header)
    else Client acquires lock first
        Client->>DB: Lock products (FOR SHARE) & balances (FOR UPDATE)
        Client->>DB: Check clock_timestamp() >= expires_at -> TRUE
        Client->>DB: Update R -> EXPIRED; decrement reserved; insert movement; store 409 idempotency record; COMMIT
        Client-->>Client: Return 409 RESERVATION_EXPIRED (subsequent retry replays with Idempotent-Replayed: true)
    end
```

*Result in both interleavings:* `reserved_quantity` is decremented **exactly once**, exactly one `RESERVATION_EXPIRED` movement row is recorded, and the expired reservation is **never** committed.
