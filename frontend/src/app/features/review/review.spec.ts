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

describe('Review page', () => {
  const renderReview = async (taxonomy = categories, unclassified = queue) => {
    await render(Review, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    http
      .expectOne('/api/v1/campaigns')
      .flush({ items: [{ id: CAMPAIGN, name: 'Warehouse NRW' }], nextCursor: null });
    await vi.waitFor(() =>
      http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/taxonomy`).flush(taxonomy),
    );
    await vi.waitFor(() =>
      http.expectOne(`/api/v1/review/unclassified?campaignId=${CAMPAIGN}`).flush(unclassified),
    );
    return { http, user: userEvent.setup() };
  };

  it('lists the companies that fit no category', async () => {
    await renderReview();

    expect(await screen.findByRole('link', { name: 'Muster Handels GmbH' })).toBeTruthy();
    expect(screen.getByText('Großhandel mit Lager')).toBeTruthy();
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

  it('says when there is nothing to review', async () => {
    await renderReview(categories, []);

    expect(await screen.findByText(/nothing to review/i)).toBeTruthy();
  });

  it('explains a campaign without categories', async () => {
    await renderReview([], []);

    expect(await screen.findByText(/has no categories/i)).toBeTruthy();
  });
});
