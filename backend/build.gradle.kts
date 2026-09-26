// Gradle Kotlin DSL build (≈ a .csproj plus the `dotnet` CLI targets, but written as code).
plugins {
    java
    jacoco
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spotless)
}

group = "dev.leadlens"

version = "0.0.1-SNAPSHOT"

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

repositories { mavenCentral() }

dependencies {
    // BOMs pin the versions of whole library families (≈ importing a shared Directory.Packages.props).
    implementation(platform(libs.spring.boot.bom))
    implementation(platform(libs.spring.modulith.bom))
    implementation(platform(libs.spring.ai.bom))

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.spring.boot.starter.flyway)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.flyway.postgresql)
    implementation(libs.micrometer.prometheus)
    implementation(libs.hibernate.spatial)
    implementation(libs.hibernate.vector)
    implementation(libs.springdoc.webmvc.ui)
    implementation(libs.spring.modulith.starter.core)
    implementation(libs.spring.modulith.starter.jdbc)
    implementation(libs.spring.ai.starter.ollama)
    implementation(libs.jobrunr.starter)
    implementation(libs.jsoup)
    implementation(libs.crawler.commons)
    implementation(libs.libphonenumber)
    implementation(libs.guava) // InternetDomainName: registrable domain for entity resolution (docs/09 §5)
    implementation(libs.commons.csv) // CSV import (S2-10): quoting, embedded line breaks, BOM
    runtimeOnly(libs.postgresql)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.webmvc.test)
    testImplementation(libs.spring.boot.starter.security.test)
    testImplementation(libs.spring.boot.testcontainers)
    testImplementation(libs.spring.modulith.starter.test)
    testImplementation(libs.spring.modulith.docs)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.wiremock)
    testImplementation(libs.awaitility) // asynchronous module listeners need a wait, not a sleep
    testRuntimeOnly(libs.junit.launcher)
}

// ---- Tests -----------------------------------------------------------------
// Unit tests (`test`) run everywhere. Integration tests are tagged "integration" (Testcontainers,
// needs Docker). The "openapi" tag is only used by `exportOpenApi`.
tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging { events("failed", "skipped") }
    jvmArgs("--enable-native-access=ALL-UNNAMED") // JNA (Testcontainers) on Java 25
}

tasks.test { useJUnitPlatform { excludeTags("integration", "openapi", "llm", "eval") } }

// The S0-07 manual check. Needs Ollama on the PC, so it is never part of `check` or CI.
tasks.register<Test>("llmSmoke") {
    description = "Smoke-tests the LlmGateway against the real Ollama runtime (tag 'llm')."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("llm") }
    testLogging { events("passed", "failed") }
    outputs.upToDateWhen { false }
    extensions.configure<JacocoTaskExtension> { isEnabled = false }
}

tasks.register<Test>("integrationTest") {
    description = "Runs integration tests (JUnit tag 'integration', needs Docker)."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("integration")
        excludeTags("openapi", "llm", "eval")
    }
    shouldRunAfter(tasks.test)
}


// S1-08 extraction eval. Needs Ollama and Docker, so it is a manual measurement, never part of check or CI.
tasks.register<Test>("extractionEval") {
    description = "Scores the extractor against src/eval/golden and prints a field-accuracy table (tag eval)."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("eval") }
    testLogging { events("passed", "failed") }
    // The table is the point of the task, so its output must reach the console.
    testLogging.showStandardStreams = true
    outputs.upToDateWhen { false }
    extensions.configure<JacocoTaskExtension> { isEnabled = false }
}

val openApiFile = layout.projectDirectory.file("../api/openapi.yaml").asFile.absolutePath

tasks.register<Test>("exportOpenApi") {
    description = "Boots the app against Testcontainers and writes api/openapi.yaml (ADR-0011)."
    group = "documentation"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("openapi") }
    systemProperty("leadlens.openapi.output", openApiFile)
    outputs.file(openApiFile)
    outputs.upToDateWhen { false }
    extensions.configure<JacocoTaskExtension> { isEnabled = false }
}

// ---- Coverage (gate is added in Phase 2, see docs/06) ------------------------
jacoco { toolVersion = libs.versions.jacoco.get() }

tasks.jacocoTestReport {
    // Unit + integration coverage. Runs after integrationTest when both are requested (CI) without forcing it.
    mustRunAfter("integrationTest")
    executionData.setFrom(
        fileTree(layout.buildDirectory.dir("jacoco")).include("test.exec", "integrationTest.exec"))
    reports { xml.required = true }
}

// ---- Formatting --------------------------------------------------------------
spotless {
    java {
        target("src/**/*.java")
        palantirJavaFormat(libs.versions.palantir.java.format.get())
        formatAnnotations()
    }
}

// ---- Container image (S3-07) -----------------------------------------------------------
// `./gradlew bootBuildImage` builds the backend image with Cloud Native Buildpacks (no Dockerfile) ≈ `dotnet publish
// /t:PublishContainer`. CI passes --imageName=ghcr.io/<owner>/leadlens-backend:<sha>.
tasks.bootBuildImage {
    // the Paketo Java buildpack picks the JRE by this; its default would be older than the toolchain
    environment.put("BP_JVM_VERSION", "25")
}
