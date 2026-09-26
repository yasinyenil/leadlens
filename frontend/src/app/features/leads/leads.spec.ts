import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { Leads } from './leads';

const CAMPAIGN = '0199a000-0000-7000-8000-000000000001';

const campaignPage = {
  items: [{ id: CAMPAIGN, name: 'Warehouse NRW', status: 'ACTIVE' }],
  nextCursor: null,
};

const leadPage = {
  items: [
    {
      id: '0199a000-0000-7000-8000-000000000010',
      organizationId: '0199a000-0000-7000-8000-000000000020',
      name: 'Rheinlager GmbH & Co. KG',
      city: 'Krefeld',
      hasRegisterEntry: true,
      score: 0,
      status: 'NEW',
    },
  ],
  nextCursor: null,
};

describe('Leads page', () => {
  const renderLeads = async () => {
    const result = await render(Leads, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/v1/campaigns').flush(campaignPage);
    return { result, http };
  };

  it('lists the leads of the first campaign', async () => {
    const { http } = await renderLeads();

    http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads`).flush(leadPage);

    expect(await screen.findByRole('link', { name: /Rheinlager/ })).toBeTruthy();
    expect(screen.getByText('Krefeld')).toBeTruthy();
  });

  it('shows the score with its breakdown', async () => {
    const { http } = await renderLeads();
    const scored = {
      ...leadPage.items[0],
      score: 49,
      scoreBreakdown: [
        {
          code: 'categoryFit',
          label: 'Category fit',
          points: 24,
          max: 30,
          reason: 'Kontraktlogistik (80 %)',
        },
        {
          code: 'region',
          label: 'Region',
          points: 15,
          max: 15,
          reason: 'Inside the campaign region',
        },
      ],
    };

    http
      .expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads`)
      .flush({ items: [scored], nextCursor: null });

    expect((await screen.findByRole('img', { name: 'Score 49 of 100' })).textContent?.trim()).toBe(
      '49',
    );
  });

  it('shows a dash for a lead that was not scored yet', async () => {
    const { http } = await renderLeads();

    http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads`).flush(leadPage);

    expect(await screen.findByRole('img', { name: 'Not scored yet' })).toBeTruthy();
  });

  it('links a lead to its organization profile', async () => {
    const { http } = await renderLeads();
    http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads`).flush(leadPage);

    const link = await screen.findByRole('link', { name: /Rheinlager/ });

    expect(link.getAttribute('href')).toBe('/organizations/0199a000-0000-7000-8000-000000000020');
  });

  it('sends the filters to the backend', async () => {
    const { http } = await renderLeads();
    http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads`).flush(leadPage);

    await userEvent.type(screen.getByLabelText(/search/i), 'Logistik');
    await userEvent.click(screen.getByRole('button', { name: /apply/i }));

    await vi.waitFor(() =>
      http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads?q=Logistik`).flush(leadPage),
    );
  });

  it('explains an empty result instead of showing a bare table', async () => {
    const { http } = await renderLeads();

    http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads`).flush({ items: [], nextCursor: null });

    expect(await screen.findByText(/no leads yet/i)).toBeTruthy();
  });

  it('reports a failure rather than showing nothing', async () => {
    const { http } = await renderLeads();

    http
      .expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads`)
      .flush('boom', { status: 500, statusText: 'Server Error' });

    expect(await screen.findByRole('alert')).toBeTruthy();
  });
  it('asks for the map when the view is switched', async () => {
    const { http } = await renderLeads();
    http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads`).flush(leadPage);

    await userEvent.click(screen.getByRole('radio', { name: /map/i }));

    await vi.waitFor(() =>
      http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/map`).flush({
        type: 'FeatureCollection',
        features: [],
        truncated: false,
      }),
    );
  });

  it('keeps the filters when switching to the map', async () => {
    const { http } = await renderLeads();
    http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads`).flush(leadPage);

    await userEvent.type(screen.getByLabelText(/city/i), 'Krefeld');
    await userEvent.click(screen.getByRole('button', { name: /apply/i }));
    await vi.waitFor(() =>
      http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/leads?city=Krefeld`).flush(leadPage),
    );

    await userEvent.click(screen.getByRole('radio', { name: /map/i }));

    // a map showing other companies than the table would be worse than no map
    await vi.waitFor(() =>
      http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/map?city=Krefeld`).flush({
        type: 'FeatureCollection',
        features: [],
        truncated: false,
      }),
    );
  });
});
