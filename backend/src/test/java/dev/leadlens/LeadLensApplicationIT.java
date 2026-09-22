package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * Boots the whole application against a real Postgres (≈ {@code WebApplicationFactory<Program>} with Testcontainers).
 * Dependencies arrive through the constructor, see {@code junit-platform.properties}.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class LeadLensApplicationIT {

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;

    LeadLensApplicationIT(MockMvcTester mvc, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    @Test
    @WithMockUser
    void health_applicationStarted_reportsUp() {
        assertThat(mvc.get().uri("/actuator/health"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.status")
                .isEqualTo("UP");
    }

    @Test
    @WithMockUser
    void prometheus_applicationStarted_exposesJvmMetrics() {
        assertThat(mvc.get().uri("/actuator/prometheus"))
                .hasStatusOk()
                .bodyText()
                .contains("jvm_memory_used_bytes");
    }

    @Test
    void infrastructureTables_applicationStarted_areCreatedInLeadlensSchema() {
        var tables = jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'leadlens'", String.class);

        // Modulith event publication registry (outbox) and JobRunr storage share the app database (ADR-0002).
        assertThat(tables).contains("event_publication", "jobrunr_jobs");
    }
}
