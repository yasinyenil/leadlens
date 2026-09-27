package dev.leadlens.collection.spi;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The NEGATIVE terms of docs/09 §3, for connectors that can only filter after fetching. */
class CampaignRunContextTest {

    private final CampaignRunContext context = new CampaignRunContext(
            UUID.randomUUID(),
            CampaignRunContext.Region.adminArea("DE-NW"),
            List.of(),
            List.of("Solar"),
            List.of("Solarium", " sonnenstudio "));

    @Test
    void excludes_textWithANegativeTerm_isExcludedRegardlessOfCase() {
        assertThat(context.excludes("SOLARIUM Sunshine")).isTrue();
        assertThat(context.excludes("Sonnenstudio am Markt")).isTrue();
    }

    @Test
    void excludes_textWithoutANegativeTerm_isKept() {
        assertThat(context.excludes("Solartechnik Brinkmann GmbH")).isFalse();
    }

    @Test
    void excludes_blankOrMissingText_isKept() {
        assertThat(context.excludes(null)).isFalse();
        assertThat(context.excludes("  ")).isFalse();
    }

    @Test
    void excludes_campaignWithoutNegativeTerms_excludesNothing() {
        CampaignRunContext plain = new CampaignRunContext(
                UUID.randomUUID(), CampaignRunContext.Region.adminArea("DE-NW"), List.of(), List.of("Solar"));

        assertThat(plain.excludes("Solarium")).isFalse();
    }
}
