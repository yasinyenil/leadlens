package dev.leadlens.organization.internal;

import dev.leadlens.campaign.CampaignTaxonomies;
import dev.leadlens.campaign.CampaignTaxonomies.Category;
import dev.leadlens.extraction.OrganizationClassifier;
import dev.leadlens.extraction.OrganizationClassifier.CategoryOption;
import dev.leadlens.extraction.OrganizationClassifier.Classification;
import dev.leadlens.extraction.OrganizationClassifier.Company;
import dev.leadlens.extraction.llm.LlmException;
import dev.leadlens.organization.OrganizationClassified;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sorts organizations into a campaign's categories and a WZ division (docs/09 §4). Orchestrated here, where the
 * organization data lives; {@code extraction} only gets the facts and the category list (ADR-0012).
 *
 * <p>An organization is classified again only when what the model would see changes: the name, the description, the
 * newest job titles or the campaign's categories. That keeps the second sighting of an unchanged OSM node from
 * costing another LLM call, and still lets the Impressum's description improve a guess made from a bare name.
 */
@Service
class ClassificationService {

    private static final Logger log = LoggerFactory.getLogger(ClassificationService.class);
    private static final int JOB_TITLES = 5;

    private final CampaignTaxonomies taxonomies;
    private final OrganizationClassifier classifier;
    private final OrganizationRepository organizations;
    private final ClassificationRepository classifications;
    private final OrganizationDetailRepository details;
    private final ApplicationEventPublisher events;

    ClassificationService(
            CampaignTaxonomies taxonomies,
            OrganizationClassifier classifier,
            OrganizationRepository organizations,
            ClassificationRepository classifications,
            OrganizationDetailRepository details,
            ApplicationEventPublisher events) {
        this.taxonomies = taxonomies;
        this.classifier = classifier;
        this.organizations = organizations;
        this.classifications = classifications;
        this.details = details;
        this.events = events;
    }

    /**
     * Classifies one organization for one campaign, if the campaign has categories and the input changed. A campaign
     * without a taxonomy costs nothing: there is nothing to sort into.
     */
    @Transactional
    void classify(UUID organizationId, UUID campaignId) {
        List<Category> categories = taxonomies.categories(campaignId);
        if (categories.isEmpty()) {
            return;
        }
        Optional<OrganizationEntity> found = organizations.findById(organizationId);
        if (found.isEmpty() || found.get().getMergedInto() != null) {
            return;
        }
        Optional<ClassificationRepository.State> state = classifications.find(organizationId, campaignId);
        if (state.isPresent() && "MANUAL".equals(state.get().status())) {
            return; // a person decided; the model does not get to overrule them
        }

        OrganizationEntity organization = found.get();
        Company company = new Company(
                organization.getName(),
                organization.getDescription(),
                classifications.recentJobTitles(organizationId, JOB_TITLES));
        String hash = hash(company, categories);
        if (state.isPresent() && hash.equals(state.get().inputHash())) {
            return;
        }

        Classification result;
        try {
            result = classifier.classify(company, options(categories));
        } catch (LlmException unreachable) {
            // Nothing is recorded, so the next sighting tries again. The organization is simply not sorted yet.
            log.warn("Could not classify organization {}: {}", organizationId, unreachable.getMessage());
            return;
        }

        Map<String, UUID> idByCode = categories.stream().collect(Collectors.toMap(Category::code, Category::id));
        Map<UUID, Double> accepted = new LinkedHashMap<>();
        result.categories().forEach(score -> accepted.put(idByCode.get(score.code()), score.confidence()));
        classifications.save(
                organizationId,
                campaignId,
                idByCode.values(),
                accepted,
                result.isUnclassified() ? "UNCLASSIFIED" : "CLASSIFIED",
                hash);
        if (result.wzCode() != null && classifications.fillWzCode(organizationId, result.wzCode())) {
            details.recordProvenance(organizationId, "wz_code", null, "LLM", 1.0, null);
        }
        events.publishEvent(new OrganizationClassified(organizationId, campaignId));
    }

    /**
     * The review queue's answer (docs/10): a person puts the organization into categories. Stored as MANUAL, which
     * the model never overwrites.
     */
    @Transactional
    void assign(UUID organizationId, UUID campaignId, List<String> codes) {
        if (!organizations.existsById(organizationId)) {
            throw new ResourceNotFoundException("No organization " + organizationId);
        }
        if (codes.isEmpty()) {
            throw new IllegalArgumentException("Pick at least one category");
        }
        Map<String, Category> byCode = taxonomies.categories(campaignId).stream()
                .collect(Collectors.toMap(Category::code, Function.identity()));
        Map<UUID, Double> assigned = new LinkedHashMap<>();
        for (String code : codes) {
            Category category = byCode.get(code);
            if (category == null) {
                throw new IllegalArgumentException("The campaign has no category " + code);
            }
            assigned.put(category.id(), 1.0);
        }
        classifications.save(
                organizationId,
                campaignId,
                byCode.values().stream().map(Category::id).toList(),
                assigned,
                "MANUAL",
                null);
        events.publishEvent(new OrganizationClassified(organizationId, campaignId));
    }

    private static List<CategoryOption> options(List<Category> categories) {
        return categories.stream()
                .map(category -> new CategoryOption(category.code(), category.label(), category.description()))
                .toList();
    }

    /** SHA-256 over everything the prompt is built from, in a fixed order. */
    private static String hash(Company company, List<Category> categories) {
        StringBuilder input = new StringBuilder()
                .append(company.name())
                .append('\u0000')
                .append(company.description() == null ? "" : company.description())
                .append('\u0000')
                .append(String.join("\u0001", company.activities()));
        categories.stream()
                .sorted(java.util.Comparator.comparing(Category::code))
                .forEach(category -> input.append('\u0000')
                        .append(category.code())
                        .append('\u0001')
                        .append(category.label())
                        .append('\u0001')
                        .append(category.description()));
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256").digest(input.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every JDK", e);
        }
    }
}
