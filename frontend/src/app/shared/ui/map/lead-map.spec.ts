import { fireEvent, render, screen } from '@testing-library/angular';
import { afterAll, beforeAll, describe, expect, it, vi } from 'vitest';
import { LeadMapFeature } from '../../../api/model/lead-map-feature';
import { LeadMap } from './lead-map';

const krefeld: LeadMapFeature = {
  type: 'Feature',
  geometry: { type: 'Point', coordinates: [6.5912, 51.3401] },
  properties: {
    organizationId: '0199a000-0000-7000-8000-000000000020',
    name: 'Rheinlager GmbH & Co. KG',
    city: 'Krefeld',
    score: 0,
    status: 'NEW',
  },
};

describe('Lead map', () => {
  // jsdom lays nothing out, so every element reports a size of zero and Leaflet culls every marker as
  // off-screen. These two getters give the map a viewport to draw into.
  beforeAll(() => {
    Object.defineProperty(HTMLElement.prototype, 'clientWidth', { configurable: true, value: 800 });
    Object.defineProperty(HTMLElement.prototype, 'clientHeight', {
      configurable: true,
      value: 600,
    });
  });

  afterAll(() => {
    Reflect.deleteProperty(HTMLElement.prototype, 'clientWidth');
    Reflect.deleteProperty(HTMLElement.prototype, 'clientHeight');
  });

  it('draws a Leaflet map with the OpenStreetMap attribution', async () => {
    const { container } = await render(LeadMap, { inputs: { features: [krefeld] } });

    await vi.waitFor(() => expect(container.querySelector('.leaflet-container')).toBeTruthy());
    // the OSMF tile policy requires the attribution on the map itself, not only in the page footer
    expect(container.querySelector('.leaflet-control-attribution')?.textContent).toContain(
      'OpenStreetMap',
    );
  });

  it('places one marker per feature', async () => {
    const { container } = await render(LeadMap, { inputs: { features: [krefeld] } });

    await vi.waitFor(() => expect(container.querySelectorAll('.lead-marker').length).toBe(1));
  });

  it('reports the organization when a marker is clicked', async () => {
    const selected = vi.fn();
    const { container, fixture } = await render(LeadMap, { inputs: { features: [krefeld] } });
    fixture.componentInstance.organizationSelected.subscribe(selected);

    await vi.waitFor(() => expect(container.querySelector('.lead-marker')).toBeTruthy());
    // fireEvent, not userEvent: userEvent hovers first, which opens the marker's tooltip, and in jsdom — where
    // nothing has a size — the click then lands on the tooltip instead of the marker (S3-17).
    fireEvent.click(container.querySelector('.leaflet-marker-icon') as HTMLElement);

    expect(selected).toHaveBeenCalledWith('0199a000-0000-7000-8000-000000000020');
  });

  it('draws nothing for an empty result instead of failing', async () => {
    const { container } = await render(LeadMap, { inputs: { features: [] } });

    await vi.waitFor(() => expect(container.querySelector('.leaflet-container')).toBeTruthy());
    expect(container.querySelectorAll('.lead-marker').length).toBe(0);
    expect(screen.getByRole('application')).toBeTruthy();
  });
});
