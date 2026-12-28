# ADR-0013: Build Tool — Maven Versus Gradle

- **Status:** Accepted
- **Date:** 2026-12-26

## Context

OrderMesh will be built as a monorepo ([ADR-0001](0001-monorepo-versus-multiple-repositories.md)) containing up to four Java / Spring Boot services. Existing architecture docs informally mention Maven and Maven Wrapper, but no formal ADR recorded the decision.

## Problem Being Solved

Which build tool provides the best balance of Spring Boot integration, reproducible builds, wrapper support, CI simplicity, maintainability, and suitability for a single-developer Java backend portfolio project?

## Options Considered

1. **Apache Maven (with Maven Wrapper `./mvnw`)** — Declarative XML project model, strict lifecycle conventions, mature Spring Boot parent/BOM management, and first-class wrapper support.
2. **Gradle (with Gradle Wrapper `./gradlew`)** — Scriptable Groovy/Kotlin DSL, strong incremental build caching, flexible custom tasks.

## Recommended Decision

Use **Apache Maven with Maven Wrapper (`./mvnw`)** *(Proposed — awaiting human approval)*.

## Technical Justification

OrderMesh consists of standard Spring Boot services with conventional compile/test/package lifecycles—not custom polyglot build pipelines or hundreds of modules where Gradle's build cache pays off dramatically. Maven's declarative `pom.xml`, predictable lifecycle, seamless Spring Boot BOM integration, universal GitHub Actions support, and wide enterprise Java familiarity keep builds easy to inspect, review, and explain in interviews.

## Advantages

- Reproducible builds via committed Maven Wrapper (`mvnw`, `mvnw.cmd`, `.mvn/wrapper/`) without requiring a global Maven install.
- Highly readable, declarative dependency and plugin management familiar to nearly all Java backend engineers.
- Low cognitive overhead and minimal risk of fragile custom build scripts when using AI-assisted coding.
- Straightforward CI caching and per-service builds in a monorepo.

## Disadvantages and Trade-offs

- More verbose XML syntax than Gradle's Kotlin DSL.
- Slower incremental rebuilds than Gradle's build cache on very large multi-module repositories (minimal impact at 1–4 services).

## Conditions Under Which the Decision Should Be Revisited

- Repository grows to many modules where Maven clean/incremental build times become a real bottleneck.
- Custom build orchestration requirements exceed what standard Maven plugins handle cleanly.
