package dev.leadlens.organization.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Wire format of the organization profile (docs/10, docs/11). */
final class OrganizationDtos {

    private OrganizationDtos() {}

    /**
     * Everything the profile page shows.
     *
     * @param staffingAgency a Personaldienstleister (S2-02): its job postings are not intent signals; why it was
     *     flagged is the provenance entry of field {@code is_staffing_agency}
     * @param wzCode WZ 2008 division (docs/09 §4), e.g. 52; {@code wzLabel} is its German title
     * @param categories the campaign categories the organization is in, best first (S2-03)
     * @param provenance one entry per field that some document proved, which is what the source icons in the UI
     *     hang off (docs/11)
     */
    @Schema(name = "OrganizationProfile")
    record OrganizationProfile(
            UUID id,
            String name,
            @Nullable String legalForm,
            @Nullable String registerCourt,
            @Nullable String registerNumber,
            @Nullable String vatId,
            @Nullable String domain,
            @Nullable String description,
            @Nullable String employeeRange,
            boolean staffingAgency,
            @Nullable String wzCode,
            @Nullable String wzLabel,
            List<CategoryView> categories,
            Instant createdAt,
            List<LocationView> locations,
            List<ContactView> contacts,
            List<PersonView> people,
            List<String> aliases,
            List<SignalView> signals,
            List<ProvenanceView> provenance) {}

    /**
     * One intent signal, newest first on the profile (docs/11: signals timeline).
     *
     * @param type JOB_POSTING, NEW_LOCATION, WEBSITE_CHANGE or MANUAL
     * @param url where the operator can see it, e.g. the posting on arbeitsagentur.de
     */
    @Schema(name = "OrganizationSignal")
    record SignalView(String type, String title, @Nullable String url, Instant occurredAt) {}

    @Schema(name = "OrganizationLocation")
    record LocationView(
            UUID id,
            String kind,
            @Nullable String street,
            @Nullable String postalCode,
            @Nullable String city,
            String countryCode,
            @Nullable Double latitude,
            @Nullable Double longitude) {}

    /**
     * @param id needed to be able to remove the row again (S3-18)
     * @param generic true for a switchboard or info@ address, which docs/12 treats as company data
     */
    @Schema(name = "OrganizationContact")
    record ContactView(UUID id, String type, String value, boolean generic) {}

    /** docs/12 allows exactly this: the name, the business role and when the source last confirmed it. */
    @Schema(name = "OrganizationPerson")
    record PersonView(String fullName, @Nullable String role, Instant lastConfirmedAt) {}

    /**
     * Where one field came from.
     *
     * @param method RULE, LLM, MANUAL or SOURCE_FIELD
     * @param evidence the line of source text the value stands on; null for structured sources, where the value was
     *     a field and there is no sentence to quote
     * @param sourceUrl the page it was read from, so the user can check it
     */
    @Schema(name = "FieldProvenance")
    record ProvenanceView(
            String field,
            String source,
            String method,
            @Nullable Float confidence,
            Instant observedAt,
            @Nullable String evidence,
            @Nullable String sourceUrl) {}

    /**
     * A category the organization is in, within one campaign.
     *
     * @param confidence the model's confidence, 1.0 when a person assigned it
     */
    @Schema(name = "OrganizationCategory")
    record CategoryView(UUID campaignId, String code, String label, float confidence) {}

    /** One entry of the review queue (docs/10 {@code GET /review/unclassified}). */
    @Schema(name = "UnclassifiedOrganization")
    record UnclassifiedView(
            UUID organizationId,
            String name,
            @Nullable String description,
            @Nullable String city,
            Instant classifiedAt) {}

    /** The review queue's answer: the categories a person puts the organization into. */
    @Schema(name = "AssignCategories")
    record AssignCategories(
            @jakarta.validation.constraints.NotNull UUID campaignId,
            @jakarta.validation.constraints.NotEmpty List<@jakarta.validation.constraints.NotBlank String> codes) {}

    /**
     * A correction a person makes on the profile (S3-18). Every field is optional: what is not sent stays as it is,
     * and an empty string clears a value the sources got wrong. The name cannot be cleared — a company without a
     * name is not a company.
     */
    @Schema(name = "PatchOrganization")
    record PatchOrganization(
            @Nullable @Size(min = 1, max = 300) String name,
            @Nullable @Size(max = 100) String legalForm,
            @Nullable @Size(max = 200) String registerCourt,
            @Nullable @Size(max = 100) String registerNumber,
            @Nullable @Size(max = 40) String vatId,
            @Nullable @Size(max = 253) String domain,
            @Nullable @Size(max = 4000) String description,

            @Nullable @Pattern(regexp = "|1-9|10-49|50-249|250-999|1000\\+") String employeeRange,

            @Nullable Boolean staffingAgency) {}

    /**
     * A contact point a person adds (S3-18), e.g. the website the crawler never found.
     *
     * @param type PHONE, EMAIL, WEBSITE, FAX or FORM_URL
     * @param generic whether this reaches the company rather than one person; docs/12 only allows us to keep the
     *     company's own details this way
     */
    @Schema(name = "NewContact")
    record NewContact(
            @NotBlank @Pattern(regexp = "PHONE|EMAIL|WEBSITE|FAX|FORM_URL") String type,

            @NotBlank @Size(max = 500) String value,
            @Nullable Boolean generic) {}

    /**
     * An address a person adds (S3-18). Coordinates are not given: the geocoding job looks them up, which is what
     * puts the company on the map.
     *
     * @param kind HQ, BRANCH, WAREHOUSE or UNKNOWN
     */
    @Schema(name = "NewLocation")
    record NewLocation(
            @Nullable @Pattern(regexp = "HQ|BRANCH|WAREHOUSE|UNKNOWN") String kind,

            @Nullable @Size(max = 300) String street,
            @Nullable @Size(max = 20) String postalCode,
            @Nullable @Size(max = 200) String city,
            @Nullable @Size(min = 2, max = 2) String countryCode) {}

    /** One entry of "similar companies": cosine similarity of the embeddings, 1.0 being identical text. */
    @Schema(name = "SimilarOrganization")
    record SimilarView(
            UUID organizationId, String name, @Nullable String city, float similarity) {}

    /**
     * One pair of the merge review (docs/11: side-by-side with the match reasons).
     *
     * @param rule NAME_CITY or EMBEDDING (docs/09 §5 rule 5)
     */
    @Schema(name = "MergeCandidate")
    record MergeCandidateView(
            UUID id, String rule, String reason, @Nullable Float similarity, MergeSide left, MergeSide right) {}

    /** What the operator compares: the facts that make two records one company, or two. */
    @Schema(name = "MergeSide")
    record MergeSide(
            UUID organizationId,
            String name,
            @Nullable String legalForm,
            @Nullable String domain,
            @Nullable String register,
            @Nullable String address,
            List<String> phones,
            List<String> sources) {}

    @Schema(name = "MergeResult")
    record MergeResult(UUID survivorId) {}
}
