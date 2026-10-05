package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignStatus;
import dev.leadlens.campaign.RegionType;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.campaign.internal.CampaignDtos.CampaignView;
import dev.leadlens.campaign.internal.CampaignDtos.CreateCampaign;
import dev.leadlens.campaign.internal.CampaignDtos.PatchCampaign;
import dev.leadlens.campaign.internal.CampaignDtos.RegionView;
import dev.leadlens.shared.Uuids;
import dev.leadlens.shared.api.PageResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Application service for campaigns. {@code @Transactional} ≈ {@code TransactionScope}: the method runs in one
 * database transaction, and the geometry update below therefore commits together with the row.
 */
@Service
@Transactional
class CampaignService {

    private final CampaignRepository campaigns;
    private final CampaignGeometryRepository geometry;
    private final CampaignRunRepository runs;
    private final CampaignTypeRepository types;
    private final RegionCatalog regions;
    private final ApplicationEventPublisher events;

    CampaignService(
            CampaignRepository campaigns,
            CampaignGeometryRepository geometry,
            CampaignRunRepository runs,
            CampaignTypeRepository types,
            RegionCatalog regions,
            ApplicationEventPublisher events) {
        this.campaigns = campaigns;
        this.geometry = geometry;
        this.runs = runs;
        this.types = types;
        this.regions = regions;
        this.events = events;
    }

    CampaignView create(CreateCampaign request) {
        validateRegion(
                request.regionType(),
                request.regionCode(),
                request.centerLatitude(),
                request.centerLongitude(),
                request.radiusKm());
        validateCron(request.scheduleCron());
        List<String> typeNames = CampaignTypeNames.normalise(request.types() == null ? List.of() : request.types());

        CampaignEntity entity = new CampaignEntity(Uuids.v7(), request.name().trim(), CampaignStatus.ACTIVE);
        entity.setDescription(request.description());
        entity.setRegionType(request.regionType());
        entity.setSources(distinct(request.sources()));
        entity.setScheduleCron(emptyToNull(request.scheduleCron()));
        applyRegionFields(entity, request.regionType(), request.regionCode(), request.radiusKm());
        campaigns.saveAndFlush(entity); // flush first: the geometry update is plain SQL against the same row

        writeGeometry(
                entity,
                request.regionType(),
                request.regionCode(),
                request.centerLatitude(),
                request.centerLongitude(),
                request.radiusKm());
        types.replaceAll(entity.getId(), typeNames);
        scheduleChanged(entity);
        return toView(entity);
    }

    /** @param withTypes when not empty, only the campaigns that have every one of these types (S3-24) */
    @Transactional(readOnly = true)
    PageResponse<CampaignView> list(
            @Nullable Integer page, @Nullable Integer limit, boolean includeArchived, List<String> withTypes) {
        int pageSize = PageResponse.sanitiseLimit(limit);
        int pageNumber = PageResponse.sanitisePage(page);
        PageRequest request = PageRequest.of(pageNumber - 1, pageSize, Sort.by(Sort.Direction.ASC, "id"));

        List<String> typeFilter = CampaignTypeNames.normalise(withTypes);
        Page<CampaignEntity> found;
        if (typeFilter.isEmpty()) {
            found = includeArchived
                    ? campaigns.findAll(request)
                    : campaigns.findByStatusNot(CampaignStatus.ARCHIVED, request);
        } else {
            List<UUID> matching = types.findCampaignsWithAll(typeFilter);
            found = matching.isEmpty()
                    ? Page.empty(request)
                    : includeArchived
                            ? campaigns.findByIdIn(matching, request)
                            : campaigns.findByIdInAndStatusNot(matching, CampaignStatus.ARCHIVED, request);
        }

        // one query each for the newest run and the types of every campaign on the page, not one per row
        List<UUID> ids = found.getContent().stream().map(CampaignEntity::getId).toList();
        Map<UUID, CampaignRunRepository.RunRow> lastRuns = runs.findLatest(ids);
        Map<UUID, List<String>> typesOf = types.findByCampaigns(ids);

        return new PageResponse<>(
                found.getContent().stream()
                        .map(entity -> toView(
                                entity, lastRuns.get(entity.getId()), typesOf.getOrDefault(entity.getId(), List.of())))
                        .toList(),
                pageNumber,
                pageSize,
                found.getTotalElements());
    }

    @Transactional(readOnly = true)
    CampaignView get(UUID id) {
        return toView(require(id));
    }

    CampaignView patch(UUID id, PatchCampaign request) {
        CampaignEntity entity = require(id);

        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw new IllegalArgumentException("name must not be blank");
            }
            entity.setName(request.name().trim());
        }
        if (request.description() != null) {
            entity.setDescription(emptyToNull(request.description()));
        }
        if (request.sources() != null) {
            if (request.sources().isEmpty()) {
                throw new IllegalArgumentException("sources must not be empty");
            }
            entity.setSources(distinct(request.sources()));
        }
        if (request.scheduleCron() != null) {
            validateCron(request.scheduleCron());
            entity.setScheduleCron(emptyToNull(request.scheduleCron()));
        }
        if (request.status() != null) {
            entity.setStatus(request.status());
        }
        if (request.types() != null) {
            types.replaceAll(entity.getId(), CampaignTypeNames.normalise(request.types()));
        }
        if (request.regionType() != null) {
            validateRegion(
                    request.regionType(),
                    request.regionCode(),
                    request.centerLatitude(),
                    request.centerLongitude(),
                    request.radiusKm());
            applyRegionFields(entity, request.regionType(), request.regionCode(), request.radiusKm());
            entity.setRegionType(request.regionType());
            campaigns.saveAndFlush(entity);
            writeGeometry(
                    entity,
                    request.regionType(),
                    request.regionCode(),
                    request.centerLatitude(),
                    request.centerLongitude(),
                    request.radiusKm());
        }
        if (request.scheduleCron() != null || request.status() != null) {
            scheduleChanged(entity);
        }
        return toView(entity);
    }

    /** {@code DELETE} archives: a campaign's leads and provenance must survive it (docs/10, docs/12). */
    void archive(UUID id) {
        CampaignEntity entity = require(id);
        entity.setStatus(CampaignStatus.ARCHIVED);
        scheduleChanged(entity);
    }

    /** The recurring job follows after the commit (S2-08); a paused or archived campaign loses it. */
    private void scheduleChanged(CampaignEntity entity) {
        events.publishEvent(
                new CampaignScheduler.ScheduleChanged(entity.getId(), entity.getScheduleCron(), entity.getStatus()));
    }

    @Transactional(readOnly = true)
    List<String> availableTypes() {
        return types.findAll();
    }

    @Transactional(readOnly = true)
    List<RegionView> availableRegions() {
        return regions.codes().stream()
                .map(code -> regions.find(code).orElseThrow())
                .map(region -> new RegionView(region.code(), region.name()))
                .toList();
    }

    // --- internals ---------------------------------------------------------------

    private CampaignEntity require(UUID id) {
        return campaigns.findById(id).orElseThrow(() -> new CampaignNotFoundException(id));
    }

    private void validateRegion(
            RegionType type,
            @Nullable String regionCode,
            @Nullable Double latitude,
            @Nullable Double longitude,
            @Nullable Integer radiusKm) {
        switch (type) {
            case ADMIN_AREA -> {
                if (regionCode == null || regionCode.isBlank()) {
                    throw new IllegalArgumentException("regionCode is required for ADMIN_AREA");
                }
                if (regions.find(regionCode).isEmpty()) {
                    throw new IllegalArgumentException(
                            "Unknown regionCode '" + regionCode + "'. Known codes: " + regions.codes());
                }
            }
            case RADIUS -> {
                if (latitude == null || longitude == null || radiusKm == null) {
                    throw new IllegalArgumentException(
                            "centerLatitude, centerLongitude and radiusKm are required for RADIUS");
                }
            }
            case POLYGON ->
                throw new IllegalArgumentException(
                        "POLYGON regions are not supported yet; the campaign wizard draws them in a later story");
        }
    }

    private void validateCron(@Nullable String cron) {
        CampaignSchedules.validate(cron);
    }

    private void applyRegionFields(
            CampaignEntity entity, RegionType type, @Nullable String regionCode, @Nullable Integer radiusKm) {
        entity.setRegionType(type);
        entity.setRegionCode(type == RegionType.ADMIN_AREA ? regionCode.toUpperCase(java.util.Locale.ROOT) : null);
        entity.setRegionRadiusKm(type == RegionType.RADIUS ? radiusKm : null);
    }

    private void writeGeometry(
            CampaignEntity entity,
            RegionType type,
            @Nullable String regionCode,
            @Nullable Double latitude,
            @Nullable Double longitude,
            @Nullable Integer radiusKm) {
        if (type == RegionType.ADMIN_AREA) {
            RegionCatalog.Region region = regions.find(regionCode).orElseThrow();
            geometry.setAdminAreaRegion(entity.getId(), region.geoJson());
        } else if (type == RegionType.RADIUS) {
            geometry.setRadiusRegion(entity.getId(), latitude, longitude, radiusKm);
        }
    }

    private CampaignView toView(CampaignEntity entity) {
        List<UUID> id = List.of(entity.getId());
        return toView(
                entity,
                runs.findLatest(id).get(entity.getId()),
                types.findByCampaigns(id).getOrDefault(entity.getId(), List.of()));
    }

    private CampaignView toView(
            CampaignEntity entity, CampaignRunRepository.@Nullable RunRow lastRun, List<String> typeNames) {
        Optional<CampaignGeometryRepository.Centre> centre =
                entity.getRegionType() == RegionType.RADIUS ? geometry.findCentre(entity.getId()) : Optional.empty();
        String regionName = entity.getRegionCode() == null
                ? null
                : regions.find(entity.getRegionCode())
                        .map(RegionCatalog.Region::name)
                        .orElse(null);

        return new CampaignView(
                entity.getId(),
                entity.getName(),
                entity.getDescription(),
                entity.getRegionType(),
                entity.getRegionCode(),
                regionName,
                centre.map(CampaignGeometryRepository.Centre::latitude).orElse(null),
                centre.map(CampaignGeometryRepository.Centre::longitude).orElse(null),
                entity.getRegionRadiusKm(),
                entity.getSources(),
                entity.getScheduleCron(),
                entity.getStatus() == CampaignStatus.ACTIVE
                        ? CampaignSchedules.nextRun(entity.getScheduleCron(), Instant.now())
                        : null,
                lastRun == null ? null : lastRun.startedAt(),
                lastRun == null ? null : lastRun.finishedAt(),
                lastRun == null ? null : lastRun.status(),
                typeNames,
                entity.getStatus(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }

    private static List<SourceType> distinct(List<SourceType> sources) {
        return sources.stream().distinct().toList();
    }

    private static @Nullable String emptyToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
