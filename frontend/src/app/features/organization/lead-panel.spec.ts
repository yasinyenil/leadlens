import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { render, screen, within } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { LeadPanel } from './lead-panel';

const ORG = '0199a000-0000-7000-8000-000000000020';
const LEAD = '0199a000-0000-7000-8000-000000000010';
const lead = {
  id: LEAD,
  campaignId: 'c1',
  campaignName: 'Warehouse NRW',
  organizationId: ORG,
  score: 61,
  scoreBreakdown: [
    {
      code: 'categoryFit',
      label: 'Category fit',
      points: 24,
      max: 30,
      reason: 'Kontraktlogistik (80 %)',
    },
  ],
  status: 'NEW',
};
const history = [
  {
    id: 'a1',
    type: 'CALL',
    body: 'Reached the warehouse manager',
    author: 'admin',
    createdAt: '2026-09-26T10:00:00Z',
  },
];

describe('LeadPanel', () => {
  const renderPanel = async (leads: object[] = [lead]) => {
    await render(LeadPanel, {
      inputs: { organizationId: ORG },
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    await vi.waitFor(() => http.expectOne(`/api/v1/organizations/${ORG}/leads`).flush(leads));
    if (leads.length) {
      await vi.waitFor(() => http.expectOne(`/api/v1/leads/${LEAD}/activities`).flush(history));
    }
    return { http, user: userEvent.setup() };
  };

  it('shows the lead, its score, status and history', async () => {
    await renderPanel();

    expect(await screen.findByText('Warehouse NRW')).toBeTruthy();
    expect(screen.getByRole('img', { name: 'Score 61 of 100' })).toBeTruthy();
    expect(screen.getByRole('combobox', { name: 'Status' }).textContent).toContain('New');
    const entries = within(screen.getByRole('list', { name: 'History' })).getAllByRole('listitem');
    expect(entries[0].textContent).toContain('Reached the warehouse manager');
    expect(entries[0].textContent).toContain('admin');
  });

  it('changes the status and shows the change in the history', async () => {
    const { http, user } = await renderPanel();

    await user.click(await screen.findByRole('combobox', { name: 'Status' }));
    await user.click(await screen.findByRole('option', { name: 'Qualified' }));

    const patch = await vi.waitFor(() =>
      http.expectOne({ method: 'PATCH', url: `/api/v1/leads/${LEAD}` }),
    );
    expect(patch.request.body).toEqual({ status: 'QUALIFIED' });
    patch.flush({ ...lead, status: 'QUALIFIED' });
    await vi.waitFor(() =>
      http.expectOne(`/api/v1/leads/${LEAD}/activities`).flush([
        {
          id: 'a2',
          type: 'STATUS_CHANGE',
          body: 'NEW → QUALIFIED',
          author: 'admin',
          createdAt: '2026-09-26T11:00:00Z',
        },
        ...history,
      ]),
    );

    expect(await screen.findByText('NEW → QUALIFIED')).toBeTruthy();
  });

  it('adds a note on top of the history', async () => {
    const { http, user } = await renderPanel();

    await user.type(await screen.findByLabelText('What happened'), 'Wants an offer in Q4');
    await user.click(screen.getByRole('button', { name: 'Add' }));

    const post = await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: `/api/v1/leads/${LEAD}/activities` }),
    );
    expect(post.request.body).toEqual({ type: 'NOTE', body: 'Wants an offer in Q4' });
    post.flush({
      id: 'a3',
      type: 'NOTE',
      body: 'Wants an offer in Q4',
      author: 'admin',
      createdAt: '2026-09-26T12:00:00Z',
    });

    await vi.waitFor(() =>
      expect(
        within(screen.getByRole('list', { name: 'History' })).getAllByRole('listitem')[0]
          .textContent,
      ).toContain('Wants an offer in Q4'),
    );
    expect((screen.getByLabelText('What happened') as HTMLTextAreaElement).value).toBe('');
  });

  it('says when the company is no lead anywhere', async () => {
    await renderPanel([]);

    expect(await screen.findByText(/not a lead in any campaign/)).toBeTruthy();
  });
});
