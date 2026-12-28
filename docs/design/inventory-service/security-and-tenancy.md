# Inventory Service — Security & Multi-Tenancy

> **Status:** Proposed — awaiting human review.
> Related docs: [README.md](README.md) | [data-model.md](data-model.md) | [api-contracts.md](api-contracts.md) | [testing-strategy.md](testing-strategy.md) | [ADR-0009](../../adr/0009-multi-tenant-data-isolation.md) | [ADR-0010](../../adr/0010-oauth2-oidc-and-identity-provider.md)

## 1. Authentication Expectations & Identity Provider Timing

- Every business endpoint under `/api/v1/**` requires an authenticated caller presenting a valid Bearer JWT. Only minimal health/liveness/readiness probes (exposing no sensitive data) may remain unauthenticated.
- **Identity Provider selection is deferred** (ADR-0010). Do **not** choose or embed a real IdP in Phases 1–4.
- **Early security harness (Phase 3):** Configure `Inventory Service` as a stateless OAuth2 Resource Server validating signed JWTs. Use controlled, locally generated test JWTs (signed by a test key pair) in automated tests and local dev profiles so all authentication, RBAC, and tenant-isolation logic is real from day one.
- **Later IdP wiring (Phase 5):** Switching from test JWTs to the selected OAuth2/OIDC provider should be a configuration change (issuer URI / JWKS endpoint / claim mapping), not a code rewrite.

## 2. JWT Validation Responsibilities

Every incoming JWT must be independently validated by `Inventory Service`—never relying solely on a future `API Gateway`:

1. **Signature verification** against trusted JWKS / configured public key (reject unsigned `alg: none` or unexpected algorithms).
2. **Issuer (`iss`) & audience (`aud`) validation** matching configured service expectations.
3. **Time claims:** Reject expired (`exp`) or not-yet-valid (`nbf`) tokens (with minimal bounded clock skew).
4. **Required claims:** Reject tokens missing a valid non-blank subject (`sub`) or trusted tenant claim (`tenant_id`).
5. **Statelessness:** No server-side HTTP session state; CSRF protection disabled only because authentication is strictly stateless Bearer-token based (not cookies).

## 3. Role-Based Access Control (RBAC)

| Role | Permitted Capabilities |
| :--- | :--- |
| **`INVENTORY_READ`** | Read products, product listings, inventory balances, movement history, and reservations within own tenant. |
| **`INVENTORY_WRITE`** | All `INVENTORY_READ` permissions plus creating/updating products, initializing/adjusting stock, and creating/releasing/committing reservations. |
| **`INVENTORY_ADMIN`** | All `INVENTORY_WRITE` permissions plus changing product status (`ACTIVE`/`INACTIVE`/`ARCHIVED`) and future tenant-admin operations. |

- Default-deny policy: any endpoint without an explicit authorization rule denies access.
- Role hierarchy (e.g., `INVENTORY_ADMIN` implies `INVENTORY_WRITE` implies `INVENTORY_READ`) is enforced centrally in security configuration and verified with negative tests.

## 4. Trusted Tenant Isolation & IDOR Prevention

Per [ADR-0009](../../adr/0009-multi-tenant-data-isolation.md), `Inventory Service` uses **shared-database, shared-schema** multi-tenancy with `tenant_id` defense in depth:

1. **Trusted source only:** Extract `tenant_id` exclusively from the verified JWT claim and place it into an immutable request-scoped security context.
2. **Ignore/reject client overrides:** Request bodies, path variables, query parameters, and custom headers (`X-Tenant-Id`, etc.) can **never** supply or override `tenant_id`.
3. **Service-level enforcement:** Every repository lookup, list, update, lock, and movement query includes `tenant_id` in its `WHERE` predicate—even after `API Gateway` is added in Phase 9.
4. **Composite foreign-key guarantee:** Database schema uses `(tenant_id, id)` composite foreign keys (see [data-model.md](data-model.md#4-multi-tenancy--row-level-security-rls-evaluation)) so cross-tenant links cannot be persisted even on a coding mistake.
5. **IDOR protection:** Looking up a foreign tenant's `productId` or `reservationId` returns **`404 Not Found`** (identical to a non-existent ID), preventing attackers from enumerating valid IDs across tenants.
6. **Immutable ownership:** `tenant_id` cannot be changed through product updates.
7. **Idempotency isolation:** `Idempotency-Key` values are scoped by `(tenant_id, operation, idempotency_key)` so one tenant cannot probe or replay another tenant's responses.
8. **Optional PostgreSQL RLS:** Evaluated during Phase 5 security hardening as an extra safety net behind application scoping.

## 5. Input Validation & Secure Error Handling

- Validate all inputs at the API boundary with explicit allowlists (sorting fields, adjustment reasons, statuses, currency codes, bounded `page`/`size`, non-blank strings, positive reservation quantities, bounded `Idempotency-Key` length, reasonable `JSONB` payload size/depth limits).
- Reject duplicate `productId` lines in reservation requests.
- Return consistent, non-leaking problem payloads defined in [api-contracts.md](api-contracts.md#3-standard-error-response).
- Never expose SQL errors, stack traces, internal UUID generation details, JWT payloads, or configuration values in error responses.

## 6. Configuration & Secrets Management

- Never hardcode database passwords, signing keys, JWT secrets, or test credentials in source code or committed config files.
- Provide non-secret configuration templates only (e.g., `.env.example`), while ignoring local `.env` and `application-local.*` files via root `.gitignore`.
- Use least-privilege PostgreSQL credentials for runtime traffic (distinct from any admin/migration role).
- Test-only signing keys (if committed under test resources) must be clearly labeled test fixtures and never reused outside automated tests.

## 7. Audit Logging

Security-relevant and stock-changing actions must be auditable:
- **Business/stock audit:** `inventory_movements` records `tenant_id`, `product_id`, `movement_type`, deltas, post-change balances, `reason`, `reference_id`, `actor_subject`, `correlation_id`, and UTC timestamp.
- **Security event logs:** Emit structured logs for authentication failures, authorization denials (`403`), cross-tenant not-found probes (carefully rate-limited/non-leaking), idempotency key payload mismatches, and status changes. Never log Bearer tokens, private keys, or raw secret values.

## 8. Required Negative Security Tests

*(Detailed execution approach in [testing-strategy.md](testing-strategy.md).)*

1. **Tenant A cannot retrieve Tenant B's product** (even knowing Tenant B's exact `productId`) -> `404 Not Found`.
2. **Tenant A cannot list Tenant B's products or inventory movements** -> Tenant B records absent.
3. **Tenant A cannot initialize or modify Tenant B's inventory** -> `404 Not Found`, balance unchanged.
4. **Tenant A cannot reserve, view, release, or commit Tenant B's product/reservation** -> `404 Not Found`, zero stock change.
5. **Client-supplied tenant override ignored/rejected** (e.g., Tenant A JWT + `X-Tenant-Id: tenant-b` header or body field) -> scoped strictly to Tenant A.
6. **Tenant A cannot replay Tenant B's `Idempotency-Key`** -> isolated by `tenant_id`.
7. **User with `INVENTORY_READ` cannot adjust stock, create products, or reserve stock** -> `403 Forbidden`.
8. **User with `INVENTORY_WRITE` cannot archive/change product status** -> `403 Forbidden`.
9. **Missing, malformed, expired, wrong-issuer, wrong-audience, or tampered JWT** -> `401 Unauthorized`.
10. **Guessed identifier probe** returns indistinguishable `404 Not Found` (no information leak).

## 9. OWASP Standards Alignment

Design controls map directly to **OWASP Top 10:2025** and **OWASP ASVS v5.0.0** (verified in Phase 0; see [data-and-tenancy.md](../../architecture/data-and-tenancy.md#5-security-standards-alignment)):

- **A01:2025 – Broken Access Control:** Tenant-scoped queries, composite FKs, RBAC, IDOR `404` masking, service-level enforcement.
- **A02:2025 – Security Misconfiguration:** Default-deny auth, externalized secrets, non-public diagnostics, safe headers.
- **A04:2025 – Cryptographic Failures:** Strong signature verification, no hardcoded keys/passwords, least-privilege DB creds.
- **A05:2025 – Injection:** Parameterized queries, whitelisted sort/filter fields, bounded `JSONB` input.
- **A06:2025 – Insecure Design:** Atomic reservations, immutable movement ledger, server-side `tenant_id` derivation.
- **A07:2025 – Authentication Failures:** Standards-based OAuth2/OIDC JWT validation (no custom auth).
- **A09:2025 – Security Logging & Alerting Failures:** Structured audit logs with correlation IDs and actor subjects.
- **A10:2025 – Mishandling of Exceptional Conditions:** Non-leaking error payloads, fail-fast timeouts, atomic rollback on exceptions.

*OrderMesh uses these standards as engineering verification guidance and makes **no** claim of official OWASP certification.*
