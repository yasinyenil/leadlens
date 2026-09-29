import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { Organization } from './organization';

const ID = '0199a000-0000-7000-8000-000000000020';

const profile = {
  id: ID,
  name: 'Rheinlager GmbH & Co. KG',
  legalForm: 'GmbH & Co. KG',
  registerCourt: 'Amtsgericht Krefeld',
  registerNumber: 'HRB 12345',
  vatId: 'DE123456788',
  domain: 'rheinlager-krefeld.de',
  createdAt: '2026-09-25T08:00:00Z',
  locations: [
    {
      id: 'l1',
      kind: 'UNKNOWN',
      street: 'Hafenstraße 14',
      postalCode: '47809',
      city: 'Krefeld',
      countryCode: 'DE',
    },
  ],
  contacts: [{ id: 'k1', type: 'EMAIL', value: 'info@rheinlager-krefeld.de', generic: true }],
  people: [
    { fullName: 'Anna Bergmann', role: 'Geschäftsführer', lastConfirmedAt: '2026-09-25T08:00:00Z' },
  ],
  aliases: ['Rheinlager Krefeld'],
  wzCode: '52',
  wzLabel: 'Lagerei sowie Erbringung von sonstigen Dienstleistungen für den Verkehr',
  categories: [
    { campaignId: 'c1', code: 'CONTRACT_LOGISTICS', label: 'Kontraktlogistik', confidence: 0.9 },
  ],
  signals: [
    {
      type: 'JOB_POSTING',
      title: 'Fachkraft für Lagerlogistik (m/w/d)',
      url: 'https://www.arbeitsagentur.de/jobsuche/jobdetail/10001-1000123456-S',
      occurredAt: '2026-09-19T22:00:00Z',
    },
  ],
  provenance: [
    {
      field: 'register_number',
      source: 'WEBSITE',
      method: 'LLM',
      confidence: 1,
      observedAt: '2026-09-25T08:00:00Z',
      evidence: 'Registernummer: HRB 12345',
      sourceUrl: 'https://rheinlager-krefeld.de/impressum',
    },
    {
      field: 'name',
      source: 'OSM',
      method: 'SOURCE_FIELD',
      confidence: 1,
      observedAt: '2026-09-24T08:00:00Z',
      evidence: null,
      sourceUrl: null,
    },
  ],
};

describe('Organization profile', () => {
  const renderProfile = async (status = 200, body: object = profile, similar: object[] = []) => {
    await render(Organization, {
      inputs: { id: ID },
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    const request = TestBed.inject(HttpTestingController).expectOne(`/api/v1/organizations/${ID}`);
    if (status === 200) {
      request.flush(body);
      await vi.waitFor(() =>
        TestBed.inject(HttpTestingController)
          .expectOne(`/api/v1/organizations/${ID}/similar?limit=8`)
          .flush(similar),
      );
    } else {
      request.flush('boom', { status, statusText: 'Error' });
    }
    return TestBed.inject(HttpTestingController);
  };

  it('adds the website a source never found', async () => {
    const http = await renderProfile();

    await userEvent.type(
      await screen.findByRole('textbox', { name: /value/i }),
      'https://rheinlager-krefeld.de',
    );
    await userEvent.click(screen.getByRole('button', { name: 'Add' }));

    const request = http.expectOne(`/api/v1/organizations/${ID}/contacts`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      type: 'WEBSITE',
      value: 'https://rheinlager-krefeld.de',
    });
    request.flush({
      ...profile,
      contacts: [
        ...profile.contacts,
        { id: 'k2', type: 'WEBSITE', value: 'https://rheinlager-krefeld.de', generic: true },
      ],
    });

    expect(await screen.findByText('https://rheinlager-krefeld.de')).toBeTruthy();
  });

  it('removes a contact that is wrong', async () => {
    const http = await renderProfile();

    await userEvent.click(
      await screen.findByRole('button', { name: /remove info@rheinlager-krefeld.de/i }),
    );

    const request = http.expectOne(`/api/v1/organizations/${ID}/contacts/k1`);
    expect(request.request.method).toBe('DELETE');
    request.flush({ ...profile, contacts: [] });

    await vi.waitFor(() =>
      expect(screen.queryByText('info@rheinlager-krefeld.de')).toBeNull(),
    );
  });

  it('adds an address, which the geocoder then puts on the map', async () => {
    const http = await renderProfile();

    await userEvent.type(await screen.findByRole('textbox', { name: /^street/i }), 'Am Hafen 2');
    await userEvent.type(screen.getByRole('textbox', { name: /postal code/i }), '47059');
    await userEvent.type(screen.getByRole('textbox', { name: /^city/i }), 'Duisburg');
    await userEvent.click(screen.getByRole('button', { name: /add address/i }));

    const request = http.expectOne(`/api/v1/organizations/${ID}/locations`);
    expect(request.request.body).toEqual({
      street: 'Am Hafen 2',
      postalCode: '47059',
      city: 'Duisburg',
    });
    request.flush({
      ...profile,
      locations: [
        ...profile.locations,
        { id: 'l2', kind: 'UNKNOWN', street: 'Am Hafen 2', postalCode: '47059', city: 'Duisburg', countryCode: 'DE' },
      ],
    });

    // no coordinates yet, and the page says so instead of leaving it a mystery
    expect(await screen.findAllByText(/coordinates are being looked up/i)).not.toHaveLength(0);
  });

  it('removes an address', async () => {
    const http = await renderProfile();

    await userEvent.click(await screen.findByRole('button', { name: /remove the address in krefeld/i }));

    const request = http.expectOne(`/api/v1/organizations/${ID}/locations/l1`);
    expect(request.request.method).toBe('DELETE');
    request.flush({ ...profile, locations: [] });

    expect(await screen.findByText(/no address known/i)).toBeTruthy();
  });

  it('shows the legal identity of the company', async () => {
    await renderProfile();

    expect(await screen.findByRole('heading', { name: /Rheinlager/ })).toBeTruthy();
    expect(screen.getByText(/Amtsgericht Krefeld · HRB 12345/)).toBeTruthy();
    expect(screen.getByText('DE123456788')).toBeTruthy();
  });

  it('lists job postings as signals, linked to the posting', async () => {
    await renderProfile();

    const link = await screen.findByRole('link', { name: /Fachkraft für Lagerlogistik/ });
    expect(link.getAttribute('href')).toBe(
      'https://www.arbeitsagentur.de/jobsuche/jobdetail/10001-1000123456-S',
    );
    expect(screen.getByText('Job posting')).toBeTruthy();
  });

  it('shows the WZ division and the categories', async () => {
    await renderProfile();

    expect(await screen.findByText(/WZ 52 · Lagerei/)).toBeTruthy();
    expect(screen.getByText('Kontraktlogistik')).toBeTruthy();
  });

  it('lists similar companies with a link and their similarity', async () => {
    await renderProfile(200, profile, [
      {
        organizationId: '0199a000-0000-7000-8000-000000000099',
        name: 'Ruhr Logistikzentrum GmbH',
        city: 'Duisburg',
        similarity: 0.83,
      },
    ]);

    const link = await screen.findByRole('link', { name: 'Ruhr Logistikzentrum GmbH' });
    expect(link.getAttribute('href')).toBe('/organizations/0199a000-0000-7000-8000-000000000099');
    expect(screen.getByText('83 %')).toBeTruthy();
  });

  it('says when no similar companies are known yet', async () => {
    await renderProfile();

    expect(await screen.findByText(/compared a few minutes after/)).toBeTruthy();
  });

  it('says when the company is a staffing agency', async () => {
    await renderProfile(200, { ...profile, staffingAgency: true });

    expect((await screen.findByRole('note')).textContent).toContain('Staffing agency');
  });

  it('says nothing about staffing for an ordinary company', async () => {
    await renderProfile();

    await screen.findByRole('heading', { name: /Rheinlager/ });
    expect(screen.queryByRole('note')).toBeNull();
  });

  it('names the people the Impressum names, with their role', async () => {
    await renderProfile();

    expect(await screen.findByText(/Anna Bergmann/)).toBeTruthy();
    expect(screen.getByText('Geschäftsführer')).toBeTruthy();
  });

  it('shows where every field came from, with the quote it was read from', async () => {
    await renderProfile();

    expect(await screen.findByText('Registernummer: HRB 12345')).toBeTruthy();
    expect(screen.getByText(/WEBSITE \(LLM\)/)).toBeTruthy();
  });

  it('puts a source marker next to the value itself', async () => {
    await renderProfile();

    // the icon carries the source, the method and the quote, so hovering a field answers "says who?"
    const marker = await screen.findByLabelText(/WEBSITE · llm/);

    expect(marker.textContent).toBe('language');
  });

  it('reports a failure instead of an empty page', async () => {
    await renderProfile(404);

    expect(await screen.findByRole('alert')).toBeTruthy();
  });
});
