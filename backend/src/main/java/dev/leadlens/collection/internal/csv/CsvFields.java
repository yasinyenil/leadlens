package dev.leadlens.collection.internal.csv;

import java.util.List;

/**
 * The LeadLens fields a CSV column can be mapped to (S2-10). The keys are also the field names of the stored row, so
 * {@code extraction.CsvRowMapper} reads exactly these.
 */
final class CsvFields {

    static final String NAME = "name";

    /** In the order the mapping form shows them; only {@link #NAME} is required. */
    static final List<String> ALL =
            List.of(NAME, "website", "street", "postalCode", "city", "phone", "email", "description");

    private CsvFields() {}
}
