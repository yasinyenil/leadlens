package dev.leadlens.organization.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Lookups for the entity resolution rules of docs/09 §5. Merged records are never matched again. */
interface OrganizationRepository extends JpaRepository<OrganizationEntity, UUID> {

    Optional<OrganizationEntity> findByDomainAndMergedIntoIsNull(String domain);

    /** Exact normalised name, for the site operator rule 4b of {@link OrganizationResolver}. */
    List<OrganizationEntity> findByNameNormalizedAndMergedIntoIsNull(String nameNormalized);

    Optional<OrganizationEntity> findByRegisterCourtAndRegisterNumberAndMergedIntoIsNull(
            String registerCourt, String registerNumber);

    /**
     * Rule 4: a similar name (pg_trgm similarity of the normalized names) at a location within {@code meters}. The
     * best-matching name wins when several qualify. ≈ a raw SQL query on a DbSet, with PostGIS doing the distance.
     *
     * <p>Two companies whose websites differ are two companies, however alike their names and addresses: a business
     * park full of "… Logistik GmbH" is exactly where this rule would otherwise go wrong.
     */
    @Query(value = """
            select o.*
              from organization o
              join location l on l.organization_id = o.id
             where o.merged_into is null
               and similarity(o.name_normalized, :nameNormalized) >= :minSimilarity
               and st_dwithin(l.geom, st_point(:longitude, :latitude, 4326)::geography, :meters)
               and (o.domain is null or cast(:domain as text) is null or o.domain = :domain)
             order by similarity(o.name_normalized, :nameNormalized) desc, o.created_at
             limit 1
            """, nativeQuery = true)
    Optional<OrganizationEntity> findSimilarNameNearby(
            @Param("nameNormalized") String nameNormalized,
            @Param("domain") @Nullable String domain,
            @Param("latitude") double latitude,
            @Param("longitude") double longitude,
            @Param("minSimilarity") double minSimilarity,
            @Param("meters") double meters);

    /**
     * Rule 3: the same phone number and a name at least somewhat alike. A shared switchboard number is common inside
     * a group of companies, which is why the name still has to agree a little.
     */
    @Query(value = """
            select o.*
              from organization o
              join contact_point c on c.organization_id = o.id and c.type = 'PHONE'
             where o.merged_into is null
               and c.value in (:phones)
               and similarity(o.name_normalized, :nameNormalized) >= :minSimilarity
             order by similarity(o.name_normalized, :nameNormalized) desc, o.created_at
             limit 1
            """, nativeQuery = true)
    Optional<OrganizationEntity> findByPhoneAndSimilarName(
            @Param("phones") java.util.Collection<String> phones,
            @Param("nameNormalized") String nameNormalized,
            @Param("minSimilarity") double minSimilarity);
}
