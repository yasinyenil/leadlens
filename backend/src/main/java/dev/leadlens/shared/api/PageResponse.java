package dev.leadlens.shared.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One page of a list as docs/10 defines it: {@code {items, page, pageSize, total, totalPages}}.
 *
 * <p>Offset pagination, not a cursor (S3-21). A cursor cannot say how many rows there are and cannot jump to page
 * seven, and the UI asks for both. The price is the one an OFFSET always pays: if rows are inserted or rescored
 * between two page loads, a row can be skipped or seen twice. For lists a person pages through by hand that is a
 * better trade than hiding the size of the result.
 *
 * @param total how many rows match in total, not just on this page
 * @param page the page in {@code items}, counted from 1
 */
public record PageResponse<T>(List<T> items, int page, int pageSize, long total) {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;

    public PageResponse {
        items = List.copyOf(items);
    }

    /**
     * How many pages the total makes at this page size; at least 1, so an empty list is still "page 1 of 1".
     *
     * <p>{@code @JsonProperty} because this is a derived value, not a record component: without it Jackson leaves
     * the method out and the client would have to repeat the arithmetic.
     */
    @JsonProperty("totalPages")
    public int totalPages() {
        return Math.max(1, (int) Math.ceilDiv(total, Math.max(1, pageSize)));
    }

    public static <T> PageResponse<T> empty(int page, int pageSize) {
        return new PageResponse<>(List.of(), page, pageSize, 0);
    }

    public static int sanitiseLimit(@Nullable Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    /** Page numbers come from a URL, so anything below 1 is read as the first page rather than refused. */
    public static int sanitisePage(@Nullable Integer page) {
        return page == null || page < 1 ? 1 : page;
    }

    public static int offset(int page, int pageSize) {
        return (sanitisePage(page) - 1) * pageSize;
    }
}
