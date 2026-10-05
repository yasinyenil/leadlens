package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignStatus;
import java.util.Collection;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data derives the queries from the method names (≈ a generic repository in EF Core, minus the boilerplate).
 *
 * <p>Pagination is by page number over the time-ordered UUIDv7 primary key, so the order is the order campaigns were
 * created in. {@code Page} ≈ a tuple of the rows and a {@code count(*)}: Spring Data runs the second query itself
 * (S3-21).
 */
interface CampaignRepository extends JpaRepository<CampaignEntity, UUID> {

    Page<CampaignEntity> findByStatusNot(CampaignStatus status, Pageable pageable);

    Page<CampaignEntity> findByIdIn(Collection<UUID> ids, Pageable pageable);

    Page<CampaignEntity> findByIdInAndStatusNot(Collection<UUID> ids, CampaignStatus status, Pageable pageable);
}
