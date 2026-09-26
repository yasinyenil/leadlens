package dev.leadlens.organization.internal;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.collection.RawDocuments;
import dev.leadlens.extraction.CsvRowMapper;
import dev.leadlens.extraction.ExtractionResult;
import dev.leadlens.extraction.ImpressumExtractor;
import dev.leadlens.extraction.JobPosting;
import dev.leadlens.extraction.JobPostingMapper;
import dev.leadlens.extraction.OrganizationCandidate;
import dev.leadlens.extraction.OsmElementMapper;
import dev.leadlens.extraction.WikidataEntityMapper;
import java.time.Clock;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Turns a stored document into an organization (docs/02 data flow).
 *
 * <p>{@code @ApplicationModuleListener} ≈ a queue consumer: it runs after the publishing transaction commits, in its
 * own transaction, and the Modulith event registry keeps the event until this method succeeds. A crash in between
 * therefore replays it instead of losing the document.
 *
 * <p>The orchestration lives here rather than in {@code extraction}, which stays a pure mapper (ADR-0012).
 */
@Component
class RawDocumentListener {

    private static final Logger log = LoggerFactory.getLogger(RawDocumentListener.class);

    private final RawDocuments documents;
    private final OsmElementMapper osm;
    private final ImpressumExtractor impressum;
    private final JobPostingMapper jobPostings;
    private final CsvRowMapper csvRows;
    private final WikidataEntityMapper wikidata;
    private final OrganizationService organizations;
    private final Clock clock = Clock.systemUTC();

    RawDocumentListener(
            RawDocuments documents,
            OsmElementMapper osm,
            ImpressumExtractor impressum,
            JobPostingMapper jobPostings,
            CsvRowMapper csvRows,
            WikidataEntityMapper wikidata,
            OrganizationService organizations) {
        this.documents = documents;
        this.osm = osm;
        this.impressum = impressum;
        this.jobPostings = jobPostings;
        this.csvRows = csvRows;
        this.wikidata = wikidata;
        this.organizations = organizations;
    }

    @ApplicationModuleListener
    void on(RawDocumentStored event) {
        Optional<RawDocuments.StoredDocument> found = documents.find(event.documentId());
        if (found.isEmpty()) {
            log.warn("Document {} disappeared before it could be processed", event.documentId());
            return;
        }
        RawDocuments.StoredDocument document = found.get();

        switch (event.source()) {
            case OSM -> fromOsm(event, document);
            case WEBSITE -> fromWebsite(event, document);
            case JOBSUCHE -> fromJobPosting(event, document);
            case CSV -> fromCsv(event, document);
            case WIKIDATA -> fromWikidata(event, document);
            // discovery only (ADR-0008): the document holds a place id, the organization comes from the crawled website
            case PLACES ->
                log.debug("Place {} recorded; its website, if any, was sent to the crawler", event.externalId());
            default -> log.debug("No extractor for source {} yet", event.source());
        }
    }

    private void fromOsm(RawDocumentStored event, RawDocuments.StoredDocument document) {
        Optional<OrganizationCandidate> candidate = osm.map(event.documentId(), document.content());
        if (candidate.isEmpty()) {
            log.debug("OSM element {} has nothing to map", event.externalId());
            return;
        }
        organizations.upsert(candidate.get(), event.campaignId(), SourceType.OSM);
    }

    /** An imported list row (S2-10): mapped at upload, so no extraction beyond normalising the values. */
    private void fromCsv(RawDocumentStored event, RawDocuments.StoredDocument document) {
        csvRows.map(event.documentId(), document.content())
                .ifPresent(candidate -> organizations.upsert(candidate, event.campaignId(), SourceType.CSV));
    }

    /** A company item (S3-09): structured like OSM, so mapped without the LLM; its website is then crawled as usual. */
    private void fromWikidata(RawDocumentStored event, RawDocuments.StoredDocument document) {
        wikidata.map(event.documentId(), document.content())
                .ifPresent(candidate -> organizations.upsert(candidate, event.campaignId(), SourceType.WIKIDATA));
    }

    private void fromJobPosting(RawDocumentStored event, RawDocuments.StoredDocument document) {
        Optional<JobPosting> posting = jobPostings.map(event.documentId(), document.content(), clock.instant());
        if (posting.isEmpty()) {
            log.debug("Job posting {} names no employer", event.externalId());
            return;
        }
        organizations.recordJobPosting(posting.get(), event.campaignId());
    }

    private void fromWebsite(RawDocumentStored event, RawDocuments.StoredDocument document) {
        if (!ImpressumExtractor.isLegalNotice(document.url(), document.cleanText())) {
            // An about or careers page costs a full LLM call and says nothing about who the company legally is.
            // Those pages are kept for the categorisation of S2-03 and the signals of S2-01.
            log.debug("{} is not a legal notice; skipping extraction", event.externalId());
            return;
        }
        Optional<ExtractionResult> result = impressum.extract(event.documentId(), document.url(), document.cleanText());
        if (result.isEmpty()) {
            log.debug("No company could be read from {}", event.externalId());
            return;
        }
        if (!result.get().validationErrors().isEmpty()) {
            log.info(
                    "Dropped {} unverifiable field(s) from {}",
                    result.get().validationErrors().size(),
                    event.externalId());
        }
        organizations.upsert(result.get().candidate(), event.campaignId(), SourceType.WEBSITE);
    }
}
