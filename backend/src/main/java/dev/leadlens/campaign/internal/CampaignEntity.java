package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignStatus;
import dev.leadlens.campaign.RegionType;
import dev.leadlens.campaign.SourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

/**
 * JPA entity for the {@code campaign} table (docs/07). ≈ an EF Core entity, but the schema is owned by Flyway and
 * Hibernate only validates it.
 *
 * <p>The geography columns are deliberately not mapped: {@code region_center} and {@code region_polygon} are written
 * and read through PostGIS expressions in {@link CampaignGeometryRepository}, which keeps the buffer and the GeoJSON
 * conversion in the database where they belong.
 */
@Entity
@Table(name = "campaign")
class CampaignEntity {

    @Id
    private UUID id;

    private String name;

    @Nullable private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "region_type")
    private RegionType regionType;

    @Nullable @Column(name = "region_code")
    private String regionCode;

    @Nullable @Column(name = "region_radius_km")
    private Integer regionRadiusKm;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private String[] sources;

    @Nullable @Column(name = "schedule_cron")
    private String scheduleCron;

    @Enumerated(EnumType.STRING)
    private CampaignStatus status;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    protected CampaignEntity() {
        // for JPA
    }

    CampaignEntity(UUID id, String name, CampaignStatus status) {
        this.id = id;
        this.name = name;
        this.status = status;
    }

    UUID getId() {
        return id;
    }

    String getName() {
        return name;
    }

    void setName(String name) {
        this.name = name;
    }

    @Nullable String getDescription() {
        return description;
    }

    void setDescription(@Nullable String description) {
        this.description = description;
    }

    RegionType getRegionType() {
        return regionType;
    }

    void setRegionType(RegionType regionType) {
        this.regionType = regionType;
    }

    @Nullable String getRegionCode() {
        return regionCode;
    }

    void setRegionCode(@Nullable String regionCode) {
        this.regionCode = regionCode;
    }

    @Nullable Integer getRegionRadiusKm() {
        return regionRadiusKm;
    }

    void setRegionRadiusKm(@Nullable Integer regionRadiusKm) {
        this.regionRadiusKm = regionRadiusKm;
    }

    List<SourceType> getSources() {
        return Arrays.stream(sources).map(SourceType::valueOf).toList();
    }

    void setSources(List<SourceType> sources) {
        this.sources = sources.stream().map(Enum::name).toArray(String[]::new);
    }

    @Nullable String getScheduleCron() {
        return scheduleCron;
    }

    void setScheduleCron(@Nullable String scheduleCron) {
        this.scheduleCron = scheduleCron;
    }

    CampaignStatus getStatus() {
        return status;
    }

    void setStatus(CampaignStatus status) {
        this.status = status;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }
}
