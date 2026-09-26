import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { render, screen, waitFor } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { Settings } from './settings';

const URL = '/api/v1/compliance/suppressions';

const entry = {
  id: '0199a000-0000-7000-8000-0000000000e1',
  kind: 'EMAIL',
  hint: 'in…@rheinlager.de',
  reason: 'Objection by email',
  createdBy: 'admin',
  createdAt: '2026-09-26T10:00:00Z',
};

describe('Settings page', () => {
  const renderSettings = async (entries: object[] = []) => {
    await render(Settings, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    http.expectOne(URL).flush(entries);
    return { http, user: userEvent.setup() };
  };

  it('lists the suppressed entries by their hint', async () => {
    await renderSettings([entry]);

    expect(await screen.findByText('in…@rheinlager.de')).toBeTruthy();
    expect(screen.getByText('Email address')).toBeTruthy();
    expect(screen.getByText('Objection by email')).toBeTruthy();
  });

  it('says when nothing is suppressed', async () => {
    await renderSettings();

    expect(await screen.findByText('Nothing is suppressed yet.')).toBeTruthy();
  });

  it('adds a domain', async () => {
    const { http, user } = await renderSettings();

    await user.type(screen.getByLabelText('Value'), ' rheinlager.de ');
    await user.type(screen.getByLabelText('Reason'), 'Asked by phone');
    await user.click(screen.getByRole('button', { name: /suppress/i }));

    const request = http.expectOne((r) => r.url === URL && r.method === 'POST');
    expect(request.request.body).toEqual({
      kind: 'DOMAIN',
      value: 'rheinlager.de',
      reason: 'Asked by phone',
    });
    request.flush(
      { ...entry, id: 'd1', kind: 'DOMAIN', hint: 'rh…er.de' },
      { status: 201, statusText: 'Created' },
    );

    expect((await screen.findByRole('status')).textContent).toContain('rh…er.de');
    expect(screen.getByText('rh…er.de')).toBeTruthy();
  });

  it('sends a register number together with its court', async () => {
    const { http, user } = await renderSettings();

    await user.click(screen.getByRole('combobox', { name: 'Kind' }));
    await user.click(await screen.findByRole('option', { name: 'Register number' }));
    await waitFor(() => expect(screen.queryByRole('listbox')).toBeNull());
    await user.type(await screen.findByLabelText('Register court'), 'Krefeld');
    await user.type(screen.getByLabelText('Value'), 'HRB 1234');
    await user.type(screen.getByLabelText('Reason'), 'Objection');
    await user.click(screen.getByRole('button', { name: /suppress/i }));

    const request = http.expectOne((r) => r.url === URL && r.method === 'POST');
    expect(request.request.body).toMatchObject({ kind: 'ORG_REGISTER', value: 'Krefeld|HRB 1234' });
  });

  it('does not send the form without a reason', async () => {
    const { http, user } = await renderSettings();

    await user.type(screen.getByLabelText('Value'), 'rheinlager.de');
    await user.click(screen.getByRole('button', { name: /suppress/i }));

    http.expectNone((r) => r.method === 'POST');
  });

  it('shows why the backend refused the entry', async () => {
    const { http, user } = await renderSettings();

    await user.type(screen.getByLabelText('Value'), 'rheinlager.de');
    await user.type(screen.getByLabelText('Reason'), 'Again');
    await user.click(screen.getByRole('button', { name: /suppress/i }));
    http
      .expectOne((r) => r.method === 'POST')
      .flush(
        { detail: 'This domain is already on the suppression list' },
        { status: 409, statusText: 'Conflict' },
      );

    expect((await screen.findByRole('alert')).textContent).toContain(
      'already on the suppression list',
    );
  });

  it('removes an entry only after a second click', async () => {
    const { http, user } = await renderSettings([entry]);

    await user.click(await screen.findByRole('button', { name: 'Remove in…@rheinlager.de' }));
    http.expectNone((r) => r.method === 'DELETE');
    await user.click(screen.getByRole('button', { name: 'Confirm removal' }));

    await vi.waitFor(() =>
      http.expectOne({ url: `${URL}/${entry.id}`, method: 'DELETE' }).flush(null, {
        status: 204,
        statusText: 'No Content',
      }),
    );

    expect(await screen.findByText('Nothing is suppressed yet.')).toBeTruthy();
  });
});
