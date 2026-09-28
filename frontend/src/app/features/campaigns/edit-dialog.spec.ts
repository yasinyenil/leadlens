import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { EditDialog } from './edit-dialog';

const CAMPAIGN = {
  id: '0199a000-0000-7000-8000-000000000001',
  name: 'Warehouse NRW',
  description: 'Warehouses in NRW',
  sources: ['OSM', 'WEBSITE'],
  status: 'ACTIVE',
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
    return { http: TestBed.inject(HttpTestingController), close };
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

  it('cannot be saved without a name', async () => {
    await renderDialog();

    await userEvent.clear(screen.getByRole('textbox', { name: /name/i }));

    expect(screen.getByRole('button', { name: 'Save' })).toHaveProperty('disabled', true);
  });
});
