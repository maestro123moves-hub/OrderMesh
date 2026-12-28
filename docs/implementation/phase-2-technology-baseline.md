# OrderMesh — Phase 2 Technology Baseline & Preparation

- **Verification Date:** `2026-12-29`
- **Status:** **Proposed — awaiting human approval** (Preparation only; no application code, build files, wrappers, migrations, or containers exist yet.)

## 1. Purpose & Scope

This document closes the targeted **Phase 1 (`Inventory Service`)** design review, records the two newly proposed tooling ADRs ([ADR-0013](../adr/0013-build-tool-maven-versus-gradle.md), [ADR-0014](../adr/0014-database-migration-tool-flyway-versus-liquibase.md)), consolidates remaining open design decisions, documents a verified technology compatibility baseline, and provides a macOS developer setup checklist for **Phase 2**.

## 2. Phase 1 Targeted Review Findings

| Area | Finding | Severity |
| :--- | :--- | :---: |
| **Deadlock wording** | Design docs previously claimed deterministic ascending `product_id` lock ordering "eliminates deadlocks" / "never deadlock" / "cannot form a lock-wait cycle." In PostgreSQL, deadlocks can still occur (FK share locks, cleanup queries, query plans). | Medium |
| **Release-after-expiry gap** | `reservation-lifecycle.md` and `api-contracts.md` defined lazy expiry on **commit**, but did not explicitly specify behaviour when **`release`** arrives after `expires_at` and before scheduled cleanup runs. | Medium |
| **Quantity semantics** | `available_quantity = on_hand_quantity - reserved_quantity` was consistent; `committed_quantity` could be made even clearer as a historical reporting metric derived from `inventory_movements` (not a balance column). | Low |
| **Idempotency data minimization** | `data-model.md` lacked an explicit rule prohibiting tokens/secrets/sensitive personal data inside `idempotency_records.response_body`. | Low |
| **`tenant_id` assumption clarity** | `VARCHAR(64)` should be explicitly labeled a proposed assumption awaiting Phase 5 IdP claim-format confirmation (preventing unsafe conversions/truncation). | Low |
| **Product/pricing/SKU boundaries** | Consistent with [system-overview.md](../architecture/system-overview.md) and [service-boundaries.md](../architecture/service-boundaries.md); immutable SKU after initialization is intentional and justified. | Confirmed |
| **Lock hierarchy consistency** | All operations touching both `reservations` and `inventory_balances` lock `reservations` first, then `inventory_balances` in ascending `product_id` order. | Confirmed |

## 3. Corrections Made to Phase 1 & Phase 2A.1 Design Documents

1. **[concurrency-and-transactions.md](../design/inventory-service/concurrency-and-transactions.md):** Replaced overstated deadlock-elimination language with accurate wording; added `SQLSTATE 40P01` / `40001` rollback + bounded retry; added **global lock hierarchy** (`pg_advisory_xact_lock` -> `reservations FOR UPDATE` -> `products FOR SHARE/FOR UPDATE` -> `inventory_balances FOR UPDATE`); replaced post-work idempotency check with evaluated advisory-lock vs. atomic-claim design (including PostgreSQL `23505` transaction-abort caveats); switched final expiry checks to **`clock_timestamp()`** with typed-outcome safe HTTP `409` commit boundary.
2. **[reservation-lifecycle.md](../design/inventory-service/reservation-lifecycle.md):** Defined `RELEASE` when `clock_timestamp() >= expires_at` as lazy expiry -> `EXPIRED` (`409 RESERVATION_EXPIRED`); aligned sweeper and lazy-expiry guards to `clock_timestamp()` after acquiring locks; softened deadlock wording.
3. **[api-contracts.md](../design/inventory-service/api-contracts.md):** Canonicalized distinct `409 Conflict` Problem Details `type` URIs and error codes for `RESERVATION_EXPIRED` and `IDEMPOTENCY_KEY_REUSED` (removed alternative `410`/`422` wording); aligned `RELEASE` contract with lazy expiry.
4. **[domain-model.md](../design/inventory-service/domain-model.md):** Explicitly labeled `committed_quantity` as a historical reporting metric derived from `inventory_movements`, not an independently maintained balance column.
5. **[data-model.md](../design/inventory-service/data-model.md):** Labeled `tenant_id VARCHAR(64)` as a proposed assumption pending Phase 5 IdP claim validation; added data-minimization rules and `NOT NULL` note for `idempotency_records`.
6. **[testing-strategy.md](../design/inventory-service/testing-strategy.md):** Added real-PostgreSQL tests for concurrent duplicate scarce-stock idempotency (`10` available, two identical `7`-unit requests), `clock_timestamp()` lock-wait expiry boundary (commit & release, before & after sweep), lazy-expiry commit persistence on `409`, product-status concurrency races (`ACTIVE->INACTIVE`, archive vs. increase, status vs. init), and updated migration wording to reference proposed ADR-0014.
7. **Stale docs refreshed:** Updated `docs/design/inventory-service/README.md`, `docs/roadmap/development-roadmap.md`, `docs/adr/0012-optional-cloud-deployment-strategy.md` (`local-first confirmed` -> `local-first proposed`), and `PROJECT_STATUS.md`. Root `README.md` remained untouched.

## 4. Build Tool Decision Summary (Maven vs. Gradle)

See [ADR-0013](../adr/0013-build-tool-maven-versus-gradle.md) *(Proposed — awaiting human review)*.
- **Recommendation:** **Apache Maven with Maven Wrapper (`./mvnw`)**.
- **Rationale:** Declarative `pom.xml`, strong Spring Boot BOM support, reproducible wrapper builds, broad enterprise familiarity, lower custom-script fragility for AI-assisted development, and clean fit for a 1–4 service monorepo.

## 5. Database Migration Tool Decision Summary (Flyway vs. Liquibase)

See [ADR-0014](../adr/0014-database-migration-tool-flyway-versus-liquibase.md) *(Proposed — awaiting human review)*.
- **Recommendation:** **Flyway (OSS)** with SQL-first versioned migrations.
- **Rationale:** OrderMesh standardizes on PostgreSQL ([ADR-0004](../adr/0004-postgresql-versus-mongodb-versus-polyglot-persistence.md)) and leverages `JSONB`, partial indexes, and composite FKs. SQL-first migrations make exact DDL directly reviewable and pair cleanly with Spring Boot and Testcontainers.

## 6. Open Design Decisions Register

| Decision | Current Proposed Approach | Alternatives | Recommendation | Reasoning & Trade-offs | Blocks Phase 2? |
| :--- | :--- | :--- | :--- | :--- | :---: |
| **`tenant_id` representation** | `VARCHAR(64)` | `UUID` | Keep `VARCHAR(64)` as configurable/proposed assumption | Accommodates UUIDs, opaque IDs, or slugs from the future OIDC IdP without unsafe conversions; re-verify length in Phase 5 | Yes (schema) |
| **Initial reservation TTL** | Configurable (not hardcoded) | Fixed short/long TTL | Default **15 minutes** (configurable min/max clamp) | Balances realistic checkout window against holding scarce stock too long; *operational default, not a fixed business rule* | No (Phase 4) |
| **Expiration sweep interval** | Configurable scheduled poll | Longer/shorter interval | Default **60 seconds** (bounded batch, `SKIP LOCKED`) | Low DB load while lazy expiry on commit/release guarantees strict correctness immediately after `expires_at` | No (Phase 4) |
| **Idempotency retention period** | Configurable TTL cleanup | Shorter (e.g., 1h) / longer (7d) | Default **24 hours** (configurable) | Covers client/network retries without unbounded `JSONB` growth; purge expired rows periodically | No (Phase 4) |
| **Inventory concurrency strategy** | `SELECT ... FOR UPDATE` sorted by `product_id` (ADR-0008) | Conditional `UPDATE` | Keep `SELECT ... FOR UPDATE` + DB `CHECK` constraints + bounded deadlock retry | Cleanest multi-item diagnostics and exact movement ledger snapshots; revisit conditional `UPDATE` if Phase 11 shows hot-SKU bottlenecks | Yes (Phase 4) |
| **PostgreSQL RLS timing** | Optional defense-in-depth | Enable from Phase 2 | Evaluate in **Phase 5** security hardening | Avoids connection-context/sweeper complexity early while composite FKs + mandatory `tenant_id` predicates + negative tests protect Phases 2–4 | No (Phase 5) |
| **Identity Provider selection** | Deferred (ADR-0010) | Keycloak vs. managed free-tier OIDC | Decide in **Phase 5**; use test JWTs in Phase 3 | Keeps early domain work unblocked while validating real JWT/RBAC/tenant logic from day one | No (Phase 5) |

## 7. Execution Environment vs. Developer Workstation

### A. Antigravity Execution Environment *(Actually Inspected `2026-12-29`)*

Commands executed inside Antigravity's sandboxed shell on this host:
- **OS / Kernel:** macOS `26.4` (`BuildVersion 25E246`), Darwin `25.4.0` (`RELEASE_ARM64_T8142`)
- **CPU Architecture:** `arm64` (Apple Silicon)
- **Git:** `git version 2.50.1 (Apple Git-155)`
- **Java (`java -version`):** Not found in sandbox environment (`Unable to locate a Java Runtime`)
- **Docker / Compose (`docker version`, `docker compose version`):** Blocked by sandbox (`operation not permitted: docker`)
- **Homebrew (`brew`):** Not found in sandbox `PATH`

### B. Developer Workstation *(Requires Developer-Side Verification)*

Because Antigravity executes inside a sandbox that blocks Docker and may restrict host `PATH`/installations, **the above results are not assumed to represent the developer's full workstation state**. Run these commands directly in your local Terminal before Phase 2:

```bash
sw_vers && uname -m
git --version
java -version
docker version && docker compose version
```

---

## 8. Verified Technology Compatibility Matrix

*Dynamically researched via live official sources on `2026-12-29`. Recommendations below remain **Proposed — awaiting human approval**.*

| Component | Recommended Version / Line | Support Status | Compatibility & Rationale | Official Source URL | Verification Status |
| :--- | :--- | :--- | :--- | :--- | :---: |
| **Java JDK (LTS)** | **Eclipse Temurin Java 21 LTS** *(alt: Java 25 LTS)* | Active LTS (quarterly security updates) | Both Java 21 and 25 are supported by Spring Boot 4.x. Java 21 LTS offers maximal ecosystem maturity; Java 25 LTS is a strong alternative if newer JVM features are desired. | [adoptium.net](https://adoptium.net/) | **Verified (line)**; exact patch verified at install time |
| **Spring Boot** | **Spring Boot `4.2.1`** *(released Dec 17, 2026; supersedes `4.2.0`)* | Actively supported (free OSS EOL **Dec 31, 2027**; fixes CVE-2026-59463/59464/59465/59466) | Supports Java 17–27; built on Spring Framework 7.1. Note: `RestTemplate`/`TestRestTemplate` deprecated in favor of `RestClient`/`RestTestClient`. | [spring.io/blog](https://spring.io/projects/spring-boot) / [4.2.1 BOM](https://repo1.maven.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.1/spring-boot-dependencies-4.2.1.pom) | **Verified (`4.2.1` release)**; exact BOM-managed sub-versions **Requires manual verification** |
| **Apache Maven / Wrapper** | Maven **3.9.16**, Wrapper **3.3.4** | Active GA | Pinned in repo via `./mvnw` in Phase 2 (global Maven optional). | [maven.apache.org](https://maven.apache.org/) | **Verified** |
| **PostgreSQL** | **PostgreSQL `17.12`** or **`18.7`** *(also evaluated: newly released **`19.0`**)* | PG 17.12 EOL **Nov 8, 2029**; PG 18.7 EOL **Nov 14, 2030**; PG 19.0 launched **Nov 19, 2026** *(minor cadence moves to every 2 months starting Feb 2027)* | Recommend **PG 17.12** or **PG 18.7** over brand-new **PG 19.0** for initial stability across JDBC, Flyway, and Testcontainers. PG 19.0 is noted for completeness (`REPACK (CONCURRENTLY)`, etc.), but not yet preferred for Day-1 portfolio baseline. | [postgresql.org/support/versioning](https://www.postgresql.org/support/versioning/) | **Verified (major/minor & lifecycle)** |
| **Flyway** | **BOM-managed by Spring Boot `4.2.1`** *(no explicit override)* | Active OSS | Modular coordinates: `org.springframework.boot:spring-boot-starter-flyway` + `org.flywaydb:flyway-database-postgresql`. | [4.2.1 BOM](https://repo1.maven.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.1/spring-boot-dependencies-4.2.1.pom) | Coordinates verified; exact BOM property **Requires manual verification** |
| **PostgreSQL JDBC Driver** | **BOM-managed by Spring Boot `4.2.1`** *(no explicit override)* | Active OSS | `org.postgresql:postgresql` (`runtime` scope). | [4.2.1 BOM](https://repo1.maven.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.1/spring-boot-dependencies-4.2.1.pom) | Coordinate verified; exact BOM property **Requires manual verification** |
| **JUnit Jupiter** | **BOM-managed by Spring Boot `4.2.1`** *(standalone JUnit `6.1.3`)* | Active OSS | Included via `spring-boot-starter-test`. | [junit.org](https://junit.org/) / [4.2.1 BOM](https://repo1.maven.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.1/spring-boot-dependencies-4.2.1.pom) | Exact BOM property **Requires manual verification** |
| **Testcontainers (Java)** | **BOM-managed by Spring Boot `4.2.1`** *(standalone `2.0.5` drops JUnit 4)* | Active 2.x | Modular coordinates: `org.springframework.boot:spring-boot-testcontainers`, `org.testcontainers:testcontainers-postgresql`, `org.testcontainers:testcontainers-junit-jupiter`. | [java.testcontainers.org](https://java.testcontainers.org/) / [4.2.1 BOM](https://repo1.maven.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.1/spring-boot-dependencies-4.2.1.pom) | Coordinates verified; exact BOM property **Requires manual verification** |
| **Docker Desktop / Compose v2** | Current supported macOS release (min 4 GB VM RAM) | Active | Compose v2 (`docker compose`) bundled natively for Apple Silicon & Intel. | [docs.docker.com](https://docs.docker.com/desktop/setup/install/mac-install/) | **Verified (requirements)** |
| **GitHub Actions** | `actions/checkout@v7` (`v7.0.1`+), `actions/setup-java@v6` (`v6.3.0`+) | Active | Optionally pin exact commit SHAs when authoring Phase 2 CI. | [github.com/actions](https://github.com/actions) | Major lines verified; exact commit SHAs **Requires manual verification** |

### Reproducibility Policy (Intended for Phase 2+)
- Discover versions dynamically during preparation, obtain human approval for the compatible stack, then **pin explicit versions** in committed `pom.xml` / wrapper / workflow files.
- Never use floating dependency ranges or unqualified `latest` container image tags. Record image digests where appropriate for stronger supply-chain reproducibility.

## 8. Container Architecture Compatibility (AMD64 / ARM64)

- Official Docker Hub `library/postgres` and `library/eclipse-temurin` repositories publish multi-architecture manifests covering **`linux/amd64`** and **`linux/arm64/v8`**.
- **Do NOT use floating `latest` tags.** Pin explicit major/minor tags (e.g., `postgres:17-alpine` / `eclipse-temurin:21-jre-alpine` style — exact patch tag and image digest **Requires manual verification** against Docker Hub manifests before writing Dockerfiles/Compose in Phase 2).
- Manual manifest verification command to run in Phase 2 (once Docker is available):
  - `docker buildx imagetools inspect <image>:<tag>`

*Note: Exact image digests and patch tags were not queried directly from Docker Hub registry APIs during this turn and are intentionally marked **Requires manual verification**.*

## 9. macOS Development Environment Checklist

### A. Required Host-Installed Tools (on your Mac)

| Tool | Purpose | Recommended Install | Intel vs. Apple Silicon | Verify |
| :--- | :--- | :--- | :--- | :--- |
| **Java JDK (Temurin 21 LTS recommended)** | Compile, run, and debug Spring Boot services locally | Homebrew (`temurin@21`) or official installer from [adoptium.net](https://adoptium.net/) | Download native `aarch64` build on Apple Silicon or `x64` on Intel | `java -version` |
| **Git** | Source control | Xcode Command Line Tools or Homebrew via [git-scm.com](https://git-scm.com/) | Native universal/arch builds | `git --version` |
| **Docker Desktop (with Compose v2)** *(free personal tier / or open-source alternative such as Colima/Podman if preferred)* | Runs local PostgreSQL container and Testcontainers | Official installer from [docs.docker.com](https://docs.docker.com/desktop/setup/install/mac-install/) | Apple Silicon: native ARM64 + Virtualization framework + Rosetta 2 recommended; Intel: `x86_64` | `docker version` & `docker compose version` |
| **IDE / Editor** | Java development & debugging | IntelliJ IDEA Community (free) or VS Code + Java Extension Pack | Choose native ARM64 or Intel build | Launch & select installed JDK 21 |

*No separate Tomcat install is needed (Spring Boot embeds its servlet container). Do **not** install PostgreSQL directly on macOS unless you want `psql` client utilities—the database server will run inside Docker Compose.*

### B. Project Build Tooling & Maven Wrapper

- **Global Maven is optional, not required** for normal builds.
- The **Maven Wrapper** (`mvnw`, `mvnw.cmd`, `.mvn/wrapper/`) is committed inside the repository during **Phase 2** (after ADR-0013 is approved). **It does not exist yet** and cannot be executed during Phase 2A.
- Once created in Phase 2, invoke builds using `./mvnw`. First execution requires a network connection to download the pinned Maven distribution (cached locally afterward).
- Verification after Phase 2 creates it: `./mvnw -version`.

### C. Useful Optional Tools (Free / Free Tier)

| Tool | Purpose | Free Option | Official Link | Needed Initially? |
| :--- | :--- | :--- | :--- | :---: |
| **API testing client** | Manual endpoint testing & collections | Postman (free tier), Bruno (OSS), or `curl` | [usebruno.com](https://www.usebruno.com/) | Optional |
| **Database inspection tool** *(choose one alternative, not both)* | Inspect PostgreSQL tables/locks/indexes | **`psql` CLI** (terminal, lightweight) **OR** **DBeaver Community** (GUI, OSS) | [dbeaver.io](https://dbeaver.io/) / [postgresql.org/docs/current/app-psql.html](https://www.postgresql.org/docs/current/app-psql.html) | Optional |
| **GitHub CLI (`gh`)** | PRs, CI run inspection from terminal | Free / OSS | [cli.github.com](https://cli.github.com/) | Optional |

### D. Local Host vs. Containerized Software

- **Install on Mac:** JDK, Git, Docker Desktop (or compatible runtime), IDE.
- **Run in Docker Compose:** PostgreSQL (`inventory` DB in Phase 2+; later `order` & `payment` DBs), RabbitMQ (Phase 8), self-hosted IdP if selected (Phase 5), and containerized service builds when running full-stack locally.
- **Optional for inspection:** API client, `psql` or DBeaver, `gh`.

## 10. Phase 2 Implementation Prerequisites

Before creating any Java code, `pom.xml`, wrapper, Dockerfile, or migration file:

1. Human review and approval of Phase 0/1 docs, **ADR-0013** (Maven + Wrapper), **ADR-0014** (Flyway), and the concurrency strategy (`SELECT ... FOR UPDATE`).
2. Confirmation of `tenant_id` column type (`VARCHAR(64)` proposed).
3. Manual verification of exact Spring Boot `4.2.x` BOM-managed Flyway/JUnit/Testcontainers versions and exact Docker Hub patch tags/manifests (`postgres:17-alpine` / `eclipse-temurin:21-jre-alpine` style) via official registries.
4. Developer macOS prerequisites installed (`java -version`, `git --version`, `docker compose version`).

## 11. Remaining Risks & Unresolved Decisions

- Spring Boot 4.x / Testcontainers 2.x are newer major lines: double-check third-party starter/plugin compatibility before Phase 2 scaffolding (verify against official docs; avoid blind dependency overrides).
- Exact Docker image digests and architecture manifests still require live registry inspection (`docker buildx imagetools inspect`) in Phase 2.
- All ADRs (`0001`–`0014`) remain `Proposed` or `Deferred` until formal human approval.
- Identity Provider selection (ADR-0010) and PostgreSQL RLS evaluation remain intentionally deferred to Phase 5.
