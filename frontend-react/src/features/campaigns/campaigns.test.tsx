import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import type { Schemas } from '@/api/client';
import { renderApp, stubApi as stubCalls } from '@/test-support';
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

/** The page also asks which types exist; a test that is not about them has none. */
const stubApi = (replies: Parameters<typeof stubCalls>[0]) =>
  stubCalls({ 'GET /api/v1/campaigns/types': { body: [] }, ...replies });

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

describe('Campaigns: types (S3-24)', () => {
  it('shows the types of a campaign under its name', async () => {
    stubApi({
      'GET /api/v1/campaigns': page(campaign({ types: ['Bayern', 'Windenergie'] })),
    });
    renderApp(<Campaigns />);

    const types = within(await rowOf('Warehouses NRW')).getByRole('list', {
      name: 'Types of Warehouses NRW',
    });

    expect(
      within(types)
        .getAllByRole('listitem')
        .map((item) => item.textContent),
    ).toEqual(['Bayern', 'Windenergie']);
  });

  it('asks only for the campaigns that have the ticked types', async () => {
    const calls = stubApi({
      'GET /api/v1/campaigns/types': { body: ['Bayern', 'Windenergie'] },
      'GET /api/v1/campaigns': (request) =>
        new URL(request.url).searchParams.getAll('type').length > 0
          ? page(campaign({ id: '2', name: 'Wind Bayern', types: ['Bayern', 'Windenergie'] }))
          : page(campaign({}), campaign({ id: '2', name: 'Wind Bayern' })),
    });
    renderApp(<Campaigns />);
    await rowOf('Warehouses NRW');

    await userEvent.click(screen.getByRole('button', { name: 'Filter by type' }));
    await userEvent.click(await screen.findByRole('menuitemcheckbox', { name: 'Windenergie' }));
    await userEvent.click(screen.getByRole('menuitemcheckbox', { name: 'Bayern' }));

    await waitFor(() => expect(screen.queryByText('Warehouses NRW')).not.toBeInTheDocument());
    expect(screen.getByText('Wind Bayern')).toBeInTheDocument();
    const asked = calls.mock.calls
      .map(([request]) => new URL(request.url))
      .filter((url) => url.pathname === '/api/v1/campaigns')
      .at(-1)!;
    expect(asked.searchParams.getAll('type')).toEqual(['Windenergie', 'Bayern']);
  });

  it('has no type filter while no campaign has a type', async () => {
    stubApi({ 'GET /api/v1/campaigns': page(campaign({})) });
    renderApp(<Campaigns />);
    await rowOf('Warehouses NRW');

    expect(screen.queryByRole('button', { name: 'Filter by type' })).not.toBeInTheDocument();
  });
});
