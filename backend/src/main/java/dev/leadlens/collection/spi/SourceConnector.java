package dev.leadlens.collection.spi;

import dev.leadlens.campaign.SourceType;
import java.util.stream.Stream;

/**
 * A data source (docs/08). Implementations fetch politely through {@code shared.http.PoliteHttpClient} and return
 * drafts lazily, so a large result set never has to fit in memory at once.
 */
public interface SourceConnector {

    SourceType type();

    Stream<RawDocumentDraft> fetch(CampaignRunContext context);
}
