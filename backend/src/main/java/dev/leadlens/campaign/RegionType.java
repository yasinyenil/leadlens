package dev.leadlens.campaign;

/** How a campaign's search area is defined (docs/07). */
public enum RegionType {
    /** A Bundesland by ISO 3166-2 code, e.g. DE-NW. Its polygon comes from regions-de.geojson. */
    ADMIN_AREA,
    /** A centre point plus a radius in kilometres. */
    RADIUS,
    /** A hand-drawn polygon. Planned, not accepted yet (S1-02 draws it in the wizard). */
    POLYGON
}
