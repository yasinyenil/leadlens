package dev.leadlens.lead.internal;

import dev.leadlens.campaign.CampaignPlans;
import dev.leadlens.compliance.SuppressionKeys;
import dev.leadlens.compliance.SuppressionKind;
import dev.leadlens.compliance.Suppressions;
import dev.leadlens.organization.OrganizationExport;
import dev.leadlens.organization.OrganizationSearch;
import dev.leadlens.shared.Uuids;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The CSV export of docs/10 (S3-02): the leads of a campaign, filtered like the table, as a file German Excel opens
 * without an import dialog (UTF-8 with BOM, semicolons).
 *
 * <p>The suppression list of docs/12 applies to every row: a company suppressed by its domain or register entry is
 * left out altogether, a suppressed email, phone number or person is left out of its row. Every exported lead gets an
 * EXPORT entry in its history, so it is always clear what left the system and when.
 */
@Service
class LeadExportService {

    private static final Logger log = LoggerFactory.getLogger(LeadExportService.class);

    /** A spreadsheet, not a data dump: beyond this the filter should be narrower. */
    static final int MAX_ROWS = 20_000;

    static final List<String> HEADER = List.of(
            "Company",
            "Legal form",
            "Street",
            "Postal code",
            "City",
            "Website",
            "Phone",
            "Email",
            "Contact persons",
            "Commercial register",
            "Category",
            "Score",
            "Status",
            "First seen",
            "Sources");

    /** docs/12: attribution in exports. The names the sources' licences ask for. */
    private static final Map<String, String> SOURCE_NAMES = Map.of(
            "OSM", "OpenStreetMap contributors (ODbL)",
            "JOBSUCHE", "Bundesagentur für Arbeit",
            "WEBSITE", "Company website",
            "CSV", "CSV import",
            "PLACES", "Google Places",
            "WIKIDATA", "Wikidata (CC0)");

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneId.of("Europe/Berlin"));

    private final LeadRepository leads;
    private final OrganizationSearch search;
    private final OrganizationExport organizations;
    private final Suppressions suppressions;
    private final CampaignPlans campaigns;
    private final JdbcClient jdbc;

    LeadExportService(
            LeadRepository leads,
            OrganizationSearch search,
            OrganizationExport organizations,
            Suppressions suppressions,
            CampaignPlans campaigns,
            JdbcClient jdbc) {
        this.leads = leads;
        this.search = search;
        this.organizations = organizations;
        this.suppressions = suppressions;
        this.campaigns = campaigns;
        this.jdbc = jdbc;
    }

    @Transactional
    Export export(UUID campaignId, LeadService.LeadFilter filter, @Nullable String user) {
        String campaignName = campaigns
                .find(campaignId)
                .map(CampaignPlans.RunPlan::name)
                .orElseThrow(() -> new ResourceNotFoundException("No campaign " + campaignId));
        OrganizationSearch.Filter organizationFilter = filter.organizationFilter(campaignId);
        List<UUID> matching = organizationFilter.isEmpty() ? null : search.matching(organizationFilter);
        List<LeadRepository.LeadRow> rows = matching != null && matching.isEmpty()
                ? List.of()
                : leads.page(
                        campaignId,
                        matching,
                        filter.status(),
                        filter.minScore(),
                        filter.seenFrom(),
                        filter.seenTo(),
                        null,
                        MAX_ROWS + 1);
        if (rows.size() > MAX_ROWS) {
            throw new IllegalArgumentException(
                    "More than " + MAX_ROWS + " leads match. Narrow the filter, e.g. by status or minimum score");
        }

        List<UUID> organizationIds =
                rows.stream().map(LeadRepository.LeadRow::organizationId).toList();
        Map<UUID, OrganizationExport.Row> companies = organizations.rows(organizationIds);
        Map<UUID, String> categories = search.categoryLabels(campaignId, organizationIds);
        Suppressions.Matcher suppressed = suppressions.matcher();

        StringWriter csv = new StringWriter();
        csv.write('﻿'); // BOM: Excel reads the umlauts as UTF-8 only with it
        List<UUID> exported = new ArrayList<>();
        int left = 0;
        try (CSVPrinter printer = new CSVPrinter(csv, format())) {
            printer.printRecord(HEADER);
            for (LeadRepository.LeadRow lead : rows) {
                OrganizationExport.Row company = companies.get(lead.organizationId());
                if (company == null) {
                    continue;
                }
                if (isSuppressed(company, suppressed)) {
                    left++;
                    continue;
                }
                printer.printRecord(record(lead, company, categories.get(company.id()), suppressed));
                exported.add(lead.id());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        recordExport(exported, user);
        log.info(
                "Exported {} leads of campaign {} ({} left out by the suppression list)",
                exported.size(),
                campaignId,
                left);
        return new Export(fileName(campaignName), csv.toString(), exported.size(), left);
    }

    /** A company is left out entirely when its domain or register entry is on the list. */
    private static boolean isSuppressed(OrganizationExport.Row company, Suppressions.Matcher suppressed) {
        if (company.domain() != null && suppressed.isSuppressed(SuppressionKind.DOMAIN, company.domain())) {
            return true;
        }
        if (company.website() != null && suppressed.isSuppressed(SuppressionKind.DOMAIN, company.website())) {
            return true;
        }
        return company.registerCourt() != null
                && company.registerNumber() != null
                && suppressed.isSuppressed(
                        SuppressionKind.ORG_REGISTER,
                        SuppressionKeys.register(company.registerCourt(), company.registerNumber()));
    }

    private static List<String> record(
            LeadRepository.LeadRow lead,
            OrganizationExport.Row company,
            @Nullable String category,
            Suppressions.Matcher suppressed) {
        String phones = company.phones().stream()
                .filter(phone -> !suppressed.isSuppressed(SuppressionKind.PHONE, phone))
                .map(LeadExportService::readablePhone)
                .collect(Collectors.joining(", "));
        String emails = company.emails().stream()
                .filter(email -> !suppressed.isSuppressed(SuppressionKind.EMAIL, email))
                .collect(Collectors.joining(", "));
        String people = company.people().stream()
                .filter(person -> !suppressed.isSuppressed(
                        SuppressionKind.PERSON_NAME_ORG, SuppressionKeys.person(person.fullName(), company.id())))
                .map(person ->
                        person.role() == null ? person.fullName() : person.fullName() + " (" + person.role() + ")")
                .collect(Collectors.joining("; "));
        String register = company.registerCourt() == null || company.registerNumber() == null
                ? ""
                : company.registerCourt() + " " + company.registerNumber();
        String sources = company.sources().stream()
                .map(source -> SOURCE_NAMES.getOrDefault(source, source))
                .collect(Collectors.joining("; "));
        List<String> values = new ArrayList<>();
        values.add(safe(company.name()));
        values.add(safe(company.legalForm()));
        values.add(safe(company.street()));
        values.add(safe(company.postalCode()));
        values.add(safe(company.city()));
        values.add(safe(company.website()));
        values.add(phones); // built from normalised numbers only, see readablePhone
        values.add(safe(emails));
        values.add(safe(people));
        values.add(safe(register));
        values.add(safe(category));
        values.add(String.valueOf(lead.score()));
        values.add(lead.status());
        values.add(DATE.format(lead.firstSeenAt()));
        values.add(safe(sources));
        return values;
    }

    private void recordExport(List<UUID> leadIds, @Nullable String user) {
        String body = "Exported to CSV with " + leadIds.size() + (leadIds.size() == 1 ? " lead" : " leads");
        for (UUID leadId : leadIds) {
            jdbc.sql("""
                            insert into lead_activity (id, lead_id, type, body, created_by)
                            values (:id, :leadId, 'EXPORT', :body, :user)
                            """)
                    .param("id", Uuids.v7())
                    .param("leadId", leadId)
                    .param("body", body)
                    .param("user", user)
                    .update();
        }
    }

    /**
     * Semicolons and CRLF, as German Excel writes and expects them.
     */
    private static CSVFormat format() {
        return CSVFormat.EXCEL.builder().setDelimiter(';').get();
    }

    /**
     * CSV injection (OWASP): a cell starting with = + - @ or a control character is a formula to a spreadsheet, and
     * company names and addresses come from the web. A leading apostrophe makes it text.
     */
    static String safe(@Nullable String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        return first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r'
                ? "'" + value
                : value;
    }

    /**
     * "+492151555123" → "+49 2151 555123": readable, and with spaces a spreadsheet keeps it as text instead of turning
     * it into the number 492151555123. The values are E.164 from the pipeline, digits and a plus only, so no formula.
     */
    static String readablePhone(String e164) {
        try {
            var util = com.google.i18n.phonenumbers.PhoneNumberUtil.getInstance();
            return util.format(
                    util.parse(e164, "DE"),
                    com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat.INTERNATIONAL);
        } catch (com.google.i18n.phonenumbers.NumberParseException notAPhone) {
            return e164.replaceAll("[^0-9+ ]", "");
        }
    }

    static String fileName(String campaignName) {
        String slug = campaignName
                .toLowerCase(java.util.Locale.GERMAN)
                .replace("ä", "ae")
                .replace("ö", "oe")
                .replace("ü", "ue")
                .replace("ß", "ss")
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        return "leads-" + (slug.isEmpty() ? "campaign" : slug) + "-"
                + java.time.LocalDate.now(ZoneId.of("Europe/Berlin")) + ".csv";
    }

    /** @param suppressed companies left out because their domain or register entry is on the list */
    record Export(String fileName, String content, int rows, int suppressed) {}
}
