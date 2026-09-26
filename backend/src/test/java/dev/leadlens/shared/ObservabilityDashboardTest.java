package dev.leadlens.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The committed Grafana dashboard (S3-06) only queries metrics the backend exports, so a renamed meter breaks the build
 * instead of leaving an empty panel.
 */
class ObservabilityDashboardTest {

    private static final Path DASHBOARD = Path.of("../infra/observability/grafana/dashboards/leadlens.json");

    /** The Prometheus names of the meters in PoliteHttpClient, RawDocumentStore, JdbcLlmCallLog, LeadMetrics and RetentionService. */
    private static final Set<String> EXPORTED = Set.of(
            "leadlens_documents_total",
            "leadlens_leads",
            "leadlens_llm_latency_seconds_sum",
            "leadlens_llm_latency_seconds_count",
            "leadlens_llm_latency_seconds_max",
            "leadlens_http_requests_total",
            "leadlens_http_request_duration_seconds_sum",
            "leadlens_http_request_duration_seconds_count",
            "leadlens_http_retries_total",
            "leadlens_http_robots_blocked_total",
            "leadlens_retention_rows_total",
            "leadlens_retention_failures_total");

    private static final Pattern LEADLENS_METRIC = Pattern.compile("leadlens_[a-z_]+");

    @Test
    void dashboard_everyQuery_usesAnExportedMetric() throws Exception {
        JsonNode dashboard = JsonMapper.builder().build().readTree(Files.readString(DASHBOARD));
        List<String> expressions = new ArrayList<>();
        for (JsonNode panel : dashboard.get("panels")) {
            for (JsonNode target : panel.path("targets")) {
                expressions.add(target.get("expr").asString());
            }
        }

        Set<String> used = new TreeSet<>();
        for (String expression : expressions) {
            Matcher matcher = LEADLENS_METRIC.matcher(expression);
            while (matcher.find()) {
                used.add(matcher.group());
            }
        }

        assertThat(dashboard.get("uid").asString()).isEqualTo("leadlens");
        assertThat(expressions)
                .isNotEmpty()
                .allSatisfy(expression -> assertThat(expression).isNotBlank());
        assertThat(used).isNotEmpty().allSatisfy(metric -> assertThat(EXPORTED).contains(metric));
    }

    @Test
    void dashboard_everyPanel_usesTheProvisionedDataSource() throws Exception {
        JsonNode dashboard = JsonMapper.builder().build().readTree(Files.readString(DASHBOARD));

        for (JsonNode panel : dashboard.get("panels")) {
            if (!"row".equals(panel.get("type").asString())) {
                assertThat(panel.at("/datasource/uid").asString())
                        .as(panel.get("title").asString())
                        .isEqualTo("prometheus");
            }
        }
    }
}
