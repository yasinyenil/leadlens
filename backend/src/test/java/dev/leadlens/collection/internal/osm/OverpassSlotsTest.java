package dev.leadlens.collection.internal.osm;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** What overpass-api.de really answers on /api/status (S3-14). */
class OverpassSlotsTest {

    @Test
    void waitFor_slotsAvailable_isNoWait() {
        String status = """
                Connected as: 1047744936
                Current time: 2026-09-28T10:01:08Z
                Rate limit: 2
                2 slots available now.
                Currently running queries (pid, space limit, time limit, start time):
                """;

        assertThat(OverpassSlots.waitFor(status)).isEqualTo(Duration.ZERO);
    }

    @Test
    void waitFor_everySlotTaken_isTheShortestAnnouncedWait() {
        String status = """
                Rate limit: 2
                Slot available after: 2026-09-28T10:05:16Z, in 42 seconds.
                Slot available after: 2026-09-28T10:04:51Z, in 17 seconds.
                """;

        assertThat(OverpassSlots.waitFor(status)).isEqualTo(Duration.ofSeconds(17));
    }

    @Test
    void waitFor_slotDueInThePast_isNoWait() {
        assertThat(OverpassSlots.waitFor("Slot available after: 2026-09-28T10:00:00Z, in -3 seconds."))
                .isEqualTo(Duration.ZERO);
    }

    @Test
    void waitFor_anInstanceThatReportsNothing_isNoWait() {
        assertThat(OverpassSlots.waitFor("")).isEqualTo(Duration.ZERO);
    }

    @Test
    void waitFor_zeroSlotsAvailableAndNoAnnouncement_isNoWait() {
        assertThat(OverpassSlots.waitFor("Rate limit: 2\n0 slots available now.\n"))
                .isEqualTo(Duration.ZERO);
    }

    @Test
    void statusEndpointOf_anInterpreter_isTheStatusOfTheSameInstance() {
        assertThat(OverpassSlots.statusEndpointOf("https://overpass-api.de/api/interpreter"))
                .isEqualTo("https://overpass-api.de/api/status");
    }

    @Test
    void statusEndpointOf_somethingElse_isLeftAlone() {
        assertThat(OverpassSlots.statusEndpointOf("https://example.test/overpass"))
                .isEqualTo("https://example.test/overpass");
    }

    @Test
    void announcedHost_theServerThatAnswered_isTheOneToQuery() {
        // overpass-api.de is two servers with separate slot budgets, so the slots we just read belong to this one
        assertThat(OverpassSlots.announcedHost(
                        "Connected as: 1047744936\nAnnounced endpoint: lambert.openstreetmap.de/\nRate limit: 4\n"))
                .contains("lambert.openstreetmap.de");
    }

    @Test
    void announcedHost_anInstanceThatNamesNoServer_isEmpty() {
        assertThat(OverpassSlots.announcedHost("Rate limit: 2\n2 slots available now.\n"))
                .isEmpty();
    }

    @Test
    void interpreterOn_anotherHost_keepsTheSchemePortAndPath() {
        assertThat(OverpassSlots.interpreterOn("http://localhost:8123/api/interpreter", "gall.openstreetmap.de"))
                .isEqualTo("http://gall.openstreetmap.de:8123/api/interpreter");
        assertThat(OverpassSlots.interpreterOn("https://overpass-api.de/api/interpreter", "lambert.openstreetmap.de"))
                .isEqualTo("https://lambert.openstreetmap.de/api/interpreter");
    }
}
