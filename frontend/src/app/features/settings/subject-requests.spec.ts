import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { SubjectRequests } from './subject-requests';

const URL_ = '/api/v1/compliance/subject-requests';
const RHEINLAGER = '0199a000-0000-7000-8000-000000000001';

const found = {
  type: 'EXPORT',
  processedAt: '2026-09-26T19:00:00Z',
  holdings: {
    leadActivity: [{ body: 'Spoke to Max Muster' }],
    rawDocument: [{ url: 'https://rheinlager.de/impressum' }],
    person: [
      {
        kind: 'person',
        organizationId: RHEINLAGER,
        organizationName: 'Rheinlager Krefeld GmbH',
        fullName: 'Max Muster',
        role: 'Geschäftsführer',
      },
    ],
  },
};

const nothing = {
  type: 'EXPORT',
  processedAt: '2026-09-26T19:01:00Z',
  holdings: { leadActivity: [], rawDocument: [], person: [] },
};

describe('Subject requests', () => {
  const setup = async () => {
    await render(SubjectRequests, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    return { http: TestBed.inject(HttpTestingController), user: userEvent.setup() };
  };

  const find = async (
    user: ReturnType<typeof userEvent.setup>,
    name = 'Max Muster',
    email = '',
  ) => {
    await user.type(screen.getByLabelText('Full name'), name);
    if (email) {
      await user.type(screen.getByLabelText(/email address/i), email);
    }
    await user.click(screen.getByRole('button', { name: /find data/i }));
  };

  it('shows what is stored about the person', async () => {
    const { http, user } = await setup();
    await find(user);

    const request = http.expectOne(URL_);
    expect(request.request.body).toEqual({ type: 'EXPORT', name: 'Max Muster' });
    request.flush(found);

    expect(await screen.findByText(/1 person, 0 company contacts, 1 note/)).toBeTruthy();
    expect(screen.getByText('Max Muster')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Delete at Rheinlager Krefeld GmbH' })).toBeTruthy();
  });

  it('says when nothing is stored', async () => {
    const { http, user } = await setup();
    await find(user);
    http.expectOne(URL_).flush(nothing);

    expect(await screen.findByText('Nothing is stored about this person.')).toBeTruthy();
  });

  it('downloads the answer as JSON', async () => {
    const createObjectURL = vi.fn(() => 'blob:subject');
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL, revokeObjectURL: vi.fn() }));
    const { http, user } = await setup();
    await find(user);
    http.expectOne(URL_).flush(found);

    await user.click(await screen.findByRole('button', { name: /download json/i }));

    expect(createObjectURL).toHaveBeenCalled();
    vi.unstubAllGlobals();
  });

  it('deletes at one company after a second click and looks again', async () => {
    const { http, user } = await setup();
    await find(user, 'Max Muster', 'max.muster@rheinlager.de');
    http.expectOne(URL_).flush(found);

    await user.click(
      await screen.findByRole('button', { name: 'Delete at Rheinlager Krefeld GmbH' }),
    );
    http.expectNone(URL_);
    await user.click(screen.getByRole('button', { name: 'Confirm: delete and suppress' }));

    const deletion = http.expectOne(URL_);
    expect(deletion.request.body).toEqual({
      type: 'DELETE',
      name: 'Max Muster',
      email: 'max.muster@rheinlager.de',
      organizationId: RHEINLAGER,
    });
    deletion.flush({
      type: 'DELETE',
      deleted: { leadActivity: 1, rawDocument: 1, person: 3 },
      suppressed: ['M. M.', 'ma…@rheinlager.de'],
    });
    await vi.waitFor(() => http.expectOne(URL_).flush(nothing));

    expect((await screen.findByRole('status')).textContent).toContain('5 records deleted');
    expect(screen.getByRole('status').textContent).toContain('M. M.');
    expect(await screen.findByText('Nothing is stored about this person.')).toBeTruthy();
  });

  it('offers deleting by email when an address was given', async () => {
    const { http, user } = await setup();
    await find(user, 'Max Muster', 'max.muster@rheinlager.de');
    http.expectOne(URL_).flush(found);

    await user.click(
      await screen.findByRole('button', {
        name: 'Delete everything linked to max.muster@rheinlager.de',
      }),
    );
    await user.click(screen.getByRole('button', { name: 'Confirm: delete and suppress' }));

    expect(http.expectOne(URL_).request.body).toEqual({
      type: 'DELETE',
      name: 'Max Muster',
      email: 'max.muster@rheinlager.de',
    });
  });

  it('shows why the backend refused the request', async () => {
    const { http, user } = await setup();
    await find(user);
    http
      .expectOne(URL_)
      .flush({ detail: "Give the person's full name" }, { status: 400, statusText: 'Bad Request' });

    expect((await screen.findByRole('alert')).textContent).toContain('full name');
  });
});
