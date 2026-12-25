package fr.alex_app.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * In production the API lives in mcp.alex-app.fr's database (same Postgres major as docker-compose.yml), as the
 * restricted `alex` role. Guards that contract: Flyway migrates into `alex` only, mcp's own Flyway history in
 * `public` is left alone, and the role cannot read mcp's tables.
 */
@SpringBootTest
@Testcontainers
class SharedInstanceTests {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19.0-alpine")
            .withDatabaseName("legi").withUsername("legi").withPassword("legi")
            .withInitScript("shared-instance.sql");

    @DynamicPropertySource
    static void asTheAlexRole(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl() + "&currentSchema=alex");
        registry.add("spring.datasource.username", () -> "alex");
        registry.add("spring.datasource.password", () -> "alex");
    }

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void flywayMigratesTheAlexSchemaOnly() {
        assertThat(jdbc.queryForObject("select count(*) from alex.flyway_schema_history where success",
                Integer.class)).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo("alex");
    }

    @Test
    void mcpObjectsStayOutOfReach() {
        assertThatThrownBy(() -> jdbc.queryForObject("select count(*) from public.flyway_schema_history",
                Integer.class)).hasMessageContaining("permission denied");
        assertThatThrownBy(() -> jdbc.queryForObject("select count(*) from public.article", Integer.class))
                .hasMessageContaining("permission denied");
    }
}
