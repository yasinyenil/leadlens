package dev.leadlens.organization.internal;

import dev.leadlens.organization.OrganizationUpserted;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Classifies after every sighting (docs/09 §4 runs categorization after entity resolution). Asynchronous and
 * replayable like the other listeners: a crash between sighting and classification repeats the classification.
 */
@Component
class ClassificationListener {

    private final ClassificationService classifications;

    ClassificationListener(ClassificationService classifications) {
        this.classifications = classifications;
    }

    @ApplicationModuleListener
    void on(OrganizationUpserted event) {
        classifications.classify(event.organizationId(), event.campaignId());
    }
}
