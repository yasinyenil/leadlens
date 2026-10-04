import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { fireEvent, render, screen, within } from '@testing-library/angular';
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
      scheduleCron: '0 2 * * *',
      nextRunAt: '2026-09-27T00:00:00Z',
      createdAt: '2026-09-25T10:00:00Z',
    },
  ],
  nextCursor: null,
};

/** The list carries a page size and the archived flag now, so the query string is not part of the match (S3-17). */
const campaignsRequest = (request: { url: string }) => request.url === '/api/v1/campaigns';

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

    http.expectOne(campaignsRequest).flush(page);

    expect(await screen.findByText('Warehouse NRW')).toBeTruthy();
    expect(screen.getByText('Nordrhein-Westfalen')).toBeTruthy();
  });

  it('links to the wizard', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush(page);

    const link = await screen.findByRole('link', { name: /new campaign/i });

    expect(link.getAttribute('href')).toBe('/campaigns/new');
  });

  it('archives only after a second click, and says what stays', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush(page);

    await userEvent.click(await screen.findByRole('button', { name: 'Archive Warehouse NRW' }));
    // the first click only asks; nothing has been sent yet
    http.expectNone(`/api/v1/campaigns/${CAMPAIGN}`);

    await userEvent.click(screen.getByRole('button', { name: /confirm archiving/i }));
    const request = http.expectOne(`/api/v1/campaigns/${CAMPAIGN}`);
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
    // the list is read again, without the archived campaign
    await vi.waitFor(() =>
      http.expectOne(campaignsRequest).flush({ items: [], nextCursor: null }),
    );

    expect((await screen.findByRole('status')).textContent).toContain('was archived');
    expect(screen.queryByText('Warehouse NRW')).toBeNull();
  });

  it('offers editing and archiving only while the campaign is not archived', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush({
      items: [{ ...page.items[0], status: 'ARCHIVED' }],
      nextCursor: null,
    });

    expect(await screen.findByRole('button', { name: 'Edit Warehouse NRW' })).toHaveProperty(
      'disabled',
      true,
    );
    expect(screen.getByRole('button', { name: 'Archive Warehouse NRW' })).toHaveProperty(
      'disabled',
      true,
    );
  });

  it('explains an empty list', async () => {
    const http = await renderCampaigns();

    http.expectOne(campaignsRequest).flush({ items: [], nextCursor: null });

    expect(await screen.findByText(/no campaigns yet/i)).toBeTruthy();
  });

  it('starts a run and says so', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush(page);

    await userEvent.click(await screen.findByRole('button', { name: /run warehouse nrw/i }));
    await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: `/api/v1/campaigns/${CAMPAIGN}/runs` }).flush({
        id: 'run-1',
        status: 'RUNNING',
      }),
    );

    expect(await screen.findByRole('status')).toBeTruthy();
  });

  it('shows when a campaign last ran and how that ended (S3-23)', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush({
      items: [
        {
          ...page.items[0],
          lastRunAt: '2026-10-03T02:00:00Z',
          lastRunFinishedAt: '2026-10-03T02:04:00Z',
          lastRunStatus: 'PARTIAL',
        },
      ],
    });

    const row = (await screen.findByText('Warehouse NRW')).closest('tr')!;

    expect(within(row).getByText('Partial')).toBeTruthy();
    expect(within(row).getByText(/03\.10\.2026/)).toBeTruthy();
    expect(row.getAttribute('aria-busy')).toBeNull();
  });

  it('says so when a campaign has never run', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush(page);

    expect(await screen.findByText('Never run')).toBeTruthy();
  });

  it('marks the campaign that is running and does not let it be started twice', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush({
      items: [{ ...page.items[0], lastRunAt: '2026-10-04T10:00:00Z', lastRunStatus: 'RUNNING' }],
    });

    const row = (await screen.findByText('Warehouse NRW')).closest('tr')!;

    expect(row.getAttribute('aria-busy')).toBe('true');
    expect(row.classList.contains('campaigns-running')).toBe(true);
    expect(within(row).getByText(/Running since/)).toBeTruthy();
    expect(
      (within(row).getByRole('button', { name: 'Run Warehouse NRW' }) as HTMLButtonElement).disabled,
    ).toBe(true);
  });

  it('shows why a run was refused', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush(page);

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

  it('shows the schedule and when it runs next', async () => {
    const http = await renderCampaigns();

    http.expectOne(campaignsRequest).flush(page);

    expect(await screen.findByText('Every night at 02:00')).toBeTruthy();
    expect(screen.getByText(/^next /)).toBeTruthy();
  });

  it('changes the schedule in a dialog', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush(page);

    await userEvent.click(
      await screen.findByRole('button', { name: /schedule of warehouse nrw/i }),
    );
    await userEvent.click(await screen.findByRole('combobox', { name: 'Runs' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Manual only' }));
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    const patch = await vi.waitFor(() =>
      http.expectOne({ method: 'PATCH', url: `/api/v1/campaigns/${CAMPAIGN}` }),
    );
    expect(patch.request.body).toEqual({ scheduleCron: '' });
    patch.flush({ ...page.items[0], scheduleCron: null, nextRunAt: null });
    await vi.waitFor(() =>
      http
        .expectOne(campaignsRequest)
        .flush({ items: [{ ...page.items[0], scheduleCron: null, nextRunAt: null }], nextCursor: null }),
    );

    // wait for the notice itself: "Manual only" is also the closing dialog's selected value, so finding that text
    // first raced the save
    expect((await screen.findByRole('status')).textContent).toContain('manual only');
    expect(await screen.findAllByText('Manual only')).not.toHaveLength(0);
  });

  it('shows the message of a refused schedule', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush(page);

    await userEvent.click(
      await screen.findByRole('button', { name: /schedule of warehouse nrw/i }),
    );
    await userEvent.click(await screen.findByRole('combobox', { name: 'Runs' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Custom (cron)' }));
    // let the select's panel close first: typing while it hands focus back re-enters change detection
    await vi.waitFor(() => expect(screen.queryByRole('listbox')).toBeNull());
    fireEvent.input(await screen.findByLabelText('Cron expression'), {
      target: { value: '*/5 * * * *' },
    });
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    await vi.waitFor(() =>
      http
        .expectOne({ method: 'PATCH', url: `/api/v1/campaigns/${CAMPAIGN}` })
        .flush(
          { detail: 'scheduleCron runs more often than once an hour' },
          { status: 400, statusText: 'Bad Request' },
        ),
    );

    expect((await screen.findByRole('alert')).textContent).toContain('once an hour');
  });

  it('lists the runs with what started them', async () => {
    const http = await renderCampaigns();
    http.expectOne(campaignsRequest).flush(page);

    await userEvent.click(await screen.findByRole('button', { name: /runs of warehouse nrw/i }));
    await vi.waitFor(() =>
      http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/runs`).flush([
        {
          id: 'r2',
          status: 'PARTIAL',
          triggeredBy: 'schedule',
          startedAt: '2026-09-26T00:00:00Z',
          finishedAt: '2026-09-26T00:04:10Z',
          outcomes: [
            { source: 'OSM', status: 'SUCCEEDED', fetched: 40, stored: 38 },
            { source: 'JOBSUCHE', status: 'FAILED', fetched: 0, stored: 0, error: 'HTTP 503' },
          ],
        },
        {
          id: 'r1',
          status: 'SUCCEEDED',
          triggeredBy: 'admin',
          startedAt: '2026-09-25T10:00:00Z',
          finishedAt: '2026-09-25T10:00:35Z',
          outcomes: [],
        },
      ]),
    );

    const dialog = await screen.findByRole('dialog');
    const rows = await vi.waitFor(() => {
      const found = within(dialog).getAllByRole('row');
      expect(found).toHaveLength(3);
      return found;
    });
    expect(rows[1].textContent).toContain('Schedule');
    expect(rows[1].textContent).toContain('4 min');
    expect(rows[1].textContent).toContain('HTTP 503');
    expect(rows[2].textContent).toContain('admin');
    expect(rows[2].textContent).toContain('35 s');
  });
});
