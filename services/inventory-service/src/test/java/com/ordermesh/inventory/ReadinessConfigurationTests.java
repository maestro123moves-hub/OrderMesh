package com.ordermesh.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.flyway.enabled=false",
                "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/unused",
                "spring.datasource.username=unused",
                "spring.datasource.password=unused",
                "spring.datasource.hikari.initialization-fail-timeout=-1"
        })
class ReadinessConfigurationTests {

    @Autowired
    private Environment environment;

    @Test
    void readinessGroupIncludesReadinessStateAndDb() {
        String include = environment.getProperty("management.endpoint.health.group.readiness.include");
        assertThat(include).isNotNull();
        List<String> indicators = List.of(include.split(","));
        assertThat(indicators).containsExactlyInAnyOrder("readinessState", "db");
    }

    @Test
    void webExposureIsLimitedToHealthEndpointOnly() {
        String exposed = environment.getProperty("management.endpoints.web.exposure.include");
        assertThat(exposed).isEqualTo("health");
        assertThat(environment.getProperty("management.endpoint.health.show-details")).isEqualTo("never");
    }
}
