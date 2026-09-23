package dev.leadlens.shared.internal;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Metadata for the generated contract {@code api/openapi.yaml} (ADR-0011).
 *
 * <p>{@code @Configuration} + {@code @Bean} ≈ registering a singleton with a factory in {@code builder.Services}.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    @Bean
    OpenAPI leadLensOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("LeadLens API")
                        .version("v1")
                        .description("Keyword-driven B2B lead intelligence. See docs/10-api.md."))
                // Same-origin SPA (ADR-0009): a relative server keeps the committed spec stable across hosts.
                .servers(List.of(new Server().url("/")));
    }
}
