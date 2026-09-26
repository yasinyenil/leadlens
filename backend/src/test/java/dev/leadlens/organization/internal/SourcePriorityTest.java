package dev.leadlens.organization.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.campaign.SourceType;
import org.junit.jupiter.api.Test;

/** docs/09 §5: which source may overwrite which. */
class SourcePriorityTest {

    @Test
    void outranks_impressumOverOsm_isAllowed() {
        // the whole point: the registered name replaces the name on the sign at the gate
        assertThat(SourcePriority.outranks(SourceType.WEBSITE, SourceType.OSM)).isTrue();
    }

    @Test
    void outranks_osmOverImpressum_isRefused() {
        assertThat(SourcePriority.outranks(SourceType.OSM, SourceType.WEBSITE)).isFalse();
    }

    @Test
    void outranks_sameSource_isRefusedSoTheOlderValueStands() {
        assertThat(SourcePriority.outranks(SourceType.OSM, SourceType.OSM)).isFalse();
    }

    @Test
    void outranks_nothingRecordedYet_isAllowed() {
        assertThat(SourcePriority.outranks(SourceType.CSV, null)).isTrue();
    }

    @Test
    void outranks_followsTheOrderOfTheDocument() {
        assertThat(SourcePriority.outranks(SourceType.PLACES, SourceType.OSM)).isTrue();
        assertThat(SourcePriority.outranks(SourceType.PLACES, SourceType.WIKIDATA))
                .isTrue();
        assertThat(SourcePriority.outranks(SourceType.WIKIDATA, SourceType.OSM)).isTrue();
        assertThat(SourcePriority.outranks(SourceType.WEBSITE, SourceType.WIKIDATA))
                .isTrue();
        assertThat(SourcePriority.outranks(SourceType.OSM, SourceType.JOBSUCHE)).isTrue();
        assertThat(SourcePriority.outranks(SourceType.JOBSUCHE, SourceType.CSV)).isTrue();
        assertThat(SourcePriority.outranks(SourceType.CSV, SourceType.JOBSUCHE)).isFalse();
    }
}
