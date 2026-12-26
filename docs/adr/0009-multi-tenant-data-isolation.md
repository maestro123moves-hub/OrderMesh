# ADR-0009: Multi-Tenant Data Isolation

- **Status:** Proposed
- **Date:** 2026-12-26

## Context

OrderMesh is designed to support multiple organisations sharing the same platform instance. One tenant must never be able to read, modify, reserve, or infer the existence of another tenant's data.

## Problem Being Solved

Which multi-tenancy model balances strong data isolation, security rigor, migration simplicity, and local/free-tier feasibility?

## Options Considered

1. **Database-per-tenant** — Separate physical/logical database per organisation.
2. **Schema-per-tenant** — Separate PostgreSQL schema per organisation inside one database.
3. **Shared-database, shared-schema with `tenant_id`** — All tenants share tables; every tenant-owned row carries a `tenant_id` discriminator enforced at every service and data-access layer.

## Recommended Decision

Use **shared-database, shared-schema with `tenant_id`**, enforced independently inside every business service using trusted JWT claims—not solely at the API Gateway.

## Technical Justification

Database-per-tenant and schema-per-tenant multiply connection pools, migration orchestration, and operational complexity far beyond what a single-developer platform needs. Shared-database, shared-schema keeps schema evolution and testing straightforward while letting us demonstrate real application-security engineering aligned with **OWASP Top 10:2025 (A01:2025 – Broken Access Control)** and **OWASP ASVS v5.0.0**.

PostgreSQL Row-Level Security (RLS) will be evaluated during implementation as an optional defense-in-depth layer beneath application-level scoping.

## Advantages

- Single migration path and simple connection pooling per service.
- Straightforward cross-tenant negative integration testing.
- Low memory overhead in local Docker Compose.

## Disadvantages and Trade-offs

- Higher risk of accidental cross-tenant data leak if a query omits `tenant_id` (mitigated via repository/query design, code review, automated cross-tenant tests, and optional RLS).
- Noisy-neighbor database resource contention across tenants (acceptable at portfolio scale).
- Per-tenant backup/restore requires row-level export logic rather than a single DB dump.

## Conditions Under Which the Decision Should Be Revisited

- Enterprise/regulatory requirements mandate physical database or encryption-key isolation per tenant.
- Large tenants create measurable resource contention affecting other tenants.
