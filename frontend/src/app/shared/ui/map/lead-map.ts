import { isPlatformBrowser } from '@angular/common';
import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnDestroy,
  PLATFORM_ID,
  effect,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';
import type { Map as LeafletMap, MarkerClusterGroup } from 'leaflet';
import { LeadMapFeature } from '../../../api/model/lead-map-feature';
import { markerClass } from './marker-style';

/**
 * Leaflet wrapper for the map view (docs/11, S1-10). Tiles from OpenStreetMap, markers clustered, and a click on a
 * marker reports the organization so the page can open its profile.
 *
 * <p>Leaflet is loaded dynamically, for two reasons: it touches {@code window} at import time, and it is 150 kB
 * that nobody who stays on the table view should have to download.
 *
 * <p>The markers are {@code divIcon}s rather than Leaflet's default image pins. That avoids the broken icon paths
 * every bundler produces, and it is what lets the colour carry the score (docs/11).
 */
@Component({
  selector: 'app-lead-map',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<div
    #canvas
    class="lead-map"
    role="application"
    aria-label="Map of the leads"
    i18n-aria-label
  ></div>`,
  styles: `
    .lead-map {
      height: 32rem;
      width: 100%;
      border-radius: 0.5rem;
    }
  `,
})
export class LeadMap implements AfterViewInit, OnDestroy {
  /** GeoJSON features as the backend returns them. */
  readonly features = input.required<LeadMapFeature[]>();

  readonly organizationSelected = output<string>();

  private readonly canvas = viewChild.required<ElementRef<HTMLElement>>('canvas');
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  private map: LeafletMap | null = null;
  private markers: MarkerClusterGroup | null = null;
  private leaflet: typeof import('leaflet') | null = null;

  constructor() {
    // Redraws whenever the filters change the result. Runs only once the map exists.
    effect(() => {
      const features = this.features();
      if (this.map) {
        void this.draw(features);
      }
    });
  }

  async ngAfterViewInit(): Promise<void> {
    if (!this.isBrowser) {
      return;
    }
    const leaflet = await import('leaflet');
    await import('leaflet.markercluster');
    this.leaflet = leaflet;

    this.map = leaflet.map(this.canvas().nativeElement, { center: [51.4, 7.5], zoom: 7 });
    leaflet
      .tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 18,
        // The OSMF tile usage policy requires the attribution to be visible on the map itself.
        attribution:
          '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
      })
      .addTo(this.map);

    await this.draw(this.features());
  }

  ngOnDestroy(): void {
    this.map?.remove();
    this.map = null;
  }

  private async draw(features: readonly LeadMapFeature[]): Promise<void> {
    const leaflet = this.leaflet;
    const map = this.map;
    if (!leaflet || !map) {
      return;
    }

    this.markers?.remove();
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
      marker.bindTooltip(this.describe(feature), { direction: 'top', offset: [0, -8] });
      marker.on('click', () => this.organizationSelected.emit(organizationId));
      group.addLayer(marker);
    }

    group.addTo(map);
    this.markers = group;

    // A map that is not on screen yet has no size, and fitting bounds into nothing gives a nonsensical zoom.
    if (features.length > 0 && map.getSize().x > 0) {
      map.fitBounds(group.getBounds().pad(0.15));
    }
  }

  /** The tooltip of one marker: who they are, where, and how they scored. */
  private describe(feature: LeadMapFeature): string {
    const name = feature.properties?.name ?? '';
    const city = feature.properties?.city;
    const score = feature.properties?.score;
    const lines = [escapeHtml(name)];
    if (city) {
      lines.push(escapeHtml(city));
    }
    lines.push(
      score ? $localize`Score ${score}` : $localize`Not scored yet`,
    );
    return `<strong>${lines[0]}</strong><br>${lines.slice(1).join(' · ')}`;
  }
}

/** Leaflet takes HTML here, and a company name can contain anything. */
function escapeHtml(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}
