package dev.leadlens.campaign.internal;

import dev.leadlens.shared.api.ResourceNotFoundException;
import java.util.UUID;

/** Mapped to 404 by the global error handler. */
class CampaignNotFoundException extends ResourceNotFoundException {

    CampaignNotFoundException(UUID id) {
        super("No campaign with id " + id);
    }
}
