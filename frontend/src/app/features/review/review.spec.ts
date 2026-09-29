import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { Review } from './review';

const CAMPAIGN = '0199a000-0000-7000-8000-000000000001';
const ORG = '0199a000-0000-7000-8000-000000000020';
const PAIR = '0199a000-0000-7000-8000-000000000030';

const categories = [
  { code: 'CONTRACT_LOGISTICS', label: 'Kontraktlogistik', description: 'Lagert für Kunden.' },
  { code: 'FORWARDING', label: 'Spedition', description: 'Organisiert Transporte.' },
];
const queue = [
  {
    organizationId: ORG,
    name: 'Muster Handels GmbH',
    city: 'Krefeld',
    description: 'Großhandel mit Lager',
    classifiedAt: '2026-09-26T10:00:00Z',
  },
];

const duplicates = [
  {
    id: PAIR,
    rule: 'NAME_CITY',
    reason: 'Similar name (100 %) in Krefeld',
    similarity: 1,
    left: {
      organizationId: '0199a000-0000-7000-8000-000000000031',
      name: 'Rheinlager Krefeld GmbH',
      address: 'Hafenstraße 1, 47809 Krefeld',
      phones: ['+492151555123'],
      sources: ['OSM'],
    },
    right: {
      organizationId: '0199a000-0000-7000-8000-000000000032',
      name: 'Rheinlager Krefeld',
      address: '47807 Krefeld',
      phones: [],
      sources: ['JOBSUCHE'],
    },
  },
];

describe('Review page', () => {
  const renderReview = async (
    taxonomy = categories,
    unclassified = queue,
    pairs: typeof duplicates = [],
  ) => {
    await render(Review, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/v1/review/merge-candidates').flush(pairs);
    http
      .expectOne('/api/v1/campaigns')
      .flush({ items: [{ id: CAMPAIGN, name: 'Warehouse NRW' }], nextCursor: null });
    await vi.waitFor(() =>
      http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/taxonomy`).flush(taxonomy),
    );
    await vi.waitFor(() =>
      http.expectOne(`/api/v1/review/unclassified?campaignId=${CAMPAIGN}`).flush(unclassified),
    );
    const user = userEvent.setup();
    /** The two queues are tabs now (S3-17), and an inactive tab's content is hidden from the roles. */
    const openDuplicates = async () => {
      await user.click(await screen.findByRole('tab', { name: /possible duplicates/i }));
    };
    return { http, user, openDuplicates };
  };

  it('lists the companies that fit no category', async () => {
    await renderReview();

    expect(await screen.findByRole('link', { name: 'Muster Handels GmbH' })).toBeTruthy();
    // the description is shown truncated and repeated in its tooltip, so there are two
    expect(screen.getAllByText('Großhandel mit Lager').length).toBeGreaterThan(0);
  });

  it('assigns the picked categories and takes the company off the list', async () => {
    const { http, user } = await renderReview();

    await user.click(await screen.findByRole('combobox', { name: /categories for muster/i }));
    await user.click(await screen.findByRole('option', { name: 'Spedition' }));
    await user.keyboard('{Escape}');
    await user.click(screen.getByRole('button', { name: 'Assign' }));

    const request = await vi.waitFor(() =>
      http.expectOne({ method: 'PUT', url: `/api/v1/organizations/${ORG}/categories` }),
    );
    expect(request.request.body).toEqual({ campaignId: CAMPAIGN, codes: ['FORWARDING'] });
    request.flush(null, { status: 204, statusText: 'No Content' });

    await vi.waitFor(() =>
      expect(screen.queryByRole('link', { name: 'Muster Handels GmbH' })).toBeNull(),
    );
    expect(screen.getByRole('status').textContent).toContain('sorted');
  });

  it('counts the open work in the tabs', async () => {
    await renderReview(categories, queue, duplicates);

    expect((await screen.findByRole('tab', { name: /not categorized/i })).textContent).toContain('1');
    expect(screen.getByRole('tab', { name: /possible duplicates/i }).textContent).toContain('1');
  });

  it('marks the fields both companies agree on', async () => {
    const { openDuplicates } = await renderReview(categories, [], [
      {
        ...duplicates[0],
        right: { ...duplicates[0].right, address: 'Hafenstraße 1, 47809 Krefeld' },
      },
    ]);
    await openDuplicates();

    const pair = await screen.findByRole('group', { name: /similar name/i });
    // the address is the same on both sides, which is the evidence for merging
    expect(pair.querySelectorAll('.review-same')).toHaveLength(1);
    expect(pair.querySelectorAll('.review-differs').length).toBeGreaterThan(0);
  });

  it('says when there is nothing to review', async () => {
    await renderReview(categories, []);

    expect(await screen.findByText(/nothing to review/i)).toBeTruthy();
  });

  it('explains a campaign without categories', async () => {
    await renderReview([], []);

    expect(await screen.findByText(/has no categories/i)).toBeTruthy();
  });

  it('shows a possible duplicate field by field', async () => {
    const { openDuplicates } = await renderReview(categories, [], duplicates);
    await openDuplicates();

    const pair = await screen.findByRole('group', { name: /similar name \(100 %\) in krefeld/i });
    expect(pair.textContent).toContain('Hafenstraße 1, 47809 Krefeld');
    expect(pair.textContent).toContain('+492151555123');
    expect(screen.getByRole('link', { name: 'Rheinlager Krefeld' })).toBeTruthy();
  });

  it('merges a pair and reloads the queue', async () => {
    const { http, user, openDuplicates } = await renderReview(categories, [], duplicates);
    await openDuplicates();

    await user.click(await screen.findByRole('button', { name: 'Merge' }));

    await vi.waitFor(() =>
      http
        .expectOne({ method: 'POST', url: `/api/v1/review/merge-candidates/${PAIR}:merge` })
        .flush({ survivorId: duplicates[0].left.organizationId }),
    );
    await vi.waitFor(() => http.expectOne('/api/v1/review/merge-candidates').flush([]));
    expect(await screen.findByText(/no possible duplicates/i)).toBeTruthy();
    expect(screen.getByRole('status').textContent).toContain('now one company');
  });

  it('keeps a pair apart', async () => {
    const { http, user, openDuplicates } = await renderReview(categories, [], duplicates);
    await openDuplicates();

    await user.click(await screen.findByRole('button', { name: 'Keep apart' }));

    await vi.waitFor(() =>
      http
        .expectOne({ method: 'POST', url: `/api/v1/review/merge-candidates/${PAIR}:reject` })
        .flush(null, { status: 204, statusText: 'No Content' }),
    );
    expect(await screen.findByText(/no possible duplicates/i)).toBeTruthy();
    expect(screen.getByRole('status').textContent).toContain('stay apart');
  });

  it('reports a pair somebody else already decided', async () => {
    const { http, user, openDuplicates } = await renderReview(categories, [], duplicates);
    await openDuplicates();

    await user.click(await screen.findByRole('button', { name: 'Merge' }));

    await vi.waitFor(() =>
      http
        .expectOne({ method: 'POST', url: `/api/v1/review/merge-candidates/${PAIR}:merge` })
        .flush({ title: 'Conflict' }, { status: 409, statusText: 'Conflict' }),
    );
    await vi.waitFor(() => http.expectOne('/api/v1/review/merge-candidates').flush([]));
    expect((await screen.findByRole('alert')).textContent).toContain('decided them already');
  });
});
