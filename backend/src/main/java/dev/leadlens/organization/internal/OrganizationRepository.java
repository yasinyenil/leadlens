package dev.leadlens.organization.internal;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Lookups for the entity resolution rules of docs/09 §5. Merged records are never matched again. */
interface OrganizationRepository extends JpaRepository<OrganizationEntity, UUID> {

    Optional<OrganizationEntity> findByDomainAndMergedIntoIsNull(String domain);

    Optional<OrganizationEntity> findByRegisterCourtAndRegisterNumberAndMergedIntoIsNull(
            String registerCourt, String registerNumber);
}
