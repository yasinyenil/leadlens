package dev.leadlens.organization.internal;

import org.jobrunr.jobs.annotations.Job;
import org.springframework.stereotype.Component;

/** The geocoding of S2-09 as a JobRunr job. Public because JobRunr calls it by reflection. */
@Component
public class GeocodingJob {

    private final GeocodingService geocoding;

    GeocodingJob(GeocodingService geocoding) {
        this.geocoding = geocoding;
    }

    @Job(name = "Geocode locations without coordinates", retries = 0)
    public void run() {
        geocoding.geocodePending();
    }
}
