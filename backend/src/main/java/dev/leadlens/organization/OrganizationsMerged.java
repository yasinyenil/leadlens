package dev.leadlens.organization;

import java.util.UUID;

/**
 * Two organizations turned out to be one company (docs/09 §5, S2-05). {@code merged} still exists, with
 * {@code merged_into} pointing at {@code survivor}; modules holding their own rows about organizations move them over.
 */
public record OrganizationsMerged(UUID survivor, UUID merged) {}
