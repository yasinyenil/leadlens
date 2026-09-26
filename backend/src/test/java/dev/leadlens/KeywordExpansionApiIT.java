package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.extraction.internal.llm.fake.FakeChatModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** S1-11: the wizard asks the (fake) model for more search terms, and only catalog tags come back (docs/09 §3). */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class KeywordExpansionApiIT {

    private final MockMvcTester mvc;
    private final FakeChatModel chatModel;
    private final JdbcTemplate jdbc;

    KeywordExpansionApiIT(MockMvcTester mvc, FakeChatModel chatModel, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.chatModel = chatModel;
        this.jdbc = jdbc;
    }

    @AfterEach
    void cleanUp() {
        chatModel.reset();
        jdbc.update("delete from llm_call");
    }

    @Test
    void expand_modelAnswer_returnsCatalogTagsWithTheirLabel() {
        chatModel.enqueue("""
                {"synonyms": ["Lagerhalle", "Kontraktlogistik"],
                 "osmTags": ["building=warehouse", "landuse=warehouse"],
                 "negatives": ["Lagerfeuer"]}
                """);

        MvcTestResult result = expand("""
                {"seeds": ["Lager"]}
                """);

        assertThat(result).hasStatusOk();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.synonyms")
                .asArray()
                .containsExactly("Lagerhalle", "Kontraktlogistik");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.osmTags[*].tag")
                .asArray()
                .containsExactly("building=warehouse");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.osmTags[0].description")
                .asString()
                .isNotBlank();
        assertThat(result).bodyJson().extractingPath("$.negatives").asArray().containsExactly("Lagerfeuer");
        // the invented tag is on record against the call, where a drifting model becomes visible
        assertThat(jdbc.queryForObject(
                        "select validation_errors::text from llm_call where purpose = 'expand-keywords'", String.class))
                .contains("landuse=warehouse");
    }

    @Test
    void expand_modelUnreachable_is503() {
        chatModel.failNext(new IllegalStateException("connection refused"));

        assertThat(expand("""
                        {"seeds": ["Lager"]}
                        """)).hasStatus(503);
    }

    @Test
    void expand_noSeeds_is400() {
        assertThat(expand("""
                        {"seeds": []}
                        """)).hasStatus(400);
    }

    private MvcTestResult expand(String body) {
        return mvc.post()
                .uri("/api/v1/campaigns/keywords:expand")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
