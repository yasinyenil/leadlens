import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import type { Schemas } from '@/api/client';
import { renderApp, stubApi } from '@/test-support';
import Campaigns from './campaigns';

type CampaignView = Schemas['CampaignView'];

const campaign = (change: Partial<CampaignView>): CampaignView => ({
  id: '1',
  name: 'Warehouses NRW',
  regionType: 'ADMIN_AREA',
  regionName: 'Nordrhein-Westfalen',
  sources: ['OSM'],
  status: 'ACTIVE',
  createdAt: '2026-09-20T08:00:00Z',
  ...change,
});

const page = (...items: CampaignView[]) => ({
  body: { items, page: 1, pageSize: 50, total: items.length, totalPages: 1 },
});

const rowOf = async (name: string) => (await screen.findByText(name)).closest('tr')!;

describe('Campaigns: last run (S3-23)', () => {
  it('shows when a campaign last ran and how that ended', async () => {
    stubApi({
      'GET /api/v1/campaigns': page(
        campaign({
          lastRunAt: '2026-10-03T02:00:00Z',
          lastRunFinishedAt: '2026-10-03T02:04:00Z',
          lastRunStatus: 'PARTIAL',
        }),
      ),
    });
    renderApp(<Campaigns />);

    const row = await rowOf('Warehouses NRW');

    expect(within(row).getByText('Partial')).toBeInTheDocument();
    expect(within(row).getByText(/03\.10\.2026/)).toBeInTheDocument();
    expect(row).not.toHaveAttribute('aria-busy');
  });

  it('says so when a campaign has never run', async () => {
    stubApi({ 'GET /api/v1/campaigns': page(campaign({})) });
    renderApp(<Campaigns />);

    expect(within(await rowOf('Warehouses NRW')).getByText('Never run')).toBeInTheDocument();
  });

  it('marks the campaign that is running and does not let it be started twice', async () => {
    stubApi({
      'GET /api/v1/campaigns': page(
        campaign({
          id: '1',
          name: 'Warehouses NRW',
          lastRunAt: '2026-10-04T10:00:00Z',
          lastRunStatus: 'RUNNING',
        }),
        campaign({
          id: '2',
          name: 'Cold storage',
          lastRunAt: '2026-10-01T10:00:00Z',
          lastRunStatus: 'SUCCEEDED',
        }),
      ),
    });
    renderApp(<Campaigns />);

    const running = await rowOf('Warehouses NRW');
    const idle = await rowOf('Cold storage');

    expect(running).toHaveAttribute('aria-busy', 'true');
    expect(within(running).getByText(/Running since/)).toBeInTheDocument();
    expect(within(running).getByRole('button', { name: 'Run Warehouses NRW' })).toBeDisabled();
    expect(idle).not.toHaveAttribute('aria-busy');
    expect(within(idle).getByRole('button', { name: 'Run Cold storage' })).toBeEnabled();
  });

  it('shows the run in the row as soon as it has been started', async () => {
    let started = false;
    stubApi({
      'GET /api/v1/campaigns': () =>
        page(
          campaign(started ? { lastRunAt: '2026-10-04T10:00:00Z', lastRunStatus: 'RUNNING' } : {}),
        ),
      'POST /api/v1/campaigns/1/runs': () => {
        started = true;
        return { status: 202, body: { id: 'r1', status: 'RUNNING' } };
      },
    });
    renderApp(<Campaigns />);

    await userEvent.click(await screen.findByRole('button', { name: 'Run Warehouses NRW' }));

    expect(await screen.findByText(/Running since/)).toBeInTheDocument();
    expect(await screen.findByRole('status')).toHaveTextContent('Warehouses NRW is running.');
  });
});
