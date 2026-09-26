package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.extraction.internal.llm.fake.FakeChatModel;
import dev.leadlens.shared.Uuids;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

/** S2-03: proposing, saving and reading a campaign's categories (docs/10). */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class TaxonomyApiIT {

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private final FakeChatModel chatModel;
    private UUID campaignId;

    TaxonomyApiIT(MockMvcTester mvc, JdbcTemplate jdbc, FakeChatModel chatModel) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.chatModel = chatModel;
    }

    @BeforeEach
    void createCampaign() {
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);
    }

    @AfterEach
    void cleanUp() {
        chatModel.reset();
        jdbc.update("delete from llm_call");
        jdbc.update("delete from taxonomy_category");
        jdbc.update("delete from campaign");
    }

    @Test
    void save_thenGet_returnsTheCategoriesWithCleanCodes() {
        MvcTestResult saved = save("""
                {"categories": [
                  {"code": "contract logistics", "label": "Kontraktlogistik", "description": "Lagert für Kunden."},
                  {"code": "FORWARDING", "label": "Spedition", "description": "Organisiert Transporte."}]}
                """);

        assertThat(saved).hasStatusOk();
        assertThat(mvc.get().uri("/api/v1/campaigns/" + campaignId + "/taxonomy"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$[*].code")
                .asArray()
                .containsExactly("CONTRACT_LOGISTICS", "FORWARDING");
    }

    @Test
    void save_again_keepsTheIdOfACategoryThatStays() {
        save("""
                {"categories": [{"code": "FORWARDING", "label": "Spedition", "description": "Transporte."}]}
                """);
        UUID before = jdbc.queryForObject("select id from taxonomy_category", UUID.class);

        save("""
                {"categories": [
                  {"code": "FORWARDING", "label": "Spedition & Logistik", "description": "Transporte, auch Lager."},
                  {"code": "COLD_STORAGE", "label": "Kühllager", "description": "Temperaturgeführt."}]}
                """);

        // an organization already sorted into FORWARDING stays sorted: the id it points to survives the edit
        assertThat(jdbc.queryForObject("select id from taxonomy_category where code = 'FORWARDING'", UUID.class))
                .isEqualTo(before);
        assertThat(jdbc.queryForObject("select label from taxonomy_category where code = 'FORWARDING'", String.class))
                .isEqualTo("Spedition & Logistik");
    }

    @Test
    void save_removedCategory_isGone() {
        save("""
                {"categories": [
                  {"code": "FORWARDING", "label": "Spedition", "description": "Transporte."},
                  {"code": "COLD_STORAGE", "label": "Kühllager", "description": "Temperaturgeführt."}]}
                """);

        save("""
                {"categories": [{"code": "COLD_STORAGE", "label": "Kühllager", "description": "Temperaturgeführt."}]}
                """);

        assertThat(jdbc.queryForList("select code from taxonomy_category", String.class))
                .containsExactly("COLD_STORAGE");
    }

    @Test
    void save_duplicateOrReservedCode_is400() {
        assertThat(save("""
                        {"categories": [
                          {"code": "Spedition", "label": "Spedition", "description": "a"},
                          {"code": "SPEDITION", "label": "Spedition 2", "description": "b"}]}
                        """)).hasStatus(400);
        assertThat(save("""
                        {"categories": [{"code": "UNCLASSIFIED", "label": "Sonstige", "description": "c"}]}
                        """)).hasStatus(400);
    }

    @Test
    void propose_modelAnswer_isReturnedNotStored() {
        chatModel.enqueue("""
                {"categories": [
                  {"code": "CONTRACT_LOGISTICS", "label": "Kontraktlogistik", "description": "Lagert für Kunden."},
                  {"code": "COLD_STORAGE", "label": "Kühllager", "description": "Temperaturgeführt."}]}
                """);

        MvcTestResult result = mvc.post()
                .uri("/api/v1/campaigns/taxonomy:propose")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Warehouse NRW", "description": "Lagerbetreiber", "seeds": ["Lager"]}
                        """)
                .exchange();

        assertThat(result).hasStatusOk();
        assertThat(result)
                .bodyJson()
                .extractingPath("$[*].code")
                .asArray()
                .containsExactly("CONTRACT_LOGISTICS", "COLD_STORAGE");
        assertThat(jdbc.queryForObject("select count(*) from taxonomy_category", Integer.class))
                .isZero();
    }

    @Test
    void propose_modelUnreachable_is503() {
        chatModel.failNext(new IllegalStateException("connection refused"));

        assertThat(mvc.post()
                        .uri("/api/v1/campaigns/taxonomy:propose")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Warehouse NRW", "seeds": ["Lager"]}
                                """))
                .hasStatus(503);
    }

    private MvcTestResult save(String body) {
        return mvc.put()
                .uri("/api/v1/campaigns/" + campaignId + "/taxonomy")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
