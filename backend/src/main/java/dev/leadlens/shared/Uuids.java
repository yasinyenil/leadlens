package dev.leadlens.shared;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

/**
 * UUIDv7 (RFC 9562): 48 bit Unix milliseconds, then randomness. The JDK only ships v3/v4, so we generate them here
 * (docs/07: "UUIDv7 generated in Java, which keeps them time-ordered and index-friendly").
 *
 * <p>Time-ordered keys keep B-tree inserts at the right edge of the index, unlike random v4 keys. ≈ what a sequential
 * GUID (`NEWSEQUENTIALID()` / EF Core's `SequentialGuidValueGenerator`) does in SQL Server.
 *
 * <p>A {@code final} class with a private constructor ≈ a C# {@code static class}.
 */
public final class Uuids {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long VERSION_7 = 0x7000L;
    private static final long VARIANT_RFC_9562 = 0x8000_0000_0000_0000L;

    private Uuids() {}

    /** A new time-ordered UUIDv7 for "now". */
    public static UUID v7() {
        return v7(Instant.now());
    }

    /** A new time-ordered UUIDv7 for the given instant. Package-private timestamps keep tests deterministic. */
    static UUID v7(Instant instant) {
        byte[] random = new byte[10];
        RANDOM.nextBytes(random);

        long timestamp = instant.toEpochMilli() & 0xFFFF_FFFF_FFFFL;
        long randomA = ((random[0] & 0x0FL) << 8) | (random[1] & 0xFFL);
        long mostSignificantBits = (timestamp << 16) | VERSION_7 | randomA;

        long randomB = 0L;
        for (int i = 2; i < random.length; i++) {
            randomB = (randomB << 8) | (random[i] & 0xFFL);
        }
        long leastSignificantBits = (randomB & 0x3FFF_FFFF_FFFF_FFFFL) | VARIANT_RFC_9562;

        return new UUID(mostSignificantBits, leastSignificantBits);
    }

    /** The creation time encoded in a UUIDv7. */
    public static Instant timestampOf(UUID uuid) {
        if (uuid.version() != 7) {
            throw new IllegalArgumentException("not a UUIDv7: " + uuid);
        }
        return Instant.ofEpochMilli(uuid.getMostSignificantBits() >>> 16);
    }
}
