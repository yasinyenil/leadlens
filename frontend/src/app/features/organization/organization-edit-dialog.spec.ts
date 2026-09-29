import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { OrganizationEditDialog } from './organization-edit-dialog';

const ORGANIZATION = {
  id: '0199a000-0000-7000-8000-000000000020',
  name: 'Rheinlager GmbH',
  legalForm: 'GmbH',
  domain: 'alt-rheinlager.de',
  description: 'Lagert Waren.',
  staffingAgency: false,
};

describe('Organization edit dialog', () => {
  const renderDialog = async () => {
    const close = vi.fn();
    await render(OrganizationEditDialog, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: BASE_PATH, useValue: '' },
        { provide: MAT_DIALOG_DATA, useValue: ORGANIZATION },
        { provide: MatDialogRef, useValue: { close } },
      ],
    });
    return { http: TestBed.inject(HttpTestingController), close };
  };

  it('sends only the fields that changed', async () => {
    const { http, close } = await renderDialog();

    const domain = screen.getByRole('textbox', { name: /domain/i });
    await userEvent.clear(domain);
    await userEvent.type(domain, 'rheinlager-krefeld.de');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    const request = http.expectOne(`/api/v1/organizations/${ORGANIZATION.id}`);
    expect(request.request.method).toBe('PATCH');
    // the name, the description and the rest are untouched, so they are not sent and keep their provenance
    expect(request.request.body).toEqual({ domain: 'rheinlager-krefeld.de' });

    const saved = { ...ORGANIZATION, domain: 'rheinlager-krefeld.de' };
    request.flush(saved);
    await vi.waitFor(() => expect(close).toHaveBeenCalledWith(saved));
  });

  it('clears a value the sources got wrong by emptying the field', async () => {
    const { http } = await renderDialog();

    await userEvent.clear(screen.getByRole('textbox', { name: /description/i }));
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    expect(http.expectOne(`/api/v1/organizations/${ORGANIZATION.id}`).request.body).toEqual({
      description: '',
    });
  });

  it('unflags a staffing agency', async () => {
    const { http } = await renderDialog();

    await userEvent.click(screen.getByRole('checkbox', { name: /staffing agency/i }));
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    expect(http.expectOne(`/api/v1/organizations/${ORGANIZATION.id}`).request.body).toEqual({
      staffingAgency: true,
    });
  });

  it('shows what the backend refused instead of closing', async () => {
    const { http, close } = await renderDialog();

    await userEvent.clear(screen.getByRole('textbox', { name: /domain/i }));
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    http
      .expectOne(`/api/v1/organizations/${ORGANIZATION.id}`)
      .flush({ detail: 'That domain belongs to somebody else' }, { status: 400, statusText: 'Bad Request' });

    expect((await screen.findByRole('alert')).textContent).toContain('belongs to somebody else');
    expect(close).not.toHaveBeenCalled();
  });

  it('cannot be saved without a name', async () => {
    await renderDialog();

    await userEvent.clear(screen.getByRole('textbox', { name: /company name/i }));

    expect(screen.getByRole('button', { name: 'Save' })).toHaveProperty('disabled', true);
  });
});
