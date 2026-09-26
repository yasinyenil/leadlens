import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { Campaigns } from './campaigns';

const CAMPAIGN = '0199a000-0000-7000-8000-000000000001';

const page = {
  items: [
    {
      id: CAMPAIGN,
      name: 'Warehouse NRW',
      regionType: 'ADMIN_AREA',
      regionCode: 'DE-NW',
      regionName: 'Nordrhein-Westfalen',
      sources: ['OSM'],
      status: 'ACTIVE',
      createdAt: '2026-09-25T10:00:00Z',
    },
  ],
  nextCursor: null,
};

describe('Campaigns page', () => {
  const renderCampaigns = async () => {
    await render(Campaigns, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    return TestBed.inject(HttpTestingController);
  };

  it('lists the campaigns with their region', async () => {
    const http = await renderCampaigns();

    http.expectOne('/api/v1/campaigns').flush(page);

    expect(await screen.findByText('Warehouse NRW')).toBeTruthy();
    expect(screen.getByText('Nordrhein-Westfalen')).toBeTruthy();
  });

  it('links to the wizard', async () => {
    const http = await renderCampaigns();
    http.expectOne('/api/v1/campaigns').flush(page);

    const link = await screen.findByRole('link', { name: /new campaign/i });

    expect(link.getAttribute('href')).toBe('/campaigns/new');
  });

  it('explains an empty list', async () => {
    const http = await renderCampaigns();

    http.expectOne('/api/v1/campaigns').flush({ items: [], nextCursor: null });

    expect(await screen.findByText(/no campaigns yet/i)).toBeTruthy();
  });

  it('starts a run and says so', async () => {
    const http = await renderCampaigns();
    http.expectOne('/api/v1/campaigns').flush(page);

    await userEvent.click(await screen.findByRole('button', { name: /run warehouse nrw/i }));
    await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: `/api/v1/campaigns/${CAMPAIGN}/runs` }).flush({
        id: 'run-1',
        status: 'RUNNING',
      }),
    );

    expect(await screen.findByRole('status')).toBeTruthy();
  });

  it('shows why a run was refused', async () => {
    const http = await renderCampaigns();
    http.expectOne('/api/v1/campaigns').flush(page);

    await userEvent.click(await screen.findByRole('button', { name: /run warehouse nrw/i }));
    await vi.waitFor(() =>
      http
        .expectOne({ method: 'POST', url: `/api/v1/campaigns/${CAMPAIGN}/runs` })
        .flush(
          { detail: 'The campaign is already running' },
          { status: 409, statusText: 'Conflict' },
        ),
    );

    expect((await screen.findByRole('alert')).textContent).toContain('already running');
  });
});
