import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { Imports } from './imports';

const CAMPAIGN = '0199a000-0000-7000-8000-000000000001';
const CSV = 'Firma;Straße;PLZ;Ort;Halle\nRheinlager Krefeld GmbH;Hafenstraße 12;47809;Krefeld;A3\n';

describe('Import page', () => {
  const renderImports = async (history: object[] = []) => {
    await render(Imports, {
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
    await vi.waitFor(() => http.expectOne(`/api/v1/campaigns/${CAMPAIGN}/imports`).flush(history));
    return { http, user: userEvent.setup() };
  };

  const choose = async (
    user: ReturnType<typeof userEvent.setup>,
    content = CSV,
    name = 'logimat.csv',
  ) =>
    user.upload(screen.getByLabelText('CSV file'), new File([content], name, { type: 'text/csv' }));

  it('reads the columns and suggests a mapping before uploading', async () => {
    const { user } = await renderImports();

    await choose(user);

    expect(await screen.findByText(/5 columns, separated by ";"/)).toBeTruthy();
    expect(screen.getByRole('combobox', { name: /company name/i }).textContent).toContain('Firma');
    expect(screen.getByRole('combobox', { name: /postal code/i }).textContent).toContain('PLZ');
    expect(screen.getByRole('cell', { name: 'Rheinlager Krefeld GmbH' })).toBeTruthy();
  });

  it('uploads the file with the label and the mapping', async () => {
    const { http, user } = await renderImports();
    await choose(user);
    await user.type(screen.getByLabelText(/where the list comes from/i), 'LogiMAT 2026');

    await user.click(await screen.findByRole('button', { name: 'Import' }));

    const request = await vi.waitFor(() =>
      http.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/imports/csv'),
    );
    // the generated client encodes the values itself
    const param = (name: string) => decodeURIComponent(request.request.params.get(name) ?? '');
    expect(param('campaignId')).toBe(CAMPAIGN);
    expect(param('sourceLabel')).toBe('LogiMAT 2026');
    expect(param('delimiter')).toBe(';');
    expect(JSON.parse(param('mapping'))).toEqual({
      name: 'Firma',
      street: 'Straße',
      postalCode: 'PLZ',
      city: 'Ort',
    });
    expect((request.request.body as FormData).get('file')).toBeTruthy();
    request.flush({
      id: 'i1',
      fileName: 'logimat.csv',
      sourceLabel: 'LogiMAT 2026',
      rowsTotal: 3,
      rowsStored: 2,
      rowsUnchanged: 0,
      rowsSkipped: 1,
      errors: ['Row 4: no company name'],
      createdAt: '2026-09-26T16:00:00Z',
    });

    expect((await screen.findByRole('status')).textContent).toContain('2 new');
    expect(screen.getByText('Row 4: no company name')).toBeTruthy();
    expect(screen.getByRole('link', { name: 'leads page' })).toBeTruthy();
  });

  it('needs a label before it imports', async () => {
    const { user } = await renderImports();

    await choose(user);

    expect((await screen.findByRole('button', { name: 'Import' })).hasAttribute('disabled')).toBe(
      true,
    );
  });

  it('shows why the backend refused the file', async () => {
    const { http, user } = await renderImports();
    await choose(user);
    await user.type(screen.getByLabelText(/where the list comes from/i), 'LogiMAT 2026');
    await user.click(await screen.findByRole('button', { name: 'Import' }));

    await vi.waitFor(() =>
      http
        .expectOne((r) => r.url === '/api/v1/imports/csv')
        .flush(
          { detail: 'The file has no column Firma' },
          { status: 400, statusText: 'Bad Request' },
        ),
    );

    expect((await screen.findByRole('alert')).textContent).toContain('no column Firma');
  });

  it('lists the earlier imports of the campaign', async () => {
    await renderImports([
      {
        id: 'i0',
        fileName: 'crm.csv',
        sourceLabel: 'Own CRM export',
        rowsStored: 40,
        rowsUnchanged: 2,
        rowsSkipped: 1,
        createdAt: '2026-09-20T09:00:00Z',
      },
    ]);

    expect(await screen.findByText('Own CRM export')).toBeTruthy();
    expect(screen.getByText('40 / 2 / 1')).toBeTruthy();
  });
});
