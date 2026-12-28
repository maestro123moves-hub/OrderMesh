package com.ordermesh.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class InventoryServiceApplicationTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine")
            .withDatabaseName("inventory_db")
            .withUsername("inventory_app")
            .withPassword("test_only_password")
            .withInitScript("db/test-init-inventory-schema.sql");

    @LocalServerPort
    private int port;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void contextStartsAndConnectsToPostgreSQL() {
        assertThat(dataSource).isNotNull();
        Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
        assertThat(one).isEqualTo(1);
    }

    @Test
    void flywayAppliesInitialMigrationIntoInventorySchema() {
        Integer schemaCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name = 'inventory'",
                Integer.class);
        assertThat(schemaCount).isEqualTo(1);

        Integer appliedV1 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM inventory.flyway_schema_history WHERE version = '1' AND success = true",
                Integer.class);
        assertThat(appliedV1).isEqualTo(1);
    }

    @Test
    void healthLivenessAndReadinessReportUp() {
        RestClient client = RestClient.create("http://127.0.0.1:" + port);

        for (String path : new String[] {
                "/actuator/health",
                "/actuator/health/liveness",
                "/actuator/health/readiness"
        }) {
            ResponseEntity<Map<String, Object>> response = client.get()
                    .uri(path)
                    .retrieve()
                    .toEntity(new ParameterizedTypeReference<>() {});

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().get("status")).isEqualTo("UP");
        }
    }
}
