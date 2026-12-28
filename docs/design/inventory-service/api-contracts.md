# Inventory Service — REST API Contracts

> **Status:** Proposed — awaiting human review.
> Related docs: [README.md](README.md) | [domain-model.md](domain-model.md) | [reservation-lifecycle.md](reservation-lifecycle.md) | [concurrency-and-transactions.md](concurrency-and-transactions.md) | [security-and-tenancy.md](security-and-tenancy.md)

## 1. API Standards & Conventions

- **Base path & versioning:** URI path prefix `/api/v1`.
- **Content type:** `application/json` (UTF-8) for request and response bodies.
- **Identifiers:** `UUID` strings for all resource IDs (`productId`, `reservationId`, `movementId`).
- **Quantities:** Non-negative / signed whole integers (`long` / JSON integer). Never floating-point numbers.
- **Currency & price:** `unitPrice` as a fixed-precision decimal string or decimal number (non-negative, up to 4 fractional digits) paired with 3-letter uppercase ISO 4217 `currency` code (e.g., `"USD"`, `"INR"`).
- **Timestamps:** ISO-8601 UTC strings with `Z` suffix (e.g., `"2026-12-26T15:30:00Z"`).
- **Correlation ID:** Optional inbound `X-Correlation-Id` header; generated server-side if absent; echoed in every response.
- **Tenant scoping:** **Never** accepted as a path parameter, query parameter, header override, or request-body field. Derived strictly from the authenticated caller's verified JWT `tenant_id` claim.
- **Pagination:** Offset-based query parameters `page` (0-indexed, default `0`) and `size` (default `20`, max `100`). Paginated responses return:
  ```json
  {
    "items": [],
    "page": 0,
    "size": 20,
    "totalElements": 0,
    "totalPages": 0
  }
  ```
- **Filtering & sorting:** Whitelisted query parameters only (never pass raw field names to SQL). `sort` accepts `<field>,<asc|desc>` from an explicit per-endpoint allowlist.
- **Unknown fields / validation:** Validate required fields, bounds, formats, and duplicates before any DB mutation. Reject negative quantities, blank SKUs/names, and duplicate `productId` lines in reservations.

## 2. Role Summary

Defined canonically in [security-and-tenancy.md](security-and-tenancy.md#3-role-based-access-control-rbac):
- **`INVENTORY_READ`** — Read products, stock availability, movement history, and reservations.
- **`INVENTORY_WRITE`** — Create/update products, initialize/adjust stock, create/release/commit reservations.
- **`INVENTORY_ADMIN`** — All `INVENTORY_WRITE` capabilities plus archiving/status governance and privileged overrides where applicable.

## 3. Standard Error Response

All `4xx`/`5xx` responses use a consistent, non-leaking structure (RFC 9457-style problem payload):

```json
{
  "type": "https://ordermesh.example/problems/insufficient-stock",
  "timestamp": "2026-12-26T15:30:00Z",
  "status": 409,
  "error": "INSUFFICIENT_STOCK",
  "message": "Insufficient available stock for one or more requested products.",
  "path": "/api/v1/reservations",
  "correlationId": "f4c1b7b0-9c2a-4d7e-8e5a-2b1c9d0e4f12",
  "details": [
    {
      "field": "items[0].quantity",
      "code": "INSUFFICIENT_AVAILABLE",
      "message": "Requested 7, available 5"
    }
  ]
}
```

- **Canonical `409 Conflict` Problem Details types:** Every distinct conflict uses its own unique `type` URI and application `error` code so clients never rely on HTTP status alone:
  - `RESERVATION_EXPIRED` — `409 Conflict`, `type: "https://ordermesh.example/problems/reservation-expired"` (never `410` or `422`).
  - `IDEMPOTENCY_KEY_REUSED` — `409 Conflict`, `type: "https://ordermesh.example/problems/idempotency-key-reused"` (never `422`).
  - `INSUFFICIENT_STOCK` — `409 Conflict`, `type: "https://ordermesh.example/problems/insufficient-stock"`.
  - `VERSION_CONFLICT` — `409 Conflict`, `type: "https://ordermesh.example/problems/version-conflict"`.
- Foreign-tenant IDs return **`404 Not Found`** (identical to non-existent IDs) so callers cannot enumerate whether an identifier exists in another tenant.
- Never include SQL fragments, table names, class names, or stack traces.

## 4. Endpoint Summary

| Method | Path | Purpose | Role | `Idempotency-Key` |
| :--- | :--- | :--- | :--- | :---: |
| `POST` | `/api/v1/products` | Create product | `INVENTORY_WRITE` | Optional |
| `GET` | `/api/v1/products/{productId}` | Get product by ID | `INVENTORY_READ` | N/A |
| `GET` | `/api/v1/products` | List / filter products | `INVENTORY_READ` | N/A |
| `PATCH` | `/api/v1/products/{productId}` | Update product metadata/pricing | `INVENTORY_WRITE` | N/A |
| `PATCH` | `/api/v1/products/{productId}/status` | Change status (`ACTIVE`/`INACTIVE`/`ARCHIVED`) | `INVENTORY_ADMIN` | N/A |
| `POST` | `/api/v1/products/{productId}/inventory/initialize` | Initialize stock balance (once per product) | `INVENTORY_WRITE` | Required |
| `POST` | `/api/v1/products/{productId}/inventory/adjustments` | Adjust on-hand stock (`+/-` delta) | `INVENTORY_WRITE` | Required |
| `GET` | `/api/v1/products/{productId}/inventory` | Get stock balance & availability | `INVENTORY_READ` | N/A |
| `GET` | `/api/v1/products/{productId}/inventory/movements` | List product movement ledger | `INVENTORY_READ` | N/A |
| `POST` | `/api/v1/reservations` | Create multi-item reservation | `INVENTORY_WRITE` | Required |
| `GET` | `/api/v1/reservations/{reservationId}` | Get reservation & items | `INVENTORY_READ` | N/A |
| `POST` | `/api/v1/reservations/{reservationId}/release` | Explicitly release active reservation | `INVENTORY_WRITE` | Required |
| `POST` | `/api/v1/reservations/{reservationId}/commit` | Commit/consume active reservation | `INVENTORY_WRITE` | Required |

## 5. Detailed Endpoint Contracts

### 5.1 Product Endpoints

- **`POST /api/v1/products`** — Create a new product in caller's tenant (`ACTIVE` initially).
  - **Request:** `{ "sku": "LAPTOP-14", "name": "14-inch Laptop", "description": "...", "unitPrice": "999.99", "currency": "USD", "attributes": { "color": "silver" } }`
  - **Response (`201 Created`):** Product representation (`id`, `sku`, `name`, `description`, `unitPrice`, `currency`, `attributes`, `status`, `version`, `createdAt`, `updatedAt`). `Location` header set.
  - **Errors:** `400` validation failure (blank SKU/name, negative price, invalid currency); `401`/`403`; `409` duplicate SKU within tenant.

- **`GET /api/v1/products/{productId}`** — Retrieve single product within caller's tenant.
  - **Response (`200 OK`):** Product representation.
  - **Errors:** `400` malformed UUID; `401`/`403`; `404` not found or belongs to another tenant.

- **`GET /api/v1/products`** — Paginated listing within caller's tenant.
  - **Query params:** `status` (`ACTIVE`/`INACTIVE`/`ARCHIVED`), `sku` (exact match), `search` (name substring), `page`, `size`, `sort` (`createdAt`, `name`, `sku`, `unitPrice`).
  - **Response (`200 OK`):** Paginated list of product representations.
  - **Errors:** `400` invalid filter/sort/pagination; `401`/`403`.

- **`PATCH /api/v1/products/{productId}`** — Update mutable fields (`name`, `description`, `unitPrice`, `currency`, `attributes`). Requires `version` for optimistic concurrency. `sku` and `tenant_id` are immutable and rejected if supplied with different values / ignored via strict DTOs.
  - **Request:** `{ "version": 0, "name": "Updated Name", "unitPrice": "1049.00", "currency": "USD", "attributes": { "color": "space-gray" } }`
  - **Response (`200 OK`):** Updated product representation with incremented `version`.
  - **Errors:** `400` validation failure; `401`/`403`; `404` not found / cross-tenant; `409` optimistic lock version mismatch (`VERSION_CONFLICT`).

- **`PATCH /api/v1/products/{productId}/status`** — Transition product status.
  - **Request:** `{ "status": "ARCHIVED", "version": 1 }`
  - **Response (`200 OK`):** Updated product representation.
  - **Errors:** `400` invalid status; `401`/`403`; `404`; `409` version mismatch or cannot archive while `on_hand_quantity > 0` or `ACTIVE` reservations exist.

### 5.2 Inventory Endpoints

- **`POST /api/v1/products/{productId}/inventory/initialize`** — Initialize stock balance once for a tenant-owned product. Requires `Idempotency-Key`.
  - **Request:** `{ "initialQuantity": 100, "note": "Opening balance" }` (`initialQuantity >= 0`).
  - **Response (`201 Created`):** `{ "productId": "...", "onHandQuantity": 100, "reservedQuantity": 0, "availableQuantity": 100, "updatedAt": "..." }`.
  - **Errors:** `400` negative quantity / missing `Idempotency-Key`; `401`/`403`; `404` product not found / cross-tenant; `409` already initialized or product `ARCHIVED` or idempotency payload mismatch.

- **`POST /api/v1/products/{productId}/inventory/adjustments`** — Apply a non-zero signed delta to `on_hand_quantity`. Requires `Idempotency-Key`.
  - **Request:** `{ "quantityDelta": -5, "reason": "DAMAGED", "referenceId": "ADJ-1002", "note": "Broken during handling" }` (`reason` from controlled set: `RESTOCK`, `DAMAGED`, `SHRINKAGE`, `RETURN_RECEIVED`, `CYCLE_COUNT_CORRECTION`, `MANUAL_CORRECTION`).
  - **Response (`200 OK`):** Updated balance (`productId`, `onHandQuantity`, `reservedQuantity`, `availableQuantity`, `updatedAt`) + `movementId`.
  - **Errors:** `400` zero delta / invalid reason / missing `Idempotency-Key`; `401`/`403`; `404` product/balance not found / cross-tenant; `409` decrease would make `onHandQuantity < reservedQuantity`, product `ARCHIVED` (for increases), or idempotency mismatch.

- **`GET /api/v1/products/{productId}/inventory`** — Query current stock balance and derived `availableQuantity` within caller's tenant.
  - **Response (`200 OK`):** `{ "productId": "...", "onHandQuantity": 100, "reservedQuantity": 10, "availableQuantity": 90, "updatedAt": "..." }`.
  - **Errors:** `400`; `401`/`403`; `404` not found / cross-tenant / uninitialized.

- **`GET /api/v1/products/{productId}/inventory/movements`** — Paginated append-only movement history for a product.
  - **Query params:** `movementType`, `from`, `to` (UTC timestamps), `page`, `size`.
  - **Response (`200 OK`):** Paginated list of movements (`id`, `movementType`, `onHandDelta`, `reservedDelta`, `onHandAfter`, `reservedAfter`, `reason`, `referenceType`, `referenceId`, `actorSubject`, `correlationId`, `createdAt`).
  - **Errors:** `400`; `401`/`403`; `404` product not found / cross-tenant.

### 5.3 Reservation Endpoints

- **`POST /api/v1/reservations`** — Atomically reserve 1..N distinct products (all-or-nothing). Requires `Idempotency-Key`.
  - **Request:** `{ "referenceId": "ORD-12345", "ttlSeconds": 900, "items": [ { "productId": "...", "quantity": 2 } ] }` (`referenceId` and `ttlSeconds` optional; server clamps `ttlSeconds` to configured min/max).
  - **Response (`201 Created`):** `{ "id": "...", "referenceId": "ORD-12345", "status": "ACTIVE", "expiresAt": "...", "items": [ { "productId": "...", "quantity": 2 } ], "createdAt": "...", "updatedAt": "..." }`. `Location` header set.
  - **Errors:** `400` empty items / duplicate `productId` / non-positive quantity / missing `Idempotency-Key`; `401`/`403`; `404` any product missing or belongs to another tenant; `409` any product inactive/archived, insufficient available stock (`INSUFFICIENT_STOCK` with item-level details), or idempotency mismatch.

- **`GET /api/v1/reservations/{reservationId}`** — Retrieve reservation header and items within caller's tenant.
  - **Response (`200 OK`):** Reservation representation.
  - **Errors:** `400`; `401`/`403`; `404` not found / cross-tenant.

- **`POST /api/v1/reservations/{reservationId}/release`** — Release an `ACTIVE` (non-expired) reservation, restoring reserved quantity to available stock. Requires `Idempotency-Key`.
  - **Response (`200 OK`):** Updated reservation representation (`status: "RELEASED"`, `terminalAt` populated).
  - **Errors:** `400` missing `Idempotency-Key`; `401`/`403`; `404` not found / cross-tenant; `409` reservation expired (`RESERVATION_EXPIRED`, lazily transitioned to `EXPIRED`), already in another terminal state (without matching replay key), or idempotency mismatch.

- **`POST /api/v1/reservations/{reservationId}/commit`** — Consume an `ACTIVE` (non-expired) reservation, decrementing both `on_hand_quantity` and `reserved_quantity`. Requires `Idempotency-Key`.
  - **Response (`200 OK`):** Updated reservation representation (`status: "COMMITTED"`, `terminalAt` populated).
  - **Errors:** `400` missing `Idempotency-Key`; `401`/`403`; `404` not found / cross-tenant; `409` reservation expired (`RESERVATION_EXPIRED`, lazily transitioned to `EXPIRED`), already in another terminal state, or idempotency mismatch.

## 6. Idempotency HTTP Contract

*Canonical owner of HTTP idempotency semantics. Persistence schema lives in [data-model.md](data-model.md#36-idempotency_records); transactional atomicity and concurrent duplicate races live in [concurrency-and-transactions.md](concurrency-and-transactions.md#5-idempotency--transactional-guarantees).*

- **HTTP method caveat:** `POST` operations are not inherently idempotent, and no mutation is treated as replay-safe merely because of its HTTP verb.
- **Header:** `Idempotency-Key: <opaque-string>` (non-blank, max 128 chars, printable ASCII recommended). Required on:
  - `POST /api/v1/products/{productId}/inventory/initialize`
  - `POST /api/v1/products/{productId}/inventory/adjustments`
  - `POST /api/v1/reservations`
  - `POST /api/v1/reservations/{reservationId}/release`
  - `POST /api/v1/reservations/{reservationId}/commit`
- **Scope:** Strictly scoped to **`(tenant_id, operation, idempotency_key)`**. Two tenants or two distinct operations using the same key never collide.
- **Payload association:** The service computes a SHA-256 hash (`request_hash`) over the canonicalized request body plus relevant path resource ID (e.g., `productId` or `reservationId`).
- **Existing-record precedence:** If a matching completed idempotency record already exists for `(tenant_id, operation, idempotency_key)` and `request_hash`, it is **replayed before checking current reservation state** (never overwritten by a newer terminal-state response).
- **Same key + same payload (replay):** Returns the **stored original HTTP status code and response body** (`Idempotent-Replayed: true` response header included for observability), without re-executing business mutations or inserting duplicate movements/reservations.
- **Same key + different payload:** Rejected with **`409 Conflict`**, Problem Details `type: "https://ordermesh.example/problems/idempotency-key-reused"`, and application error code **`IDEMPOTENCY_KEY_REUSED`** to prevent silent accidental reuse.
- **Lazy expiry vs. already-expired by sweeper:**
  - **Client request triggers lazy expiry (Case A):** Because this request commits the `EXPIRED` state mutation, its completed `409 RESERVATION_EXPIRED` response is stored in `idempotency_records`. Identical retries replay that original `409` with `Idempotent-Replayed: true`.
  - **Sweeper already expired the reservation before the first client request (Case B):** No mutation occurs and **no** new idempotency record is stored. The response is a fresh `409 RESERVATION_EXPIRED` **without** `Idempotent-Replayed: true`, and retries also return a fresh `409`.
- **Failed transactions (rolled back before commit):** No idempotency record is stored; the caller may fix or retry cleanly with the same key.
- **Retention / expiry:** Stored keys remain replayable until `expires_at` (configurable TTL, e.g., 24h concept — exact default awaiting review). Once expired and purged, a reused key is treated as a brand-new request.
