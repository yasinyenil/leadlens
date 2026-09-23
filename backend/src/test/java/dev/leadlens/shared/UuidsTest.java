package dev.leadlens.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class UuidsTest {

    @Test
    void v7_generated_hasVersion7AndRfcVariant() {
        UUID uuid = Uuids.v7();

        assertThat(uuid.version()).isEqualTo(7);
        assertThat(uuid.variant()).isEqualTo(2); // 10xx, the RFC 9562 variant
    }

    @Test
    void v7_generated_encodesTheCurrentTimestamp() {
        Instant before = Instant.now();

        Instant encoded = Uuids.timestampOf(Uuids.v7());

        assertThat(encoded).isBetween(before.minusSeconds(1), Instant.now().plusSeconds(1));
    }

    @Test
    void v7_increasingInstants_sortsChronologicallyAsText() {
        Instant start = Instant.parse("2026-09-23T20:00:00Z");
        List<String> ids = IntStream.range(0, 50)
                .mapToObj(i -> Uuids.v7(start.plusMillis(i)).toString())
                .toList();

        assertThat(ids).isSorted();
    }

    @Test
    void v7_manyCalls_areUnique() {
        var ids =
                IntStream.range(0, 10_000).mapToObj(i -> Uuids.v7()).distinct().count();

        assertThat(ids).isEqualTo(10_000);
    }

    @Test
    void timestampOf_randomUuidV4_isRejected() {
        UUID v4 = UUID.randomUUID();

        assertThatThrownBy(() -> Uuids.timestampOf(v4))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not a UUIDv7");
    }
}
