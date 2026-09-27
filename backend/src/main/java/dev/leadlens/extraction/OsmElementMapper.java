package dev.leadlens.extraction;

import com.google.common.net.InternetDomainName;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns one Overpass element into a candidate (docs/09: structured sources need no LLM). A pure function of its
 * input, so {@code extraction} stays a leaf module (ADR-0012).
 */
@Component
public class OsmElementMapper {

    private static final Logger log = LoggerFactory.getLogger(OsmElementMapper.class);
    private static final PhoneNumberUtil PHONES = PhoneNumberUtil.getInstance();

    /** Never treat a provider's domain as the company's own (docs/09 §5). */
    private static final Set<String> GENERIC_DOMAINS = Set.of(
            "google.com",
            "facebook.com",
            "instagram.com",
            "linkedin.com",
            "wordpress.com",
            "wixsite.com",
            "jimdo.com",
            "jimdofree.com",
            "webnode.de",
            "business.site",
            "sites.google.com",
            "gmail.com",
            "t-online.de",
            "web.de",
            "gmx.de",
            "gmx.net");

    private final ObjectMapper json = new ObjectMapper();

    /**
     * @return empty when the element cannot become an organization, which today means it has no name
     */
    public Optional<OrganizationCandidate> map(UUID rawDocumentId, String elementJson) {
        JsonNode element = json.readTree(elementJson);
        JsonNode tags = element.path("tags");
        if (isPowerPlant(tags)) {
            return operatorOf(rawDocumentId, element, tags);
        }
        String name = text(tags, "name");
        if (name == null) {
            return Optional.empty();
        }

        String website = firstText(tags, "website", "contact:website", "url");
        String domain = website == null ? null : registrableDomain(website).orElse(null);

        List<String> phones = new ArrayList<>();
        for (String key : List.of("phone", "contact:phone", "contact:mobile")) {
            String raw = text(tags, key);
            if (raw != null) {
                toE164(raw).ifPresent(phones::add);
            }
        }

        List<String> emails = new ArrayList<>();
        for (String key : List.of("email", "contact:email")) {
            String raw = text(tags, key);
            if (raw != null && raw.contains("@")) {
                emails.add(raw.trim().toLowerCase(Locale.ROOT));
            }
        }

        Set<String> aliases = new LinkedHashSet<>();
        for (String key : List.of("operator", "brand", "alt_name", "official_name")) {
            String alias = text(tags, key);
            if (alias != null && !alias.equalsIgnoreCase(name)) {
                aliases.add(alias);
            }
        }

        return Optional.of(OrganizationCandidate.fromOsm(
                rawDocumentId,
                name,
                List.copyOf(aliases),
                website,
                domain,
                List.copyOf(new LinkedHashSet<>(phones)),
                List.copyOf(new LinkedHashSet<>(emails)),
                address(tags),
                coordinate(element, "lat"),
                coordinate(element, "lon"),
                osmId(element)));
    }

    /**
     * A wind farm or a solar park is a place, not a company. What we want is the company behind it, which OSM
     * records as {@code operator}: the park becomes a location of that company.
     *
     * <p>Only an operator that is recognisably an organization is taken: a legal form, or a word no private person
     * is named after. Smaller parks are often run by a farmer under their own name, and docs/12 does not allow a
     * private person to become a lead.
     */
    private Optional<OrganizationCandidate> operatorOf(UUID rawDocumentId, JsonNode element, JsonNode tags) {
        String operator = text(tags, "operator");
        if (operator == null || !looksLikeAnOrganization(operator)) {
            log.debug("Power plant {} has no operator that is an organization", osmId(element));
            return Optional.empty();
        }
        String website = firstText(tags, "operator:website", "website", "contact:website");
        String domain = website == null ? null : registrableDomain(website).orElse(null);
        return Optional.of(OrganizationCandidate.fromOsm(
                        rawDocumentId,
                        operator,
                        List.of(),
                        website,
                        domain,
                        List.of(),
                        List.of(),
                        address(tags),
                        coordinate(element, "lat"),
                        coordinate(element, "lon"),
                        osmId(element))
                .asSiteOperator());
    }

    private static boolean isPowerPlant(JsonNode tags) {
        return text(tags, "plant:source") != null || "plant".equals(text(tags, "power"));
    }

    /** Words that name an organization, never a person: Stadtwerke Münster, Bürgerwindpark Lindenau. */
    private static final List<String> ORGANIZATION_WORDS = List.of(
            "stadtwerke",
            "werke",
            "energie",
            "energy",
            "power",
            "wind",
            "solar",
            "sonne",
            "park",
            "kraftwerk",
            "versorgung",
            "netz",
            "gemeinde",
            "stadt",
            "kreis",
            "genossenschaft",
            "bürger",
            "buerger",
            "invest",
            "holding",
            "projekt",
            "gesellschaft",
            "verband",
            "fonds",
            "strom",
            "biogas",
            "bioenergie");

    static boolean looksLikeAnOrganization(String operator) {
        if (dev.leadlens.extraction.rules.RuleExtractor.legalFormOf(operator).isPresent()) {
            return true;
        }
        String lower = operator.toLowerCase(Locale.GERMAN);
        return ORGANIZATION_WORDS.stream().anyMatch(lower::contains);
    }

    private static OrganizationCandidate.@Nullable Address address(JsonNode tags) {
        OrganizationCandidate.Address address = new OrganizationCandidate.Address(
                street(tags),
                text(tags, "addr:postcode"),
                text(tags, "addr:city"),
                Optional.ofNullable(text(tags, "addr:country")).orElse("DE"));
        return address.isEmpty() ? null : address;
    }

    private static @Nullable String street(JsonNode tags) {
        String street = text(tags, "addr:street");
        if (street == null) {
            return text(tags, "addr:place");
        }
        String houseNumber = text(tags, "addr:housenumber");
        return houseNumber == null ? street : street + " " + houseNumber;
    }

    /** Nodes carry lat/lon directly; ways and relations carry a {@code center} because the query asks for it. */
    private static @Nullable Double coordinate(JsonNode element, String field) {
        if (element.has(field)) {
            return element.path(field).asDouble();
        }
        JsonNode center = element.path("center");
        return center.has(field) ? center.path(field).asDouble() : null;
    }

    private static @Nullable String osmId(JsonNode element) {
        String type = element.path("type").asString("");
        long id = element.path("id").asLong(0);
        return type.isEmpty() || id == 0 ? null : type + "/" + id;
    }

    /** eTLD+1, e.g. {@code www.rheinlager.example} to {@code rheinlager.example} (docs/09 §5). */
    static Optional<String> registrableDomain(String website) {
        try {
            String host = URI.create(website.trim()).getHost();
            if (host == null) {
                return Optional.empty();
            }
            InternetDomainName domain = InternetDomainName.from(host.toLowerCase(Locale.ROOT));
            if (!domain.isUnderPublicSuffix()) {
                return Optional.empty();
            }
            String registrable = domain.topPrivateDomain().toString();
            return GENERIC_DOMAINS.contains(registrable) ? Optional.empty() : Optional.of(registrable);
        } catch (RuntimeException e) {
            log.debug("Could not read a domain from '{}': {}", website, e.getMessage());
            return Optional.empty();
        }
    }

    /** Normalises to E.164 so two sightings of the same number match (docs/09 §5 rule 3). */
    static Optional<String> toE164(String raw) {
        try {
            return Optional.of(PHONES.format(PHONES.parse(raw, "DE"), PhoneNumberFormat.E164));
        } catch (NumberParseException e) {
            return Optional.empty();
        }
    }

    private static @Nullable String text(JsonNode tags, String key) {
        JsonNode value = tags.path(key);
        if (value.isMissingNode() || value.asString("").isBlank()) {
            return null;
        }
        return value.asString().trim();
    }

    private static @Nullable String firstText(JsonNode tags, String... keys) {
        for (String key : keys) {
            String value = text(tags, key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }
}
