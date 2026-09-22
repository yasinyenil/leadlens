package dev.leadlens;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * Backs {@code ./gradlew exportOpenApi} (ADR-0011): boots the app, fetches the springdoc spec and writes it to
 * {@code api/openapi.yaml}. Excluded from {@code test} and {@code integrationTest} by its "openapi" tag.
 */
@Tag("integration")
@Tag("openapi")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OpenApiExportIT {

    private final MockMvcTester mvc;

    OpenApiExportIT(MockMvcTester mvc) {
        this.mvc = mvc;
    }

    @Test
    @WithMockUser
    void apiDocs_currentControllers_writtenToContractFile() throws IOException {
        String output = System.getProperty("leadlens.openapi.output");
        assumeTrue(output != null, "run through ./gradlew exportOpenApi");

        var result = mvc.get().uri("/v3/api-docs.yaml").exchange();
        assertThat(result).hasStatusOk();
        String spec = result.getResponse().getContentAsString(UTF_8);
        assertThat(spec).contains("title: LeadLens API");

        Files.writeString(Path.of(output), spec, UTF_8);
    }
}
