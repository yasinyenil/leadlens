package dev.leadlens.organization.internal;

import java.util.UUID;

/**
 * How a crawled page reaches the local LLM. Separated so the extraction can run on a background worker instead of on
 * the event listener's thread (ADR-0003), and can still run inline in tests.
 */
interface ExtractionDispatcher {

    void dispatch(UUID documentId, UUID campaignId);
}
