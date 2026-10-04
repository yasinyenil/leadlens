import type { Map as LeafletMap, MarkerClusterGroup } from 'leaflet';
import { useEffect, useRef, useState } from 'react';
import type { Schemas } from '@/api/client';
import { t } from '@/i18n';
import { markerClass } from './marker-style';

type Leaflet = typeof import('leaflet');
type Feature = Schemas['LeadMapFeature'];

interface LeadMapProps {
  /** GeoJSON features as the backend returns them. */
  features: readonly Feature[];
  onOrganizationSelected: (organizationId: string) => void;
}

/**
 * Leaflet wrapper for the map view (docs/11, S1-10). Tiles from OpenStreetMap, markers clustered, and a click on a
 * marker reports the organization so the page can open its profile.
 *
 * <p>Leaflet is loaded dynamically: it is 150 kB that nobody who stays on the table view should have to download.
 * The markers are `divIcon`s rather than Leaflet's default image pins, which avoids the broken icon paths every
 * bundler produces and lets the colour carry the score.
 */
export function LeadMap({ features, onOrganizationSelected }: LeadMapProps) {
  const canvas = useRef<HTMLDivElement>(null);
  const map = useRef<LeafletMap | null>(null);
  const markers = useRef<MarkerClusterGroup | null>(null);
  const [leaflet, setLeaflet] = useState<Leaflet | null>(null);
  // the newest callback without redrawing every marker when the parent re-renders
  const select = useRef(onOrganizationSelected);
  useEffect(() => {
    select.current = onOrganizationSelected;
  }, [onOrganizationSelected]);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      const L = (await import('leaflet')).default;
      // the cluster plugin extends the global L it finds, so it has to be there before the plugin loads
      (window as unknown as { L: Leaflet }).L = L;
      await import('leaflet.markercluster');
      await import('leaflet/dist/leaflet.css');
      await import('leaflet.markercluster/dist/MarkerCluster.css');
      await import('leaflet.markercluster/dist/MarkerCluster.Default.css');
      if (cancelled || !canvas.current) {
        return;
      }
      map.current = L.map(canvas.current, { center: [51.4, 7.5], zoom: 7 });
      L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 18,
        // The OSMF tile usage policy requires the attribution to be visible on the map itself.
        attribution:
          '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
      }).addTo(map.current);
      setLeaflet(L);
    })();
    return () => {
      cancelled = true;
      map.current?.remove();
      map.current = null;
    };
  }, []);

  // Redraws whenever the filters change the result. Runs only once the map exists.
  useEffect(() => {
    if (!leaflet || !map.current) {
      return;
    }
    markers.current?.remove();
    const group = leaflet.markerClusterGroup({ showCoverageOnHover: false });
    for (const feature of features) {
      const coordinates = feature.geometry?.coordinates;
      const organizationId = feature.properties?.organizationId;
      if (!coordinates || coordinates.length < 2 || !organizationId) {
        continue;
      }
      // GeoJSON is [longitude, latitude]; Leaflet wants the other way round (RFC 7946).
      const marker = leaflet.marker([coordinates[1], coordinates[0]], {
        icon: leaflet.divIcon({
          className: '',
          html: `<span class="lead-marker ${markerClass(feature.properties?.score ?? 0)}"></span>`,
          iconSize: [16, 16],
        }),
        title: feature.properties?.name ?? '',
      });
      // Hovering says which company this is without leaving the map; clicking opens its profile (S3-17).
      marker.bindTooltip(describe(feature), { direction: 'top', offset: [0, -8] });
      marker.on('click', () => select.current(organizationId));
      group.addLayer(marker);
    }
    group.addTo(map.current);
    markers.current = group;

    // A map that is not on screen yet has no size, and fitting bounds into nothing gives a nonsensical zoom.
    if (features.length > 0 && map.current.getSize().x > 0) {
      map.current.fitBounds(group.getBounds().pad(0.15));
    }
  }, [leaflet, features]);

  return (
    <div
      ref={canvas}
      role="application"
      aria-label={t('Map of the leads')}
      className="isolate h-[32rem] w-full rounded-lg"
    />
  );
}

/** The tooltip of one marker: who they are, where, and how they scored. */
export function describe(feature: Feature): string {
  const city = feature.properties?.city;
  const score = feature.properties?.score;
  const lines = [escapeHtml(feature.properties?.name ?? '')];
  if (city) {
    lines.push(escapeHtml(city));
  }
  lines.push(score ? t('Score {score}', { score }) : t('Not scored yet'));
  return `<strong>${lines[0]}</strong><br>${lines.slice(1).join(' · ')}`;
}

/** Leaflet takes HTML here, and a company name can contain anything. */
function escapeHtml(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}
