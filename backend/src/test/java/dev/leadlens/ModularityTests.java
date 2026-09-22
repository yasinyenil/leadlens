package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * Architecture tests (≈ NetArchTest / ArchUnitNET). Runs without a Spring context or database, so it is part of the
 * fast {@code ./gradlew test} run everywhere.
 */
class ModularityTests {

    private static final ApplicationModules MODULES = ApplicationModules.of(LeadLensApplication.class);

    @Test
    void verify_currentCodebase_hasNoModuleBoundaryViolations() {
        MODULES.verify();
    }

    @Test
    void modules_scannedFromRootPackage_matchArchitectureDoc() {
        assertThat(MODULES.stream().map(module -> module.getIdentifier().toString()))
                .containsExactlyInAnyOrder(
                        "campaign",
                        "collection",
                        "extraction",
                        "organization",
                        "scoring",
                        "lead",
                        "compliance",
                        "shared");
    }

    @Test
    void writeDocumentation_allModules_writesDiagramsToBuildFolder() {
        new Documenter(MODULES).writeDocumentation();

        assertThat(Path.of("build/spring-modulith-docs")).isDirectory();
        assertThat(Files.exists(Path.of("build/spring-modulith-docs/components.puml")))
                .isTrue();
    }
}
