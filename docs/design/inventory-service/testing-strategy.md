# Inventory Service — Testing Strategy & Acceptance Criteria

> **Status:** Proposed — awaiting human review.
> Related docs: [README.md](README.md) | [domain-model.md](domain-model.md) | [data-model.md](data-model.md) | [reservation-lifecycle.md](reservation-lifecycle.md) | [concurrency-and-transactions.md](concurrency-and-transactions.md) | [api-contracts.md](api-contracts.md) | [security-and-tenancy.md](security-and-tenancy.md)

## 1. Testing Principles

- **Real PostgreSQL for persistence guarantees:** Constraints, composite foreign keys, row-level locking, transaction rollback, schema migrations, movement/balance consistency, and idempotency races **must** run against a real PostgreSQL instance (e.g., Testcontainers or equivalent reproducible local test DB, version verified before Phase 2)—never solely in-memory databases or mocks.
- **Migration testing stays tool-neutral:** Execute the project's chosen schema migration tool (to be confirmed before Phase 2) cleanly against an empty PostgreSQL container during integration tests.
- **Negative tests are mandatory:** Security, validation, concurrency, and invalid-state paths are first-class acceptance criteria.
- **Honest reporting:** Any skipped, disabled, mocked, or unexecuted test must be explicitly disclosed and never reported as passing.

## 2. Unit Tests (Fast, No Database)

- **Product rules:** SKU normalization, blank name/SKU rejection, negative price/invalid currency rejection, immutable `sku` / `tenant_id` rules, status transition guards.
- **Quantity invariants:** `available = on_hand - reserved`, rejection of zero adjustment, negative balance rejection, decrease below reserved rejection.
- **Reservation lifecycle:** Valid transitions (`ACTIVE -> COMMITTED / RELEASED / EXPIRED`) and rejection of all transitions out of terminal states; duplicate `productId` rejection; TTL clamping.
- **Idempotency logic:** Canonical payload hashing determinism, `request_hash` mismatch detection.

## 3. Real-PostgreSQL Database Integration Tests

*Must execute against real PostgreSQL (not mocks):*

- **Migrations:** Clean forward execution against an empty database using **Flyway** (per proposed [ADR-0014](../../adr/0014-database-migration-tool-flyway-versus-liquibase.md), pending human approval).
- **Database constraints:** Verify PostgreSQL rejects negative `on_hand_quantity`, negative `reserved_quantity`, `reserved_quantity > on_hand_quantity`, duplicate `(tenant_id, sku)`, non-positive reservation item quantity, duplicate `(tenant_id, reservation_id, product_id)`, and invalid status/currency values.
- **Cross-tenant composite FKs:** Attempt to insert an `inventory_balances`, `inventory_movements`, or `reservation_items` row referencing a `product_id` owned by a different `tenant_id` -> must fail at the DB layer.
- **Balance & movement atomicity:** Simulate an exception after updating `inventory_balances` and before inserting `inventory_movements` -> verify **both** roll back completely.
- **Partial index & expiry sweep:** Verify `FOR UPDATE SKIP LOCKED` claims only expired `ACTIVE` rows and skips already-locked/terminal rows.
- **Idempotency persistence:** Verify `UNIQUE (tenant_id, operation, idempotency_key)` prevents duplicate records and isolates keys across tenants and operations.
- **Ledger reconciliation:** Replay `inventory_movements` deltas for a test product after a sequence of initialize/adjust/reserve/release/commit/expire operations and verify totals match `inventory_balances` exactly.
- **`JSONB` persistence:** Verify storing, updating, and reading variable product attributes without affecting relational columns.

## 4. Concurrency & Race-Condition Tests

*Must execute against real PostgreSQL with real concurrent threads/transactions and synchronization barriers (e.g., `CountDownLatch`) to force genuine overlap:*

### 4.1 Competing Reservations for Scarce Stock
- **Setup:** Product P has `on_hand = 10`, `reserved = 0`, `available = 10`.
- **Execution:** Thread A reserves `7`, Thread B reserves `6` concurrently.
- **Assertions:**
  - At most **one** request succeeds (`201 Created`); the other fails with `409 INSUFFICIENT_STOCK`.
  - `available_quantity` never becomes negative (`3` if A wins, `4` if B wins).
  - `reserved_quantity <= on_hand_quantity`.
  - Failed request creates **no** reservation header, **no** reservation items, and **no** movement rows.
  - Succeeding request matches its `inventory_movements` entry exactly.

### 4.2 High-Contention Burst
- **Setup:** `on_hand = 5`, `reserved = 0`.
- **Execution:** 20 concurrent threads each attempt to reserve `1`.
- **Assertions:** Exactly `5` succeed, `15` fail with `409`, final `on_hand = 5`, `reserved = 5`, `available = 0`, exactly `5` `RESERVATION_CREATED` movements.

### 4.3 Multi-Product Reservations & Deadlock Prevention
- **Setup:** Products A and B each have `available = 5`.
- **Execution:** Thread 1 reserves `(A: 3, B: 3)` while Thread 2 reserves `(B: 3, A: 3)` (opposite caller order) concurrently.
- **Assertions:** Deterministic ascending `product_id` lock order prevents cyclic balance-row locks in this scenario; exactly one succeeds and the other rolls back atomically with **zero** partial hold on either A or B. (If any transient `40P01`/`40001` occurs, verify clean rollback and bounded retry behavior.)

### 4.4 Competing Commit / Release vs. Expiry & Lock-Wait Boundary
- **Setup:** `ACTIVE` reservation with `expires_at` just ahead of or already in the past (tested **both** before and after the scheduled cleanup sweep runs).
- **Scenarios:**
  1. Commit request waits on a locked `inventory_balances` row until wall-clock time (`clock_timestamp()`) crosses `expires_at`.
  2. Release request waits on a locked `inventory_balances` row until `clock_timestamp()` crosses `expires_at`.
  3. Expiry sweeper and commit race concurrently.
  4. Expiry sweeper and release race concurrently.
- **Assertions:** Reservation ends `EXPIRED` (never `COMMITTED` or `RELEASED`), `reserved_quantity` decrements **exactly once**, exactly one `RESERVATION_EXPIRED` movement exists, the expiry mutation **commits and persists** in PostgreSQL even though the API returns `409 Conflict` with Problem Details `error: "RESERVATION_EXPIRED"` and `type: "https://ordermesh.example/problems/reservation-expired"`.

### 4.5 Concurrent Adjustment Decrease vs. Reservation
- **Setup:** `on_hand = 10`, `reserved = 0`.
- **Execution:** Thread A decreases stock by `6`, Thread B reserves `6` concurrently.
- **Assertions:** At most one succeeds; final state always satisfies `0 <= reserved <= on_hand`.

### 4.6 Product Status & Stock Adjustment Concurrency Tests
- **Product archival vs. stock decrease:** Both follow compatible lock order (`products` before `inventory_balances`); no FK lock-order inversion, no partial movement/balance updates, and product never archives with non-zero `on_hand_quantity`.
- **Product archival vs. stock increase:** Archiving and stock increase serialize via `products` lock; stock never increases on an `ARCHIVED` product, and a product never archives with non-zero `on_hand_quantity`.
- **Product `ACTIVE` -> `INACTIVE` vs. reservation creation:** Reservation never commits using a stale `ACTIVE` check (`products FOR SHARE` vs. `FOR UPDATE`); either the reservation succeeds while `ACTIVE` or fails with `409` after status becomes `INACTIVE`.
- **Product status update vs. stock initialization:** Serialization guarantees initialization never proceeds on a concurrently `ARCHIVED` product.
- **Reservation commit / release vs. product status transitions:** Verify compatible lock order (`reservations` -> `products FOR SHARE` -> `inventory_balances`) produces consistent state and zero partial movement/balance updates; any transient deadlock rolls back cleanly and bounded retry does not duplicate movements.

## 5. Idempotency Tests

*Must verify against real PostgreSQL:*

- **Sequential replay:** Repeating a `POST` mutation (initialize, adjust, reserve, release, commit) with the same `Idempotency-Key` and identical payload returns the stored original status/body (`Idempotent-Replayed: true`) with **no** duplicate reservations or movements.
- **Payload mismatch:** Reusing the same `Idempotency-Key` with a different payload returns `409 IDEMPOTENCY_KEY_REUSED` and causes **no** state change.
- **Cross-tenant & cross-operation isolation:** Same `Idempotency-Key` used by Tenant A and Tenant B (or on two different operations) succeeds independently without collision.
- **Concurrent duplicate race (scarce stock scenario):** Product has `10` available units; two simultaneous identical `POST /api/v1/reservations` requests each ask for `7` using the **same** tenant, operation, `Idempotency-Key`, and payload. Verify: **exactly one** reservation and **one** set of movement records are created, **both** callers receive the same original successful result (second with `Idempotent-Replayed: true`), and the second caller **never** receives `INSUFFICIENT_STOCK`.
- **Concurrent duplicate with different payload:** Both requests use the same key with different payloads; exactly one commits and the second receives `409 Conflict` with Problem Details `error: "IDEMPOTENCY_KEY_REUSED"` and `type: "https://ordermesh.example/problems/idempotency-key-reused"`.
- **Lost-response retry:** Commit succeeds in DB (verified directly); simulated retry with same key replays the committed result without double-effect.
- **Client-triggered lazy expiry replay (Case A):** Client request itself lazily expires an `ACTIVE` reservation (commits `EXPIRED` + `409` idempotency record); identical retry replays the exact original `409 RESERVATION_EXPIRED` body with `Idempotent-Replayed: true` and **no** duplicate movement.
- **Sweeper-expired before first client request (Case B):** Sweeper expires reservation first; first client request returns a **fresh** `409 RESERVATION_EXPIRED` with **no** `Idempotent-Replayed: true` and **no** new `idempotency_records` row created.
- **Repeated request after sweeper expiry:** Second identical request after Case B also returns a **fresh** `409 RESERVATION_EXPIRED` without `Idempotent-Replayed: true`.
- **Existing completed record precedence:** When a matching completed `idempotency_records` row already exists, retrying replays that stored response even after the reservation's current state has subsequently changed.
- **Failed transaction:** A request rejected with `409 INSUFFICIENT_STOCK` leaves **no** idempotency record; retrying with the same key after restocking succeeds cleanly.

## 6. Security & API Tests

- **API happy paths & validation:** Every endpoint in [api-contracts.md](api-contracts.md#4-endpoint-summary) verified for success codes, response structure, pagination, sorting allowlists, `400` validation errors, `404` missing resources, and `409` business conflicts (duplicate SKU, version conflict, archive blocked by active reservation or non-zero stock).
- **Mandatory negative security suite:** Execute all 10 negative security tests specified in [security-and-tenancy.md](security-and-tenancy.md#8-required-negative-security-tests) using controlled test JWTs (distinct tenants, roles, expired/tampered tokens, spoofed tenant headers).

## 7. Operational Verification

Verifies the baseline in [README.md](README.md#4-operational--non-functional-baseline):
- Liveness and readiness probes reflect real PostgreSQL availability (ready when DB up; not ready when DB unreachable).
- `X-Correlation-Id` is propagated from request -> logs -> `inventory_movements` -> response header (and generated when omitted).
- Error responses never leak SQL, stack traces, or internal class names.
- Structured logs exclude bearer tokens and database passwords.
- Application shuts down cleanly without leaving corrupt or partially committed transactions.

## 8. Observable Acceptance Criteria Checklist

`Inventory Service` is ready to exit Phase 4 (and proceed to Phase 5 real IdP wiring) only when **all** of the following are demonstrated with recorded test evidence:

- [ ] A successful reservation reduces `available_quantity` by the exact requested sum across all line items.
- [ ] Releasing an `ACTIVE` reservation restores the exact reserved quantity **once**; repeating the release without a replay key returns `409`.
- [ ] Committing an `ACTIVE` (non-expired) reservation decrements both `on_hand_quantity` and `reserved_quantity` consistently and records `RESERVATION_COMMITTED` movements.
- [ ] Expired reservations can **never** be committed or marked `RELEASED`—even before the scheduled cleanup sweep runs.
- [ ] Concurrent reservation tests (including multi-product reverse-order tests) produce zero overselling, zero partial holds, and handle any transient deadlock/serialization errors via clean rollback and bounded retry.
- [ ] Invalid stock adjustments (zero delta, negative balance, decrease below reserved) are rejected without altering persisted state.
- [ ] Replaying `inventory_movements` matches `inventory_balances` identically.
- [ ] Two tenants cannot read, modify, reserve, or infer the existence of each other's resources even when knowing exact UUIDs.
- [ ] Repeated or concurrent duplicate idempotent requests never create duplicate reservations or movements.
- [ ] Clean build and full test suite pass against real PostgreSQL with zero undisclosed skipped/mocked critical tests.
