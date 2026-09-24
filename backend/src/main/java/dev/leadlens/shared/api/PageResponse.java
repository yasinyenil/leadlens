package dev.leadlens.shared.api;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Cursor page as docs/10 defines it: {@code {items, nextCursor}}. The cursor is the id of the last item, which works
 * because ids are time-ordered UUIDv7 ({@code dev.leadlens.shared.Uuids}).
 *
 * @param nextCursor null when this was the last page
 */
public record PageResponse<T>(List<T> items, @Nullable String nextCursor) {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;

    public static int sanitiseLimit(@Nullable Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }
}
