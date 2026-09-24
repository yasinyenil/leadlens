package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data derives the queries from the method names (≈ a generic repository in EF Core, minus the boilerplate).
 *
 * <p>Pagination walks the time-ordered UUIDv7 primary key, so it stays stable while rows are inserted.
 */
interface CampaignRepository extends JpaRepository<CampaignEntity, UUID> {

    List<CampaignEntity> findByStatusNotOrderByIdAsc(CampaignStatus status, Limit limit);

    List<CampaignEntity> findByStatusNotAndIdGreaterThanOrderByIdAsc(CampaignStatus status, UUID after, Limit limit);

    List<CampaignEntity> findByOrderByIdAsc(Limit limit);

    List<CampaignEntity> findByIdGreaterThanOrderByIdAsc(UUID after, Limit limit);
}
