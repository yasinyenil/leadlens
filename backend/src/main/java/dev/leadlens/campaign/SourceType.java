package dev.leadlens.campaign;

/** The sources a campaign may collect from (docs/08). Only ToS-compliant sources exist here (ADR-0007). */
public enum SourceType {
    OSM,
    JOBSUCHE,
    WEBSITE,
    CSV,
    PLACES
}
