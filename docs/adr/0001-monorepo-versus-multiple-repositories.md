# ADR-0001: Monorepo Versus Multiple Repositories

- **Status:** Accepted
- **Date:** 2026-12-26

## Context

OrderMesh will eventually consist of up to four deployable applications (`Inventory Service`, `Order Service`, `Payment Service`, `API Gateway`), plus shared documentation, local Docker Compose orchestration, and eventual contract tests. It is built and maintained by a single developer for a GitHub portfolio.

## Problem Being Solved

How should source code, architecture documentation, and local orchestration files be organized to minimize coordination friction while keeping service boundaries clean?

## Options Considered

1. **Monorepo** — One Git repository containing all services, docs, and local orchestration.
2. **Polyrepo (Multiple Repositories)** — A separate Git repository per service plus a repo for docs/orchestration.

## Recommended Decision

Use a **Monorepo**.

## Technical Justification

A single developer gains no organizational isolation benefit from splitting services across multiple repositories. A monorepo enables atomic cross-service changes (especially when evolving event contracts or documentation), simplified CI, one-clone local startup, and easier portfolio discovery on GitHub.

## Advantages

- Single clone and unified local Docker Compose experience.
- Atomic commits across docs, contracts, and services.
- Easier refactoring and code review of cross-service workflows.
- Better visibility for portfolio reviewers.

## Disadvantages and Trade-offs

- Discipline is required to avoid accidental compile-time coupling between services (each service must remain independently buildable).
- CI pipelines should eventually path-filter builds so unrelated changes do not rebuild every service.

## Conditions Under Which the Decision Should Be Revisited

- Multiple independent teams take ownership of different services with separate release governance.
- Repository size, build times, or access-control requirements justify separate repositories.
