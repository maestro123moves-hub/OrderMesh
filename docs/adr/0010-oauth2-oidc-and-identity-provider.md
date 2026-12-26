# ADR-0010: OAuth2/OIDC Authentication and Identity Provider Selection

- **Status:** Deferred (protocol proposed; identity provider selection deferred to security implementation phase)
- **Date:** 2026-12-26

## Context

OrderMesh needs authentication, role-based access control (RBAC), and a trusted source for `tenant_id` claims across all services. Building custom password hashing, session storage, MFA, and token signing is error-prone and violates secure-by-default engineering.

## Problem Being Solved

How should users and services authenticate, and how should identity provider tooling be selected without locking in heavy infrastructure prematurely?

## Options Considered

1. **Custom username/password + homegrown JWT service** — Rejected as high risk and unnecessary boilerplate.
2. **Self-hosted open-source OAuth2/OIDC provider (e.g., Keycloak)** — Full local control and Docker Compose self-containment, but significant JVM memory usage.
3. **Managed free-tier OAuth2/OIDC provider** — Zero local RAM overhead, but introduces external internet/account dependency and vendor lock-in concerns.

## Recommended Decision

Adopt **standards-based OAuth2 / OIDC with stateless JWT validation** at every business service (Spring Security Resource Server pattern). **Defer selecting a specific identity provider** (Keycloak vs. managed provider) until the security implementation phase.

## Technical Justification

Standard OAuth2/OIDC decouples business services from the identity provider: services only trust signed JWTs via standard issuer/JWKS discovery, validate signatures, audiences, expirations, roles, and extract `tenant_id` from a trusted claim. This aligns with **OWASP Top 10:2025 (A07:2025 – Authentication Failures)** and keeps the early `Inventory Service` focused on core domain behavior first.

## Advantages

- Eliminates risky custom credential and token-issuance code.
- Provider-agnostic services (can switch IdP by configuration).
- Enables independent JWT verification at every service (defense in depth).

## Disadvantages and Trade-offs

- Self-hosted Keycloak adds notable RAM and startup time to local Docker Compose (important for ARM laptops and free-tier VMs).
- Managed IdPs break purely offline local execution.
- Deferring the exact provider means security integration tests will use mocked/test JWTs initially until the IdP phase.

## Conditions Under Which the Decision Should Be Revisited

- When entering the security implementation phase (evaluate latest stable Keycloak memory footprint and ARM64 image support against free-tier managed alternatives).
- If machine-to-machine (client credentials) service auth or SSO federation requirements arise.
