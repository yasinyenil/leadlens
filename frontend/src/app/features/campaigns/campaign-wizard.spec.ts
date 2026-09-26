import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { fireEvent, render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { CampaignWizard } from './campaign-wizard';

const CAMPAIGN = '0199a000-0000-7000-8000-000000000001';
const REGIONS = [
  { code: 'DE-BY', name: 'Bayern' },
  { code: 'DE-NW', name: 'Nordrhein-Westfalen' },
];

describe('Campaign wizard', () => {
  const renderWizard = async () => {
    await render(CampaignWizard, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: '' },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/v1/campaigns/regions').flush(REGIONS);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    return { http, navigate, user: userEvent.setup() };
  };

  /**
   * Types a chip and presses Enter. Material's chip input matches the separator on keyCode, which user-event leaves
   * at 0 in jsdom, so the Enter is dispatched with the code a browser would send.
   */
  const addChip = async (
    user: ReturnType<typeof userEvent.setup>,
    placeholder: string,
    text: string,
  ) => {
    const input = screen.getByPlaceholderText(placeholder);
    await user.type(input, text);
    fireEvent.keyDown(input, { key: 'Enter', code: 'Enter', keyCode: 13 });
  };

  /** Only the open step is in the accessibility tree, so there is exactly one "Next" at a time. */
  const next = (user: ReturnType<typeof userEvent.setup>) =>
    user.click(screen.getByRole('button', { name: 'Next' }));

  const fillKeywords = async (user: ReturnType<typeof userEvent.setup>) => {
    await user.type(screen.getByLabelText(/^name/i), 'Warehouse NRW');
    await addChip(user, 'Lager, Logistik…', 'Lager');
    await addChip(user, 'building=warehouse', 'building=warehouse');
  };

  it('offers the Bundesländer from the backend', async () => {
    const { user } = await renderWizard();
    await fillKeywords(user);
    await next(user);

    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));

    expect(await screen.findByRole('option', { name: 'Nordrhein-Westfalen' })).toBeTruthy();
  });

  it('rejects an OSM tag that is not key=value', async () => {
    const { user } = await renderWizard();

    await addChip(user, 'building=warehouse', 'warehouse');

    expect((await screen.findByRole('alert')).textContent).toContain('key=value');
    expect(screen.queryByRole('row', { name: /warehouse/ })).toBeNull();
  });

  it('does not leave the first step without a search term', async () => {
    const { user } = await renderWizard();
    await user.type(screen.getByLabelText(/^name/i), 'Warehouse NRW');

    await next(user);

    expect(await screen.findByText(/add at least one search term/i)).toBeTruthy();
  });

  it('creates the campaign, saves its keywords as approved and returns to the list', async () => {
    const { http, navigate, user } = await renderWizard();
    await fillKeywords(user);
    await next(user);
    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));
    await user.click(await screen.findByRole('option', { name: 'Nordrhein-Westfalen' }));
    await next(user);
    await next(user);

    await next(user); // past the optional categories step
    await user.click(screen.getByRole('button', { name: /^create$/i }));

    const create = await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: '/api/v1/campaigns' }),
    );
    expect(create.request.body).toEqual({
      name: 'Warehouse NRW',
      description: undefined,
      sources: ['OSM'],
      regionType: 'ADMIN_AREA',
      regionCode: 'DE-NW',
    });
    create.flush({ id: CAMPAIGN, name: 'Warehouse NRW' });

    const keywords = await vi.waitFor(() =>
      http.expectOne({ method: 'PUT', url: `/api/v1/campaigns/${CAMPAIGN}/keywords` }),
    );
    expect(keywords.request.body).toEqual({
      keywords: [
        { term: 'Lager', kind: 'SEED', language: 'de', approved: true },
        { term: 'building=warehouse', kind: 'OSM_TAG', approved: true },
      ],
    });
    keywords.flush([]);

    await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith(['/campaigns']));
    http.verify();
  });

  it('saves the chosen schedule with the campaign', async () => {
    const { http, user } = await renderWizard();
    await fillKeywords(user);
    await next(user);
    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));
    await user.click(await screen.findByRole('option', { name: 'Nordrhein-Westfalen' }));
    await next(user);
    await next(user);
    await next(user);

    await user.click(screen.getByRole('combobox', { name: 'Schedule' }));
    await user.click(await screen.findByRole('option', { name: 'Every night at 02:00' }));
    await user.click(screen.getByRole('button', { name: /^create$/i }));

    const create = await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: '/api/v1/campaigns' }),
    );
    expect(create.request.body.scheduleCron).toBe('0 2 * * *');
  });

  it('takes a custom cron expression', async () => {
    const { http, user } = await renderWizard();
    await fillKeywords(user);
    await next(user);
    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));
    await user.click(await screen.findByRole('option', { name: 'Nordrhein-Westfalen' }));
    await next(user);
    await next(user);
    await next(user);

    await user.click(screen.getByRole('combobox', { name: 'Schedule' }));
    await user.click(await screen.findByRole('option', { name: 'Custom (cron)' }));
    await user.type(await screen.findByLabelText('Cron expression'), '0 5 * * 3');
    await user.click(screen.getByRole('button', { name: /^create$/i }));

    const create = await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: '/api/v1/campaigns' }),
    );
    expect(create.request.body.scheduleCron).toBe('0 5 * * 3');
  });

  it('sends a radius region with its centre', async () => {
    const { http, user } = await renderWizard();
    await fillKeywords(user);
    await next(user);
    await user.click(await screen.findByRole('radio', { name: 'Radius' }));
    await user.type(await screen.findByLabelText(/latitude/i), '51.33');
    await user.type(screen.getByLabelText(/longitude/i), '6.56');
    await next(user);
    await next(user);

    await next(user); // past the optional categories step
    await user.click(screen.getByRole('button', { name: /^create$/i }));

    const create = await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: '/api/v1/campaigns' }),
    );
    expect(create.request.body).toMatchObject({
      regionType: 'RADIUS',
      centerLatitude: 51.33,
      centerLongitude: 6.56,
      radiusKm: 25,
    });
  });

  it('says the campaign exists when saving the keywords fails', async () => {
    const { http, navigate, user } = await renderWizard();
    await fillKeywords(user);
    await next(user);
    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));
    await user.click(await screen.findByRole('option', { name: 'Bayern' }));
    await next(user);
    await next(user);

    await next(user); // past the optional categories step
    await user.click(screen.getByRole('button', { name: /^create$/i }));
    (await vi.waitFor(() => http.expectOne({ method: 'POST', url: '/api/v1/campaigns' }))).flush({
      id: CAMPAIGN,
    });
    (
      await vi.waitFor(() =>
        http.expectOne({ method: 'PUT', url: `/api/v1/campaigns/${CAMPAIGN}/keywords` }),
      )
    ).flush({ detail: 'An OSM_TAG must look like key=value' }, { status: 400, statusText: 'Bad' });

    expect((await screen.findByRole('alert')).textContent).toContain('was created');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('does not leave the sources step with OpenStreetMap ticked but no tag', async () => {
    const { user } = await renderWizard();
    await user.type(screen.getByLabelText(/^name/i), 'Warehouse NRW');
    await addChip(user, 'Lager, Logistik…', 'Lager');
    await next(user);
    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));
    await user.click(await screen.findByRole('option', { name: 'Nordrhein-Westfalen' }));
    await next(user);

    await next(user);

    expect((await screen.findByRole('alert')).textContent).toContain('searched by tag');
    expect(screen.queryByRole('button', { name: /^create$/i })).toBeNull();
  });

  it('searches Jobsuche by the search terms alone, without an OSM tag', async () => {
    const { http, user } = await renderWizard();
    await user.type(screen.getByLabelText(/^name/i), 'Warehouse NRW');
    await addChip(user, 'Lager, Logistik…', 'Lager');
    await next(user);
    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));
    await user.click(await screen.findByRole('option', { name: 'Nordrhein-Westfalen' }));
    await next(user);
    await user.click(screen.getByRole('checkbox', { name: 'OpenStreetMap' }));
    await user.click(screen.getByRole('checkbox', { name: /jobsuche/i }));
    await next(user);

    await next(user); // past the optional categories step
    await user.click(screen.getByRole('button', { name: /^create$/i }));

    const create = await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: '/api/v1/campaigns' }),
    );
    expect(create.request.body.sources).toEqual(['JOBSUCHE']);
  });

  it('searches Wikidata and Places by the search terms alone, together with Jobsuche', async () => {
    const { http, user } = await renderWizard();
    await user.type(screen.getByLabelText(/^name/i), 'Warehouse NRW');
    await addChip(user, 'Lager, Logistik…', 'Logistik');
    await next(user);
    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));
    await user.click(await screen.findByRole('option', { name: 'Nordrhein-Westfalen' }));
    await next(user);
    await user.click(screen.getByRole('checkbox', { name: 'OpenStreetMap' }));
    await user.click(screen.getByRole('checkbox', { name: /jobsuche/i }));
    await user.click(screen.getByRole('checkbox', { name: /wikidata/i }));
    await user.click(screen.getByRole('checkbox', { name: /google places/i }));
    await next(user);

    await next(user); // past the optional categories step
    await user.click(screen.getByRole('button', { name: /^create$/i }));

    const create = await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: '/api/v1/campaigns' }),
    );
    expect(create.request.body.sources).toEqual(['JOBSUCHE', 'WIKIDATA', 'PLACES']);
  });

  it('offers Jobsuche for a radius too, searched around the centre', async () => {
    const { user } = await renderWizard();
    await fillKeywords(user);
    await next(user);
    await user.click(await screen.findByRole('radio', { name: 'Radius' }));
    await user.type(await screen.findByLabelText(/latitude/i), '51.33');
    await user.type(screen.getByLabelText(/longitude/i), '6.56');
    await next(user);

    const jobsuche = screen.getByRole('checkbox', { name: /jobsuche/i }) as HTMLInputElement;

    expect(jobsuche.disabled).toBe(false);
    expect(screen.getByText(/searched around the place at the centre/)).toBeTruthy();
  });

  it('saves ticked suggestions as approved and the others as not approved', async () => {
    const { http, user } = await renderWizard();
    await user.type(screen.getByLabelText(/^name/i), 'Warehouse NRW');
    await addChip(user, 'Lager, Logistik…', 'Lager');

    await user.click(screen.getByRole('button', { name: /suggest more/i }));
    const expand = await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: '/api/v1/campaigns/keywords:expand' }),
    );
    expect(expand.request.body).toEqual({ seeds: ['Lager'] });
    expand.flush({
      synonyms: ['Lagerhalle', 'Kontraktlogistik'],
      osmTags: [{ tag: 'building=warehouse', description: 'Lagerhalle / Warehouse' }],
      negatives: ['Lagerfeuer'],
    });
    await user.click(await screen.findByRole('option', { name: 'Lagerhalle' }));
    await user.click(screen.getByRole('option', { name: /building=warehouse/ }));

    // a ticked suggestion is enough to satisfy the OSM tag rule
    await next(user);
    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));
    await user.click(await screen.findByRole('option', { name: 'Nordrhein-Westfalen' }));
    await next(user);
    await next(user);
    await next(user); // past the optional categories step
    await user.click(screen.getByRole('button', { name: /^create$/i }));

    (await vi.waitFor(() => http.expectOne({ method: 'POST', url: '/api/v1/campaigns' }))).flush({
      id: CAMPAIGN,
    });
    const keywords = await vi.waitFor(() =>
      http.expectOne({ method: 'PUT', url: `/api/v1/campaigns/${CAMPAIGN}/keywords` }),
    );
    expect(keywords.request.body.keywords).toEqual([
      { term: 'Lager', kind: 'SEED', language: 'de', approved: true },
      { term: 'Lagerhalle', kind: 'EXPANDED', language: 'de', approved: true },
      { term: 'Kontraktlogistik', kind: 'EXPANDED', language: 'de', approved: false },
      { term: 'building=warehouse', kind: 'OSM_TAG', approved: true },
      { term: 'Lagerfeuer', kind: 'NEGATIVE', language: 'de', approved: false },
    ]);
  });

  it('goes on without suggestions when the model is not reachable', async () => {
    const { http, user } = await renderWizard();
    await addChip(user, 'Lager, Logistik…', 'Lager');

    await user.click(screen.getByRole('button', { name: /suggest more/i }));
    (
      await vi.waitFor(() =>
        http.expectOne({ method: 'POST', url: '/api/v1/campaigns/keywords:expand' }),
      )
    ).flush({ detail: 'down' }, { status: 503, statusText: 'Service Unavailable' });

    expect((await screen.findByRole('status')).textContent).toContain('not reachable');
  });

  it('saves suggested and edited categories after the campaign', async () => {
    const { http, user } = await renderWizard();
    await fillKeywords(user);
    await next(user);
    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));
    await user.click(await screen.findByRole('option', { name: 'Nordrhein-Westfalen' }));
    await next(user);
    await next(user);

    await user.click(screen.getByRole('button', { name: /suggest categories/i }));
    const propose = await vi.waitFor(() =>
      http.expectOne({ method: 'POST', url: '/api/v1/campaigns/taxonomy:propose' }),
    );
    expect(propose.request.body).toEqual({
      name: 'Warehouse NRW',
      description: undefined,
      seeds: ['Lager'],
    });
    propose.flush([
      { code: 'CONTRACT_LOGISTICS', label: 'Kontraktlogistik', description: 'Lagert für Kunden.' },
      { code: 'COLD_STORAGE', label: 'Kühllager', description: 'Temperaturgeführt.' },
    ]);
    const second = await screen.findByLabelText('Category 2');
    await user.clear(second);
    await user.type(second, 'Kühl- und Tiefkühllager');
    await user.click(screen.getByRole('button', { name: /add category/i }));
    await user.type(screen.getByLabelText('Category 3'), 'Spedition');
    await user.type(screen.getAllByLabelText('What belongs here')[2], 'Organisiert Transporte.');
    await next(user);

    await user.click(screen.getByRole('button', { name: /^create$/i }));
    (await vi.waitFor(() => http.expectOne({ method: 'POST', url: '/api/v1/campaigns' }))).flush({
      id: CAMPAIGN,
    });
    (
      await vi.waitFor(() =>
        http.expectOne({ method: 'PUT', url: `/api/v1/campaigns/${CAMPAIGN}/keywords` }),
      )
    ).flush([]);

    const taxonomy = await vi.waitFor(() =>
      http.expectOne({ method: 'PUT', url: `/api/v1/campaigns/${CAMPAIGN}/taxonomy` }),
    );
    expect(taxonomy.request.body).toEqual({
      categories: [
        {
          code: 'CONTRACT_LOGISTICS',
          label: 'Kontraktlogistik',
          description: 'Lagert für Kunden.',
        },
        {
          code: 'COLD_STORAGE',
          label: 'Kühl- und Tiefkühllager',
          description: 'Temperaturgeführt.',
        },
        { code: 'Spedition', label: 'Spedition', description: 'Organisiert Transporte.' },
      ],
    });
  });

  it('does not save a taxonomy when no category was added', async () => {
    const { http, navigate, user } = await renderWizard();
    await fillKeywords(user);
    await next(user);
    await user.click(await screen.findByRole('combobox', { name: /bundesland/i }));
    await user.click(await screen.findByRole('option', { name: 'Nordrhein-Westfalen' }));
    await next(user);
    await next(user);
    await next(user);

    await user.click(screen.getByRole('button', { name: /^create$/i }));
    (await vi.waitFor(() => http.expectOne({ method: 'POST', url: '/api/v1/campaigns' }))).flush({
      id: CAMPAIGN,
    });
    (
      await vi.waitFor(() =>
        http.expectOne({ method: 'PUT', url: `/api/v1/campaigns/${CAMPAIGN}/keywords` }),
      )
    ).flush([]);

    await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith(['/campaigns']));
    http.expectNone({ method: 'PUT', url: `/api/v1/campaigns/${CAMPAIGN}/taxonomy` });
  });
});
