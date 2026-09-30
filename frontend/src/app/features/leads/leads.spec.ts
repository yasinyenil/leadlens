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

const leadsUrl = `/api/v1/campaigns/${CAMPAIGN}/leads`;
const mapUrl = `/api/v1/campaigns/${CAMPAIGN}/map`;
/** The list carries a page size now, so the query string is not part of the match (S3-17). */
const leadsRequest = (request: { url: string }) => request.url === leadsUrl;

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
    // the category filter's options come with the campaign (S3-17)
    await vi.waitFor(() => http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/taxonomy`).flush([]));
    return { result, http };
  };

  it('downloads the export and says what the suppression list kept out', async () => {
    const createObjectURL = vi.fn(() => 'blob:leads');
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL, revokeObjectURL: vi.fn() }));
    const click = vi
      .spyOn(HTMLAnchorElement.prototype, 'click')
      .mockImplementation(() => undefined);
    const { http } = await renderLeads();
    http.expectOne(leadsRequest).flush(leadPage);

    await userEvent.click(await screen.findByRole('button', { name: /export csv/i }));

    const request = await vi.waitFor(() =>
      http.expectOne((r) => r.url === `/api/v1/campaigns/${CAMPAIGN}/leads.csv`),
    );
    request.flush(new Blob(['\uFEFFCompany;City\r\n'], { type: 'text/csv' }), {
      headers: {
        'Content-Disposition': 'attachment; filename="leads-warehouse-nrw-2026-09-26.csv"',
        'X-LeadLens-Rows': '41',
        'X-LeadLens-Suppressed': '2',
      },
    });

    expect((await screen.findByRole('status')).textContent).toContain(
      '41 leads exported. 2 companies were left out because of the suppression list.',
    );
    expect(createObjectURL).toHaveBeenCalled();
    expect(click).toHaveBeenCalled();
    click.mockRestore();
    vi.unstubAllGlobals();
  });

  it('lists the leads of the first campaign', async () => {
    const { http } = await renderLeads();

    http.expectOne(leadsRequest).flush(leadPage);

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
      .expectOne(leadsRequest)
      .flush({ items: [scored], nextCursor: null });

    expect((await screen.findByRole('img', { name: 'Score 49 of 100' })).textContent?.trim()).toBe(
      '49',
    );
  });

  it('shows a dash for a lead that was not scored yet', async () => {
    const { http } = await renderLeads();

    http.expectOne(leadsRequest).flush(leadPage);

    expect(await screen.findByRole('img', { name: 'Not scored yet' })).toBeTruthy();
  });

  it('links a lead to its organization profile', async () => {
    const { http } = await renderLeads();
    http.expectOne(leadsRequest).flush(leadPage);

    const link = await screen.findByRole('link', { name: /Rheinlager/ });

    expect(link.getAttribute('href')).toBe('/organizations/0199a000-0000-7000-8000-000000000020');
  });

  it('sends the filters to the backend', async () => {
    const { http } = await renderLeads();
    http.expectOne(leadsRequest).flush(leadPage);

    await userEvent.type(screen.getByLabelText(/search/i), 'Logistik');
    await userEvent.click(screen.getByRole('button', { name: /apply/i }));

    await vi.waitFor(() =>
      http.expectOne((r) => r.url === leadsUrl && r.params.get('q') === 'Logistik').flush(leadPage),
    );
  });

  it('explains an empty result instead of showing a bare table', async () => {
    const { http } = await renderLeads();

    http.expectOne(leadsRequest).flush({ items: [], nextCursor: null });

    expect(await screen.findByText(/no leads yet/i)).toBeTruthy();
  });

  it('reports a failure rather than showing nothing', async () => {
    const { http } = await renderLeads();

    http
      .expectOne(leadsRequest)
      .flush('boom', { status: 500, statusText: 'Server Error' });

    expect(await screen.findByRole('alert')).toBeTruthy();
  });
  it('asks for the map when the view is switched', async () => {
    const { http } = await renderLeads();
    http.expectOne(leadsRequest).flush(leadPage);

    await userEvent.click(screen.getByRole('radio', { name: /map/i }));

    await vi.waitFor(() =>
      http.expectOne((r) => r.url === mapUrl).flush({
        type: 'FeatureCollection',
        features: [],
        truncated: false,
      }),
    );
  });

  it('filters by status, category, score and signal', async () => {
    const { http } = await renderLeads();
    http.expectOne(leadsRequest).flush(leadPage);
    // the category options come from the campaign's taxonomy
    http.expectNone((r) => r.url === `/api/v1/campaigns/${CAMPAIGN}/taxonomy`);

    await userEvent.click(screen.getByRole('combobox', { name: /status/i }));
    await userEvent.click(await screen.findByRole('option', { name: 'Qualified' }));
    await userEvent.type(screen.getByLabelText(/minimum score/i), '40');
    await userEvent.click(screen.getByRole('checkbox', { name: /only with a signal/i }));
    await userEvent.click(screen.getByRole('button', { name: 'Apply' }));

    const request = await vi.waitFor(() => http.expectOne(leadsRequest));
    expect(request.request.params.get('status')).toBe('QUALIFIED');
    expect(request.request.params.get('minScore')).toBe('40');
    expect(request.request.params.get('hasSignal')).toBe('true');
    request.flush(leadPage);
  });

  it('keeps the filters when switching to the map', async () => {
    const { http } = await renderLeads();
    http.expectOne(leadsRequest).flush(leadPage);

    await userEvent.type(screen.getByLabelText(/city/i), 'Krefeld');
    await userEvent.click(screen.getByRole('button', { name: /apply/i }));
    await vi.waitFor(() =>
      http.expectOne((r) => r.url === leadsUrl && r.params.get('city') === 'Krefeld').flush(leadPage),
    );

    await userEvent.click(screen.getByRole('radio', { name: /map/i }));

    // a map showing other companies than the table would be worse than no map
    await vi.waitFor(() =>
      http.expectOne((r) => r.url === mapUrl && r.params.get('city') === 'Krefeld').flush({
        type: 'FeatureCollection',
        features: [],
        truncated: false,
      }),
    );
  });

  it('asks for one exact day as the same day at both ends', async () => {
    const { http } = await renderLeads();
    http.expectOne(leadsRequest).flush(leadPage);

    await userEvent.click(screen.getByRole('combobox', { name: /first seen/i }));
    await userEvent.click(await screen.findByRole('option', { name: 'On one day' }));
    await userEvent.type(await screen.findByLabelText(/^day$/i), '2026-09-20');
    await userEvent.click(screen.getByRole('button', { name: 'Apply' }));

    const request = await vi.waitFor(() => http.expectOne(leadsRequest));
    expect(request.request.params.get('seenFrom')).toBe('2026-09-20');
    expect(request.request.params.get('seenTo')).toBe('2026-09-20');
    request.flush(leadPage);
  });

  it('asks for a range, and lets one end stay open', async () => {
    const { http } = await renderLeads();
    http.expectOne(leadsRequest).flush(leadPage);

    await userEvent.click(screen.getByRole('combobox', { name: /first seen/i }));
    await userEvent.click(await screen.findByRole('option', { name: 'Between two days' }));
    await userEvent.type(await screen.findByLabelText(/^from$/i), '2026-09-01');
    await userEvent.click(screen.getByRole('button', { name: 'Apply' }));

    const request = await vi.waitFor(() => http.expectOne(leadsRequest));
    expect(request.request.params.get('seenFrom')).toBe('2026-09-01');
    expect(request.request.params.has('seenTo')).toBe(false);
    request.flush(leadPage);
  });

  it('refuses a range that ends before it begins instead of asking for nothing', async () => {
    const { http } = await renderLeads();
    http.expectOne(leadsRequest).flush(leadPage);

    await userEvent.click(screen.getByRole('combobox', { name: /first seen/i }));
    await userEvent.click(await screen.findByRole('option', { name: 'Between two days' }));
    await userEvent.type(await screen.findByLabelText(/^from$/i), '2026-09-21');
    await userEvent.type(await screen.findByLabelText(/^to$/i), '2026-09-20');

    expect(await screen.findByText(/first day is after the last day/i)).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Apply' })).toHaveProperty('disabled', true);
    http.expectNone(leadsRequest);
  });

  it('drops the day again when the mode goes back to any time', async () => {
    const { http } = await renderLeads();
    http.expectOne(leadsRequest).flush(leadPage);

    await userEvent.click(screen.getByRole('combobox', { name: /first seen/i }));
    await userEvent.click(await screen.findByRole('option', { name: 'On one day' }));
    await userEvent.type(await screen.findByLabelText(/^day$/i), '2026-09-20');
    await userEvent.click(screen.getByRole('combobox', { name: /first seen/i }));
    await userEvent.click(await screen.findByRole('option', { name: 'Any time' }));
    await userEvent.click(screen.getByRole('button', { name: 'Apply' }));

    const request = await vi.waitFor(() => http.expectOne(leadsRequest));
    expect(request.request.params.has('seenFrom')).toBe(false);
    request.flush(leadPage);
  });
});
