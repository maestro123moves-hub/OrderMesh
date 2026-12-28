# Inventory Service — Concurrency Control & Transactions

> **Status:** Proposed — awaiting human review (refines [ADR-0008](../../adr/0008-inventory-concurrency-and-stock-reservation.md) without modifying its status).
> Related docs: [README.md](README.md) | [data-model.md](data-model.md) | [reservation-lifecycle.md](reservation-lifecycle.md) | [api-contracts.md](api-contracts.md)
>
> *All SQL snippets below are **illustrative design examples only**, not executable migration files. No Redis or distributed locking is introduced.*

## 1. Evaluation: Atomic Conditional UPDATE vs. Pessimistic Row Locking

| Criterion | Option A: Atomic Conditional `UPDATE` | Option B: Pessimistic Row Lock (`SELECT ... FOR UPDATE`) |
| :--- | :--- | :--- |
| **Correctness** | Strong when paired with DB `CHECK` constraints (`reserved <= on_hand`). | Strong when locks are held inside a short transaction with DB `CHECK` constraints as safety net. |
| **Implementation complexity** | Low for single-SKU updates; trickier for multi-item error diagnostics (must distinguish "missing product" vs. "inactive product" vs. "insufficient stock" via follow-up queries). | Clear linear logic: lock rows once, inspect exact state, compute deltas, write balance + movement snapshots. |
| **Lock contention** | Holds row lock only during the single `UPDATE` statement (slightly shorter duration). | Holds row lock from `SELECT ... FOR UPDATE` until `COMMIT` (still milliseconds when transactions stay short with zero network calls). |
| **Multi-product reservations** | Requires executing conditional updates in sorted `product_id` order and rolling back all on first 0-row update. | Locks all target rows in one sorted `SELECT ... FOR UPDATE ORDER BY product_id`, validates every item, then writes in the same pass. |
| **Deadlock risk** | Present on multi-item updates unless sorted by `product_id`. | Present on multi-item locks unless sorted by `product_id`. |
| **Movement ledger snapshot accuracy** | Requires `RETURNING on_hand_quantity, reserved_quantity` to populate `on_hand_after` / `reserved_after` accurately. | Exact post-change values already known in memory immediately after validating the locked row. |
| **Testability** | Straightforward against real PostgreSQL. | Straightforward and deterministic against real PostgreSQL. |
| **Under extreme hot-SKU load** | Slightly higher throughput (less round-trip time while holding lock). | Can queue waiting transactions on a single hot row if transactions are not kept minimal. |

### Recommended Decision (**Proposed — awaiting review**)

Use **Option B: Pessimistic row-level locking (`SELECT ... FOR UPDATE`) in deterministic ascending `product_id` order** for stock reservation, release, commit, expiration, and stock adjustment writes—backed by PostgreSQL `CHECK` constraints as an unconditional safety net.

Use **optimistic locking** (`version` column on `products`) for low-contention product metadata edits (name, description, pricing, `JSONB` attributes).

**When to revisit for Option A:** If load testing in Phase 11 demonstrates measurable lock-wait bottlenecks on hot single-SKU reservations where eliminating the read-before-write round-trip materially improves throughput.

## 2. Global Lock Hierarchy & Deadlock Mitigation

Every transaction that mutates `inventory_balances`, inserts `inventory_movements`, changes `products.status`, or updates `reservations` follows one compatible global lock order:

1. **Transaction-scoped idempotency advisory lock** (`pg_advisory_xact_lock`) — for operations requiring `Idempotency-Key`.
2. **`reservations` row** (`FOR UPDATE`) — for operations targeting an existing reservation.
3. **`products` rows** (ascending `product_id` order):
   - **`FOR UPDATE`** for `Change Product Status` (`ACTIVE` / `INACTIVE` / `ARCHIVED`).
   - **`FOR SHARE`** for all operations that either depend on `product.status` **or** insert `inventory_movements` referencing `products(tenant_id, id)` (`Create Reservation`, `Initialize Stock`, **both** stock *increase* and stock *decrease* adjustments, `Commit`, `Release`, and `Expire`).
   - *Why lock `products` on stock decreases and reservation transitions too?* Inserting into `inventory_movements` causes PostgreSQL to take an implicit foreign-key share lock (`FOR KEY SHARE`) on `products`. Acquiring an explicit `FOR SHARE` lock on `products` **before** locking `inventory_balances` eliminates the hidden lock-order inversion against `Change Product Status` / archival (which locks `products FOR UPDATE` -> `inventory_balances FOR UPDATE`).
   - *Locking vs. business permission:* Locking `products FOR SHARE` on a stock decrease does **not** impose the `ACTIVE`-only status rule required for increases/reservations—decreases may still proceed on an `INACTIVE` product when business rules permit.
4. **`inventory_balances` rows** (`FOR UPDATE`, ascending `product_id` order).

**Important caveat:** Deterministic lock ordering **significantly reduces deadlock risk**, but deadlocks can still occur in PostgreSQL (e.g., due to concurrent maintenance/cleanup queries, unique-index conflicts, or unexpected query plans). The service must roll back failed transactions cleanly on deadlock/serialization errors (`SQLSTATE 40P01` / `40001`) and apply a **bounded retry** (e.g., up to 2–3 attempts with short jittered backoff) only for transient lock-abort failures inside self-contained transactions. Bounded retries execute cleanly without duplicating movements because the failed attempt rolled back completely before retrying.

## 3. Transaction Boundaries

All transactions execute under PostgreSQL default `READ COMMITTED` isolation. **No outbound HTTP or network calls are ever executed inside a database transaction.**

| Operation | Transaction Boundary (Single Atomic Commit) | Exact Locks Acquired (in Order) |
| :--- | :--- | :--- |
| **Create Product** | Insert `products` row (`UNIQUE (tenant_id, sku)`). | None needed (unique index). |
| **Update Product Metadata** | Update `products` row using `version` check (`sku` and `tenant_id` immutable). | Optimistic (`version`) on `products`. |
| **Change Product Status** | Lock `products` row (`FOR UPDATE`, check `version`) -> if archiving, lock `inventory_balances` row (`FOR UPDATE`) and verify `on_hand_quantity = 0` and zero `ACTIVE` reservations -> update `products.status`. | `products FOR UPDATE` -> `inventory_balances FOR UPDATE` (if archiving). |
| **Initialize Stock** | Acquire advisory lock -> check `idempotency_records` (replay if match) -> lock `products` (`FOR SHARE`, verify not `ARCHIVED`) -> insert `inventory_balances` -> insert `INITIAL_STOCK` movement -> insert `idempotency_records`. | Advisory lock -> `products FOR SHARE` -> unique `(tenant_id, product_id)`. |
| **Stock Adjustment (Increase or Decrease)** | Acquire advisory lock -> check `idempotency_records` (replay if match) -> lock `products` (`FOR SHARE`; if increase, verify not `ARCHIVED`) -> lock `inventory_balances` (`FOR UPDATE`) -> verify `on_hand + delta >= reserved` -> update balance -> insert movement -> insert `idempotency_records`. | Advisory lock -> `products FOR SHARE` -> `inventory_balances FOR UPDATE`. |
| **Create Reservation** | Acquire advisory lock -> check `idempotency_records` (replay if match) -> sort items by `product_id` -> lock `products` (`FOR SHARE`, sorted, verify all exist in tenant & are `ACTIVE`) -> lock `inventory_balances` (`FOR UPDATE`, sorted) -> verify `available >= qty` for **all** items -> insert `reservations` + `reservation_items` -> update balances -> insert `RESERVATION_CREATED` movements -> insert `idempotency_records`. | Advisory lock -> `products FOR SHARE` (sorted) -> `inventory_balances FOR UPDATE` (sorted). |
| **Release Reservation** | Acquire advisory lock -> check `idempotency_records` (replay **before** inspecting reservation state) -> lock `reservations` (`FOR UPDATE`) -> if terminal (`COMMITTED`/`RELEASED`/`EXPIRED`), perform **no mutation** and do **not** write an idempotency record (return typed terminal conflict) -> lock `products` (`FOR SHARE`, sorted) -> lock `inventory_balances` (`FOR UPDATE`, sorted) -> check **`clock_timestamp() >= expires_at`**: if expired, execute lazy expiry (`EXPIRED`), decrement `reserved`, insert `RESERVATION_EXPIRED` movements, **insert completed `409 RESERVATION_EXPIRED` `idempotency_records` row**, return typed `ExpiredOutcome` (**commit**); else transition to `RELEASED` + `terminal_at`, decrement `reserved`, insert `RESERVATION_RELEASED` movements, insert `idempotency_records`. | Advisory lock -> `reservations FOR UPDATE` -> `products FOR SHARE` (sorted) -> `inventory_balances FOR UPDATE` (sorted). |
| **Commit Reservation** | Acquire advisory lock -> check `idempotency_records` (replay **before** inspecting reservation state) -> lock `reservations` (`FOR UPDATE`) -> if terminal (`COMMITTED`/`RELEASED`/`EXPIRED`), perform **no mutation** and do **not** write an idempotency record (return typed terminal conflict) -> lock `products` (`FOR SHARE`, sorted) -> lock `inventory_balances` (`FOR UPDATE`, sorted) -> check **`clock_timestamp() >= expires_at`**: if expired, execute lazy expiry (`EXPIRED`), decrement `reserved`, insert `RESERVATION_EXPIRED` movements, **insert completed `409 RESERVATION_EXPIRED` `idempotency_records` row**, return typed `ExpiredOutcome` (**commit**); else transition to `COMMITTED` + `terminal_at`, decrement `on_hand` & `reserved`, insert `RESERVATION_COMMITTED` movements, insert `idempotency_records`. | Advisory lock -> `reservations FOR UPDATE` -> `products FOR SHARE` (sorted) -> `inventory_balances FOR UPDATE` (sorted). |
| **Expire Reservation (Sweep)** | Claim expired `ACTIVE` reservation (`FOR UPDATE SKIP LOCKED`) -> revalidate `status = 'ACTIVE' AND clock_timestamp() >= expires_at` -> lock `products` (`FOR SHARE`, sorted) -> lock `inventory_balances` (`FOR UPDATE`, sorted) -> update reservation to `EXPIRED` + `terminal_at` -> decrement `reserved_quantity` -> insert `RESERVATION_EXPIRED` movements. *(One short transaction per reservation.)* | `reservations FOR UPDATE SKIP LOCKED` -> `products FOR SHARE` (sorted) -> `inventory_balances FOR UPDATE` (sorted). |

## 4. Wall-Clock Deadline & Lazy-Expiry Transaction Boundary

- **Critical PostgreSQL distinction:** `now()` / `CURRENT_TIMESTAMP` return the **transaction start time** and become stale if a transaction waits on a row lock past `expires_at`. All final deadline checks immediately before transitioning `ACTIVE -> COMMITTED / RELEASED / EXPIRED` **must** use **`clock_timestamp()`** (actual UTC wall-clock time at invocation).
- **Safe HTTP `409` commit boundary:** On lazy expiry during `Commit` or `Release`, the `@Transactional` service method **must return a typed outcome** (e.g., `ExpiredOutcome`) and **commit cleanly**—never throw an unchecked exception inside `@Transactional` that triggers Spring's default rollback and silently undoes the `EXPIRED` mutation or its `idempotency_records` row. The outer API layer maps `ExpiredOutcome` to `409 Conflict` with Problem Details code `RESERVATION_EXPIRED` (see [api-contracts.md](api-contracts.md#3-standard-error-response)).

## 5. Idempotency Concurrency & Transactional Guarantees

*Canonical HTTP semantics live in [api-contracts.md](api-contracts.md#6-idempotency-http-contract). Storage schema lives in [data-model.md](data-model.md#36-idempotency_records).*

### Why Post-Work Unique-Constraint Checks Are Unsafe
Checking `idempotency_records` before business work and inserting only afterward allows two concurrent identical requests (e.g., `available = 10`, both requesting `7`) to race: Request A commits first; Request B wakes up on the balance lock, sees only `3` units left, and wrongly returns `INSUFFICIENT_STOCK` instead of replaying A's successful response.

### Options Evaluated

| Criterion | Option A: Transaction-Scoped Advisory Lock (`pg_advisory_xact_lock`) | Option B: Atomic Claim (`INSERT ... ON CONFLICT DO NOTHING RETURNING`) |
| :--- | :--- | :--- |
| **Serialization point** | Serializes `(tenant_id, operation, idempotency_key)` **before** business reads, stock checks, or mutations. | Inserts an uncommitted claim row before business work; conflicting duplicates wait on the uncommitted index entry. |
| **PostgreSQL tx-abort risk** | **None.** Advisory locks never raise `SQLSTATE 23505`. | A plain `INSERT` hitting `23505` **aborts the entire PostgreSQL transaction**—catching the exception in Java leaves the tx unusable (`25P02`) unless wrapped in a `SAVEPOINT` or separate tx. `INSERT ... ON CONFLICT DO NOTHING RETURNING` avoids `23505`, waits for the winner, then requires a follow-up `SELECT` under `READ COMMITTED`. |
| **Schema cleanliness** | `idempotency_records` rows are always complete (`response_status` / `response_body` `NOT NULL`). | Requires placeholder/nullable response fields and a final `UPDATE`. |
| **Crash / rollback safety** | Lock auto-releases on `COMMIT` or `ROLLBACK`; zero orphaned claim rows. | Rolled-back claim disappears automatically; safe only if business work runs in the same tx. |
| **Hash collisions** | 64-bit hash collision may briefly serialize two unrelated keys, but exact `(tenant_id, operation, idempotency_key)` lookup + `UNIQUE` constraint prevent treating unrelated requests as duplicates. | No hash-collision serialization. |
| **Spring `@Transactional` fit** | Seamless single-transaction flow. | More moving parts (claim + `RETURNING` + conditional follow-up `SELECT` + `UPDATE`). |
| **Observability** | Visible in `pg_locks` (`locktype = 'advisory'`). | Visible as row/index wait on `idempotency_records`. |

### Recommended Approach (**Proposed — awaiting review**)

Use **Option A: Transaction-scoped PostgreSQL advisory lock (`pg_advisory_xact_lock`)** acquired **before** any business read or stock check, backed by `UNIQUE (tenant_id, operation, idempotency_key)` as the final database safeguard.

### Unambiguous Advisory Lock Key Derivation

Do **not** use delimiter-based string concatenation (`tenant_id || '|' || operation || '|' || idempotency_key`), because client-controlled values containing the separator could cause ambiguous encodings.

Instead, build a **length-prefixed canonical UTF-8 binary encoding** before hashing:

1. Encode each field as UTF-8 bytes: `b1 = utf8(tenant_id)`, `b2 = utf8(operation)`, `b3 = utf8(idempotency_key)`.
2. Construct the canonical byte buffer: `uint32_be(len(b1)) || b1 || uint32_be(len(b2)) || b2 || uint32_be(len(b3)) || b3`.
3. Compute `SHA-256` over that canonical byte buffer (standard JDK `MessageDigest`, zero custom cryptography or external libraries).
4. Interpret the **first 8 bytes** as a signed 64-bit big-endian integer (`BIGINT` / Java `long`) identically across all service instances.

- **Collision handling:** A 64-bit hash collision can at worst briefly serialize two unrelated requests on the same advisory lock. Because the subsequent `SELECT` and `UNIQUE` constraint compare the exact `(tenant_id, operation, idempotency_key)` columns, two distinct idempotency scopes are **never** treated as identical.

```sql
-- Illustrative design snippet ONLY (not an executable migration)
SELECT pg_advisory_xact_lock(:lockKey);

SELECT request_hash, response_status, response_body
FROM idempotency_records
WHERE tenant_id = :tenantId
  AND operation = :operation
  AND idempotency_key = :idempotencyKey;
-- Existing matching record ALWAYS takes precedence and is replayed BEFORE checking reservation state.
```

### Transaction Outcome Matrix (Including Both Lazy-Expiry Cases)

| Scenario | Persisted Idempotency Record? | Resulting State & Client Response |
| :--- | :---: | :--- |
| **First request succeeds & commits** | Yes | Business mutation + `idempotency_records` commit atomically; caller receives success response. |
| **First request fails before commit (e.g., `INSUFFICIENT_STOCK`)** | No | Full rollback; zero stock change, zero `idempotency_records` row. Same key may be retried after restocking. |
| **Concurrent duplicate (identical payload)** | Already committed by winner | Request B blocks on `pg_advisory_xact_lock` until A commits -> reads A's committed row under `READ COMMITTED` -> replays A's exact response (`Idempotent-Replayed: true`). Never returns `INSUFFICIENT_STOCK`. |
| **Concurrent duplicate (different payload)** | Already committed by winner | Request B reads A's committed row -> detects `request_hash` mismatch -> returns `409 IDEMPOTENCY_KEY_REUSED`. |
| **Lost response after commit** | Yes | Retry replays original stored response with zero duplicate effect. |
| **Existing completed record, reservation later changed state** | Yes (existing) | Existing matching record takes precedence and is replayed before checking current reservation state. |
| **Case A: Client request itself triggers lazy expiry** | **Yes (`409` stored)** | Transaction commits `EXPIRED` mutation + stock release + `RESERVATION_EXPIRED` movements + completed `409` `idempotency_records` row together via typed outcome. Identical retry replays stored `409` + `Idempotent-Replayed: true`. |
| **Case B: Sweeper already expired reservation before first client request** | **No** | Client request finds terminal `EXPIRED`, performs no mutation, writes no idempotency record (read-only exit), and returns a **fresh** `409 RESERVATION_EXPIRED` (no `Idempotent-Replayed: true`). Retries also return a fresh `409`. |
| **DB failure during claim / transaction** | No | Full rollback; advisory lock releases automatically; zero partial state persists. |
