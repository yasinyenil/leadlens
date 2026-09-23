package dev.leadlens;

import java.nio.file.Path;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Postgres for integration tests, built from the same {@code infra/postgres/Dockerfile} as production (PostGIS +
 * pgvector + pg_trgm + unaccent). The stock postgis image lacks pgvector.
 *
 * <p>{@code @ServiceConnection} points Spring's datasource at the container automatically (≈ a Testcontainers
 * {@code WebApplicationFactory} override of the connection string).
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    private static final String IMAGE = "leadlens/postgres-test:latest";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        new ImageFromDockerfile(IMAGE, false)
                .withDockerfile(Path.of("../infra/postgres/Dockerfile"))
                .get();
        return new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"));
    }
}
