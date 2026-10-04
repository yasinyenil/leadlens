import { describe, expect, it } from 'vitest';
import { margins, niceMax } from './dashboard/daily-chart';
import { isBusy, jobLabel, sourcesOf } from './dashboard/dashboard';
import { NO_FILTERS, dateRange, hasFilters, toQuery } from './leads/filters';
import { changes } from './organization/organization-edit-dialog';
import { comparison } from './review/review';
import { countHoldings } from './settings/subject-requests';
import { duration } from './campaigns/run-history-dialog';

/** The small decisions the pages make without the backend, one describe per page. */
describe('lead filters', () => {
  it('dateRange_onOneDay_asksForTheSameDayAtBothEnds', () => {
    expect(dateRange('on', '2026-09-26', '')).toEqual({
      seenFrom: '2026-09-26',
      seenTo: '2026-09-26',
    });
  });

  it('dateRange_range_keepsAnOpenEnd', () => {
    expect(dateRange('range', '', '2026-09-30')).toEqual({ seenFrom: '', seenTo: '2026-09-30' });
    expect(dateRange('', '2026-09-01', '2026-09-30')).toEqual({ seenFrom: '', seenTo: '' });
  });

  it('toQuery_unsetFilters_areNotSent', () => {
    expect(toQuery(NO_FILTERS)).toEqual({});
    expect(
      JSON.parse(JSON.stringify(toQuery({ ...NO_FILTERS, minScore: 0, city: 'Köln' }))),
    ).toEqual({ minScore: 0, city: 'Köln' });
  });

  it('hasFilters_minimumScoreOfZero_counts', () => {
    expect(hasFilters(NO_FILTERS)).toBe(false);
    expect(hasFilters({ ...NO_FILTERS, minScore: 0 })).toBe(true);
    expect(hasFilters({ ...NO_FILTERS, hasSignal: true })).toBe(true);
  });
});

describe('dashboard', () => {
  it('niceMax_roundsUpToACleanAxisTop', () => {
    expect(niceMax(0)).toBe(1);
    expect(niceMax(3)).toBe(5);
    expect(niceMax(17)).toBe(20);
    expect(niceMax(50)).toBe(50);
    expect(niceMax(730)).toBe(1000);
  });

  it('margins_fourDigitNumbers_getRoomOnBothSides', () => {
    // two digits fit the default margins
    expect(margins(50, 12)).toEqual({ left: 44, right: 40 });
    // "5000" on the axis and "1893" at the end of the line did not
    expect(margins(5000, 1893)).toEqual({ left: 56, right: 60 });
    // the middle tick can be the longest label: 0.5 under a top of 1
    expect(margins(1, 0).left).toBe(46);
  });

  it('isBusy_queuedRecordsOrWaitingJobs_isBusy', () => {
    expect(
      isBusy({ running: [], queuedRecords: 0, jobs: [{ kind: 'EMBEDDING', enqueued: 0 }] }),
    ).toBe(false);
    expect(isBusy({ queuedRecords: 3 })).toBe(true);
    expect(isBusy({ jobs: [{ kind: 'GEOCODING', scheduled: 2 }] })).toBe(true);
    expect(isBusy({ running: [{ kind: 'WEBSITE_CRAWL' }] })).toBe(true);
  });

  it('sourcesOf_everyPostingAlreadyKnown_saysNewOfFetched', () => {
    expect(
      sourcesOf({
        outcomes: [
          { source: 'JOBSUCHE', stored: 0, fetched: 773 },
          { source: 'OSM', stored: 12, fetched: 40 },
        ],
      }),
    ).toBe('JOBSUCHE 0 new of 773 fetched · OSM 12 new of 40 fetched');
  });

  it('jobLabel_unknownKind_isShownByItsKey', () => {
    expect(jobLabel('GEOCODING')).toBe('Looking up coordinates');
    expect(jobLabel('SOMETHING_NEW')).toBe('SOMETHING_NEW');
  });
});

describe('run history', () => {
  it('duration_shortRunsInSeconds_longerOnesInMinutes', () => {
    const startedAt = '2026-09-26T10:00:00Z';
    expect(duration({ startedAt, finishedAt: '2026-09-26T10:00:35Z' })).toBe('35 s');
    expect(duration({ startedAt, finishedAt: '2026-09-26T10:04:10Z' })).toBe('4 min');
    expect(duration({ startedAt, status: 'RUNNING' })).toBe('running');
  });
});

describe('organization corrections', () => {
  const before = {
    id: '1',
    name: 'Rheinlager GmbH',
    domain: 'rheinlager.de',
    staffingAgency: false,
  };
  const form = {
    name: 'Rheinlager GmbH',
    legalForm: '',
    domain: 'rheinlager.de',
    registerCourt: '',
    registerNumber: '',
    vatId: '',
    employeeRange: '',
    description: '',
    staffingAgency: false,
  };

  it('changes_nothingEdited_sendsNothing', () => {
    expect(changes(before, form)).toEqual({});
  });

  it('changes_clearedField_isSentEmptySoTheValueIsRemoved', () => {
    expect(
      changes(before, { ...form, domain: '', legalForm: ' GmbH ', staffingAgency: true }),
    ).toEqual({ domain: '', legalForm: 'GmbH', staffingAgency: true });
  });
});

describe('duplicate comparison', () => {
  it('comparison_marksAgreementAndDropsFieldsNeitherSideKnows', () => {
    const rows = comparison({
      left: { name: 'Rheinlager GmbH', domain: 'rheinlager.de', phones: ['02151 1'] },
      right: { name: 'Rheinlager Logistik GmbH', domain: 'RHEINLAGER.de' },
    });

    expect(rows).toEqual([
      { field: 'Name', left: 'Rheinlager GmbH', right: 'Rheinlager Logistik GmbH', same: false },
      { field: 'Website', left: 'rheinlager.de', right: 'RHEINLAGER.de', same: true },
      { field: 'Phone', left: '02151 1', right: '—', same: false },
    ]);
  });
});

describe('subject requests', () => {
  it('countHoldings_splitsPersonsFromContacts', () => {
    const counts = countHoldings({
      holdings: {
        person: [
          {
            kind: 'person',
            organizationId: 'o1',
            organizationName: 'Rheinlager',
            fullName: 'Max Muster',
          },
          { kind: 'contact', value: 'max@rheinlager.de' },
        ],
        leadActivity: [{ id: 'a1' }, { id: 'a2' }],
      },
    });

    expect(counts.persons).toHaveLength(1);
    expect(counts.contacts).toBe(1);
    expect(counts.notes).toBe(2);
    expect(counts.pages).toBe(0);
  });
});
