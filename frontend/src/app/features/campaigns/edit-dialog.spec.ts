import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { EditDialog } from './edit-dialog';

const KEYWORDS = [
  { term: 'Lagerlogistik', kind: 'SEED', approved: true },
  { term: 'Kontraktlogistik', kind: 'EXPANDED', approved: true },
  { term: 'building=warehouse', kind: 'OSM_TAG', approved: true },
  { term: 'Lagerfeuer', kind: 'NEGATIVE', approved: false },
];

const CATEGORIES = [
  { code: 'KONTRAKTLOGISTIK', label: 'Kontraktlogistik / 3PL', description: 'Lagern für andere.' },
];

const CAMPAIGN = {
  id: '0199a000-0000-7000-8000-000000000001',
  name: 'Warehouse NRW',
  description: 'Warehouses in NRW',
  sources: ['OSM', 'WEBSITE'],
  status: 'ACTIVE',
  regionType: 'ADMIN_AREA',
  regionCode: 'DE-NW',
  regionName: 'Nordrhein-Westfalen',
};

describe('Campaign edit dialog', () => {
  const renderDialog = async () => {
    const close = vi.fn();
    await render(EditDialog, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: BASE_PATH, useValue: '' },
        { provide: MAT_DIALOG_DATA, useValue: CAMPAIGN },
        { provide: MatDialogRef, useValue: { close } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    // the dialog shows what the campaign searches for, so it loads the terms and the categories (S3-17)
    await vi.waitFor(() => http.expectOne(`/api/v1/campaigns/${CAMPAIGN.id}/keywords`).flush(KEYWORDS));
    http.expectOne(`/api/v1/campaigns/${CAMPAIGN.id}/taxonomy`).flush(CATEGORIES);
    return { http, close };
  };

  it('sends only the fields it edits, and closes with the saved campaign', async () => {
    const { http, close } = await renderDialog();

    const name = screen.getByRole('textbox', { name: /name/i });
    await userEvent.clear(name);
    await userEvent.type(name, 'Lager NRW');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    const request = http.expectOne(`/api/v1/campaigns/${CAMPAIGN.id}`);
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({
      name: 'Lager NRW',
      description: 'Warehouses in NRW',
      // WEBSITE is not an option: every website found is followed anyway, so it is not offered or sent back
      sources: ['OSM'],
      status: 'ACTIVE',
    });

    const saved = { ...CAMPAIGN, name: 'Lager NRW' };
    request.flush(saved);
    await vi.waitFor(() => expect(close).toHaveBeenCalledWith(saved));
  });

  it('shows what the backend refused instead of closing', async () => {
    const { http, close } = await renderDialog();

    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    http.expectOne(`/api/v1/campaigns/${CAMPAIGN.id}`).flush(
      { detail: 'A campaign needs at least one source' },
      { status: 400, statusText: 'Bad Request' },
    );

    expect((await screen.findByRole('alert')).textContent).toContain('at least one source');
    expect(close).not.toHaveBeenCalled();
  });

  it('shows what the campaign searches for, including the terms the model suggested', async () => {
    await renderDialog();

    // this was only visible inside the wizard before (S3-17)
    expect(await screen.findByText('Lagerlogistik')).toBeTruthy();
    expect(screen.getByText('Kontraktlogistik')).toBeTruthy();
    expect(screen.getByText('building=warehouse')).toBeTruthy();
    expect(screen.getByText('Kontraktlogistik / 3PL')).toBeTruthy();
    expect(screen.getByText('Nordrhein-Westfalen', { exact: false })).toBeTruthy();
  });

  it('excludes a word the operator types, which the wizard could not do', async () => {
    const { http } = await renderDialog();

    await userEvent.type(
      await screen.findByRole('textbox', { name: /exclude a word/i }),
      'Solarium',
    );
    await userEvent.click(screen.getByRole('button', { name: 'Exclude the word' }));
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    const keywords = http.expectOne(`/api/v1/campaigns/${CAMPAIGN.id}/keywords`);
    expect(keywords.request.method).toBe('PUT');
    expect(keywords.request.body.keywords).toEqual([
      { term: 'Lagerlogistik', kind: 'SEED', language: undefined, approved: true },
      { term: 'Kontraktlogistik', kind: 'EXPANDED', language: undefined, approved: true },
      { term: 'building=warehouse', kind: 'OSM_TAG', language: undefined, approved: true },
      { term: 'Solarium', kind: 'NEGATIVE', language: undefined, approved: true },
    ]);
  });

  it('refuses a tag that is not key=value', async () => {
    await renderDialog();

    await userEvent.type(await screen.findByRole('textbox', { name: /add a tag/i }), 'warehouse');
    await userEvent.click(screen.getByRole('button', { name: 'Add the tag' }));

    expect((await screen.findByRole('alert')).textContent).toContain('key=value');
  });

  it('cannot be saved without a name', async () => {
    await renderDialog();

    await userEvent.clear(screen.getByRole('textbox', { name: /name/i }));

    expect(screen.getByRole('button', { name: 'Save' })).toHaveProperty('disabled', true);
  });
});
