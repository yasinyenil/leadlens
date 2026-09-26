package dev.leadlens.organization;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What a lead export shows about each company (S3-02). Read-only; which rows are exported and what is suppressed is
 * decided by the caller, this only supplies the facts.
 */
public interface OrganizationExport {

    /** @return one row per id that exists, keyed by id */
    Map<UUID, Row> rows(List<UUID> organizationIds);

    /**
     * @param street the first location's, like the leads table
     * @param sources the sources the company's data came from (OSM, JOBSUCHE, WEBSITE, CSV, …), for the attribution
     */
    record Row(
            UUID id,
            String name,
            @Nullable String legalForm,
            @Nullable String registerCourt,
            @Nullable String registerNumber,
            @Nullable String domain,
            @Nullable String website,
            @Nullable String street,
            @Nullable String postalCode,
            @Nullable String city,
            List<String> phones,
            List<String> emails,
            List<Person> people,
            List<String> sources) {

        public Row {
            phones = List.copyOf(phones);
            emails = List.copyOf(emails);
            people = List.copyOf(people);
            sources = List.copyOf(sources);
        }
    }

    record Person(String fullName, @Nullable String role) {}
}
