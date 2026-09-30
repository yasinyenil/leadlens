import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { render, screen, within } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { Dashboard } from './dashboard';
import { niceMax } from './daily-chart';

const CAMPAIGN = '0199a000-0000-7000-8000-000000000001';

const days = Array.from({ length: 30 }, (_, i) => ({
  date: `2026-09-${String(i + 1).padStart(2, '0')}`,
  count: i === 29 ? 4 : i % 7 === 0 ? 2 : 0,
}));

const stats = {
  leadsTotal: 128,
  newLast7Days: 9,
  qualified: 14,
  scoredLeads: 120,
  averageScore: 47,
  byStatus: [
    { status: 'NEW', count: 100 },
    { status: 'QUALIFIED', count: 10 },
    { status: 'CONTACTED', count: 3 },
    { status: 'WON', count: 1 },
    { status: 'LOST', count: 8 },
    { status: 'DISQUALIFIED', count: 6 },
  ],
  newPerDay: days,
};

const idleWork = { jobs: [], running: [], queuedRecords: 0, oldestQueuedRecord: null };

const busyWork = {
  jobs: [
    {
      kind: 'LEGAL_NOTICE_READING',
      enqueued: 27,
      scheduled: 0,
      processing: 1,
      failedLastDay: 0,
      succeededLastDay: 672,
    },
  ],
  running: [{ kind: 'LEGAL_NOTICE_READING', since: '2026-09-26T08:00:00Z' }],
  queuedRecords: 1240,
  oldestQueuedRecord: '2026-09-26T07:55:00Z',
};

const runs = [
  {
    id: 'r1',
    campaignId: CAMPAIGN,
    status: 'SUCCEEDED',
    startedAt: '2026-09-26T08:00:00Z',
    outcomes: [{ source: 'OSM', status: 'SUCCEEDED', fetched: 40, stored: 38 }],
  },
];

describe('Dashboard page', () => {
  const renderDashboard = async (campaigns = [{ id: CAMPAIGN, name: 'Warehouse NRW' }]) => {
    await render(Dashboard, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    // the work panel polls from the first tick; it is answered here so no test has to care about it
    await vi.waitFor(() => http.expectOne('/api/v1/system/work').flush(idleWork));
    http.expectOne('/api/v1/campaigns').flush({ items: campaigns, nextCursor: null });
    return { http };
  };

  /** The dashboard opens on every campaign at once (S3-16). */
  const flushOverall = async (http: HttpTestingController, body: object = stats) => {
    await vi.waitFor(() => http.expectOne('/api/v1/stats').flush(body));
    http.expectOne('/api/v1/runs?limit=5').flush(runs);
  };

  const flushCampaign = async (http: HttpTestingController, body: object = stats) => {
    await vi.waitFor(() => http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/stats`).flush(body));
    http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/runs`).flush(runs);
  };

  it('shows the four key figures', async () => {
    const { http } = await renderDashboard();
    await flushOverall(http);

    const tiles = await screen.findByRole('region', { name: 'Key figures' });
    expect(within(tiles).getByText('Leads total').nextElementSibling?.textContent?.trim()).toBe(
      '128',
    );
    expect(within(tiles).getByText('New in 7 days').nextElementSibling?.textContent?.trim()).toBe(
      '9',
    );
    expect(within(tiles).getByText('Qualified').nextElementSibling?.textContent?.trim()).toBe('14');
    expect(within(tiles).getByText('Average score').nextElementSibling?.textContent?.trim()).toBe(
      '47',
    );
    expect(within(tiles).getByText(/of 120 scored leads/)).toBeTruthy();
  });

  it('lists every status in pipeline order with its count', async () => {
    const { http } = await renderDashboard();
    await flushOverall(http);

    const rows = await screen.findAllByRole('listitem');
    expect(rows.map((row) => row.textContent?.replace(/\s+/g, ''))).toEqual([
      'New100',
      'Qualified10',
      'Contacted3',
      'Won1',
      'Lost8',
      'Disqualified6',
    ]);
  });

  it('summarises the daily chart for screen readers and offers a table', async () => {
    const { http } = await renderDashboard();
    await flushOverall(http);

    const chart = await screen.findByRole('img', {
      name: /new leads per day over the last 30 days/i,
    });
    expect(chart.getAttribute('aria-label')).toContain('4 today');

    await userEvent.click(screen.getByRole('button', { name: 'Show as table' }));

    const table = screen.getByRole('table', { name: 'New leads per day' });
    expect(within(table).getAllByRole('row')).toHaveLength(31);
  });

  it('shows the last runs', async () => {
    const { http } = await renderDashboard();
    await flushOverall(http);

    expect(await screen.findByText('OSM 38 new of 40 fetched')).toBeTruthy();
    expect(screen.getByText('Succeeded')).toBeTruthy();
  });

  it('shows a dash when no lead is scored yet', async () => {
    const { http } = await renderDashboard();
    await flushOverall(http, { ...stats, scoredLeads: 0, averageScore: null });

    expect(await screen.findByText(/no lead scored yet/)).toBeTruthy();
  });

  it('invites to create a campaign when there is none', async () => {
    await renderDashboard([]);

    expect(await screen.findByRole('link', { name: /create the first one/i })).toBeTruthy();
  });

  it('reports a failure instead of empty tiles', async () => {
    const { http } = await renderDashboard();

    await vi.waitFor(() =>
      http.expectOne('/api/v1/stats').flush('boom', { status: 500, statusText: 'Server Error' }),
    );
    http.expectOne('/api/v1/runs?limit=5').flush(runs);

    expect((await screen.findByRole('alert')).textContent).toContain('could not be loaded');
  });

  it('narrows to one campaign when it is picked', async () => {
    const { http } = await renderDashboard();
    await flushOverall(http);

    await userEvent.click(screen.getByRole('combobox', { name: /campaign/i }));
    await userEvent.click(screen.getByRole('option', { name: 'Warehouse NRW' }));

    await flushCampaign(http, { ...stats, leadsTotal: 7 });
    const tiles = await screen.findByRole('region', { name: 'Key figures' });
    expect(within(tiles).getByText('Leads total').nextElementSibling?.textContent?.trim()).toBe('7');
  });

  it('says that nothing is running while the workers are idle', async () => {
    const { http } = await renderDashboard();
    await flushOverall(http);

    expect(await screen.findByText(/Nothing is running/)).toBeTruthy();
  });

  it('names the background work and the queue while something is running', async () => {
    await render(Dashboard, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    await vi.waitFor(() => http.expectOne('/api/v1/system/work').flush(busyWork));
    http.expectOne('/api/v1/campaigns').flush({ items: [{ id: CAMPAIGN, name: 'Warehouse NRW' }] });
    await flushOverall(http);

    // this is the answer to "the run says succeeded, so why do the leads keep trickling in?": it is named once as
    // what is running and once in the table with its queue
    expect(await screen.findAllByText(/Reading legal notices with the local model/)).toHaveLength(2);
    expect(screen.getByText(/1240 collected records are waiting/)).toBeTruthy();
  });
});

describe('niceMax', () => {
  it('rounds the axis top up to 1, 2, 5 or 10 times a power of ten', () => {
    expect([0, 1, 3, 7, 12, 48, 51, 101].map(niceMax)).toEqual([1, 1, 5, 10, 20, 50, 100, 200]);
  });
});
