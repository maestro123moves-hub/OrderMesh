# OrderMesh — Phase 2 Foundation Setup & Developer Guide

## 1. Repository Structure

```text
OrderMesh/
├── .github/workflows/ci.yml
├── .mvn/wrapper/maven-wrapper.properties
├── docker/postgres/init/01-init-inventory-db.sh
├── docs/
│   ├── architecture/
│   ├── adr/
│   ├── design/inventory-service/
│   ├── implementation/
│   └── roadmap/
├── services/
│   └── inventory-service/
│       ├── pom.xml
│       └── src/
│           ├── main/java/com/ordermesh/inventory/InventoryServiceApplication.java
│           ├── main/resources/
│           │   ├── application.yml
│           │   └── db/migration/V1__create_inventory_schema.sql
│           └── test/
│               ├── java/com/ordermesh/inventory/
│               │   ├── InventoryServiceApplicationTests.java
│               │   ├── ReadinessConfigurationTests.java
│               │   └── InventoryDatabaseUnavailableReadinessTest.java
│               └── resources/db/test-init-inventory-schema.sql
├── compose.yaml
├── pom.xml
├── .env.example
├── .gitignore
├── PROJECT_STATUS.md
└── README.md
```

## 2. Technology Selections Used

| Component | Selection |
| :--- | :--- |
| **Java** | Eclipse Temurin `21` LTS |
| **Spring Boot** | `4.2.1` (BOM-managed dependencies) |
| **Maven / Wrapper** | Maven `3.9.16`, Wrapper `3.3.4` (`bin` distribution) |
| **PostgreSQL** | `postgres:18.7-alpine` (verify manifest locally before pinning digest) |
| **Migrations** | Flyway (`spring-boot-starter-flyway` + `flyway-database-postgresql`) |
| **Testing** | JUnit Jupiter + Testcontainers 2.x (`testcontainers-postgresql`, `testcontainers-junit-jupiter`) |

## 3. One-Time Maven Wrapper Generation (Required on Developer Mac)

The agent sandbox environment did not have Maven, Java JDK, or Docker installed, so `.mvn/wrapper/maven-wrapper.properties` was created manually, while the binary wrapper files (`mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.jar`) **must be generated once** on your Mac (requires a temporary Maven install or `brew install maven` for this single generation step, after which global Maven is no longer needed):

```bash
mvn -N wrapper:wrapper -Dmaven=3.9.16 -Dwrapper=3.3.4 -Dtype=bin
chmod +x mvnw
./mvnw -version
```

Commit `mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties`, and `.mvn/wrapper/maven-wrapper.jar` together. (`.gitignore` does **not** blanket-ignore `*.jar`.)

## 4. Prepare Local Environment (`.env`)

```bash
cp .env.example .env
```

Edit `.env` and replace placeholder passwords with strong local values. Never commit `.env` (it is ignored by `.gitignore`). Compose fails immediately if any required credential is missing.

## 5. Start Local PostgreSQL

```bash
docker compose up -d
docker compose ps
```

Verify multi-arch manifest support on your machine (optional):

```bash
docker buildx imagetools inspect postgres:18.7-alpine
```

### Database Role Ownership (Phase 2 Compromise)

- The bootstrap superuser (`POSTGRES_ADMIN_USER`) is used **only** by `docker/postgres/init/01-init-inventory-db.sh` on first initialization of an empty volume.
- `Inventory Service` connects strictly as the dedicated **non-superuser** role (`INVENTORY_DB_USER`), which owns `inventory_db` and the `inventory` schema.
- **Accepted Phase 2 compromise:** this single role executes both Flyway migrations and runtime queries. Splitting into separate migration and runtime roles is a future hardening improvement.
- Docker init scripts run **only once** when `ordermesh_postgres_data` is first created.

## 6. Run Builds & Tests

Once `./mvnw` is generated and Docker Desktop is running:

```bash
./mvnw -version
./mvnw clean verify
```

Testcontainers automatically starts and stops an isolated `postgres:18.7-alpine` container—you do **not** need local Compose PostgreSQL running for automated tests.

## 7. Run Inventory Service Locally

Load `.env` into your shell environment (or pass variables via your IDE run configuration) and start the service:

```bash
set -a && source .env && set +a
./mvnw -pl services/inventory-service spring-boot:run
```

Flyway runs automatically on startup and executes `V1__create_inventory_schema.sql` against the `inventory` schema.

## 8. Health & Readiness Endpoints

- **Overall health:** `http://127.0.0.1:8081/actuator/health`
- **Liveness:** `http://127.0.0.1:8081/actuator/health/liveness`
- **Readiness (includes `readinessState` + `db`):** `http://127.0.0.1:8081/actuator/health/readiness`

Only `health` is exposed over HTTP, with `show-details: never` and `show-components: never`.

## 9. Inspect Flyway Migration History

```bash
docker compose exec postgres psql -U "$INVENTORY_DB_USER" -d "$INVENTORY_DB_NAME" \
  -c "SELECT installed_rank, version, description, script, success, installed_on FROM inventory.flyway_schema_history ORDER BY installed_rank;"
```

Never edit or delete migrations that have already been applied in shared environments.

## 10. Stop & Reset Local Database

- **Safe stop (preserves data):**
  ```bash
  docker compose down
  ```
- **Manual reset (WARNING — permanently deletes ALL local database data):**
  ```bash
  docker compose down -v
  ```
  The next `docker compose up -d` re-initializes the volume and re-runs `01-init-inventory-db.sh`.

## 11. Troubleshooting

- **Compose fails with missing variable error:** Copy `.env.example` to `.env` and populate all required values.
- **Connection refused on port `5432`:** Ensure Docker Desktop is running and `docker compose ps` shows `postgres` as `healthy`.
- **Init script did not re-run after changing `.env` passwords:** Existing volume skips `/docker-entrypoint-initdb.d`. Either alter the role inside PostgreSQL or reset the volume manually (`docker compose down -v`).
- **Testcontainers cannot find Docker:** Confirm Docker Desktop is running and `docker version` succeeds in your Terminal.
