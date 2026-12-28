package com.ordermesh.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/**
 * Isolated context verifying readiness reports DOWN (HTTP 503) when PostgreSQL
 * is unreachable, without stopping a shared Testcontainers database instance.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.flyway.enabled=false",
                "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/unreachable",
                "spring.datasource.username=unused",
                "spring.datasource.password=unused",
                "spring.datasource.hikari.connection-timeout=1000",
                "spring.datasource.hikari.initialization-fail-timeout=-1"
        })
class InventoryDatabaseUnavailableReadinessTest {

    @LocalServerPort
    private int port;

    @Test
    void readinessReportsDownWhenDatabaseIsUnavailable() {
        RestClient client = RestClient.create("http://127.0.0.1:" + port);

        ResponseEntity<Map<String, Object>> readiness = client.get()
                .uri("/actuator/health/readiness")
                .retrieve()
                .onStatus(status -> status.is5xxServerError(), (req, res) -> {})
                .toEntity(new ParameterizedTypeReference<>() {});

        assertThat(readiness.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(readiness.getBody()).isNotNull();
        assertThat(readiness.getBody().get("status")).isEqualTo("DOWN");
    }
}
