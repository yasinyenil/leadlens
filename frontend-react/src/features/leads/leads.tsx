import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { BadgeCheckIcon, DownloadIcon, MapIcon, TableIcon } from 'lucide-react';
import { type FormEvent, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { api, call } from '@/api/client';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Checkbox } from '@/components/ui/checkbox';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { ToggleGroup, ToggleGroupItem } from '@/components/ui/toggle-group';
import { plural, t } from '@/i18n';
import { saveFile } from '@/shared/save-file';
import { ErrorText, LoadingBar, Notice, PageTitle, Tip } from '@/shared/ui/feedback';
import { Field, SelectField } from '@/shared/ui/field';
import { LeadMap } from '@/shared/ui/map/lead-map';
import { Pager } from '@/shared/ui/pager';
import { ScoreBadge } from '@/shared/ui/score-badge';
import { LEAD_STATUSES, StatusChip, statusLabel } from '@/shared/ui/status-chip';
import { useCampaigns } from '@/shared/use-campaigns';
import {
  type DateMode,
  type LeadFilters,
  NO_FILTERS,
  dateRange,
  hasFilters,
  toQuery,
} from './filters';

/** What the filter form holds while it is being typed into; nothing is asked for until Apply. */
interface Draft {
  campaignId: string;
  q: string;
  city: string;
  status: string;
  category: string;
  minScore: string;
  hasSignal: boolean;
  dateMode: DateMode;
  seenFrom: string;
  seenTo: string;
}

const EMPTY_DRAFT: Omit<Draft, 'campaignId'> = {
  q: '',
  city: '',
  status: '',
  category: '',
  minScore: '',
  hasSignal: false,
  dateMode: '',
  seenFrom: '',
  seenTo: '',
};

/**
 * The leads table of docs/11: name, category, city, score, status, with a filter panel above it and a map view.
 *
 * The score badge explains itself on hover (S2-06); a lead that was never scored shows a dash rather than a 0.
 * The state lives in this component, so leaving the page throws it away rather than showing the previous
 * campaign's leads for a moment on the way back.
 */
export default function Leads() {
  const navigate = useNavigate();
  const campaigns = useCampaigns();

  const [draft, setDraft] = useState<Draft>({ campaignId: '', ...EMPTY_DRAFT });
  const [chosenCampaign, setChosenCampaign] = useState<string | null>(null);
  const [filters, setFilters] = useState<LeadFilters>(NO_FILTERS);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(50);
  /** Counts the presses of Apply, so pressing it again with nothing changed still asks the backend again. */
  const [revision, setRevision] = useState(0);
  /** Table or map, as docs/11 describes it. The table stays the default: it is the one that can be read. */
  const [view, setView] = useState<'table' | 'map'>('table');
  const [exporting, setExporting] = useState(false);
  const [exportNotice, setExportNotice] = useState<string | null>(null);
  const [exportError, setExportError] = useState<string | null>(null);

  const change = (patch: Partial<Draft>) => setDraft((current) => ({ ...current, ...patch }));

  // Until one is chosen, the campaign most likely to be worth looking at: the newest, because the list comes
  // newest last (docs/10). The first one is usually an abandoned experiment with no leads, which looked like a
  // broken page (S3-17).
  const campaignId = chosenCampaign ?? campaigns.data?.at(-1)?.id ?? null;
  const draftCampaign = draft.campaignId || campaignId || '';

  // A category only means something inside its campaign, so the filter's options come with the campaign.
  const categories = useQuery({
    queryKey: ['taxonomy', campaignId],
    enabled: campaignId !== null,
    queryFn: () =>
      call(api.GET('/api/v1/campaigns/{id}/taxonomy', { params: { path: { id: campaignId! } } })),
  });

  const leads = useQuery({
    queryKey: ['leads', campaignId, filters, page, pageSize, revision],
    enabled: campaignId !== null,
    placeholderData: keepPreviousData,
    queryFn: () =>
      call(
        api.GET('/api/v1/campaigns/{campaignId}/leads', {
          params: {
            path: { campaignId: campaignId! },
            query: { ...toQuery(filters), page, limit: pageSize },
          },
        }),
      ),
  });

  // Separate from the list because a map has no pages: it needs every point at once.
  const map = useQuery({
    queryKey: ['lead-map', campaignId, filters, revision],
    enabled: campaignId !== null && view === 'map',
    placeholderData: keepPreviousData,
    queryFn: () =>
      call(
        api.GET('/api/v1/campaigns/{campaignId}/map', {
          params: { path: { campaignId: campaignId! }, query: toQuery(filters) },
        }),
      ),
  });

  const items = leads.data?.items ?? [];
  const total = leads.data?.total ?? 0;
  const loading = campaigns.isPending || leads.isFetching;
  const features = map.data?.features ?? [];

  /** A range that ends before it begins finds nothing, and the backend refuses it — so say so before asking. */
  const dateError =
    draft.dateMode === 'range' && draft.seenFrom && draft.seenTo && draft.seenFrom > draft.seenTo
      ? t('The first day is after the last day.')
      : null;

  const error = campaigns.isError
    ? t('The campaigns could not be loaded.')
    : leads.isError
      ? t('The leads could not be loaded.')
      : map.isError
        ? t('The map could not be loaded.')
        : null;

  const apply = (event: FormEvent) => {
    event.preventDefault();
    if (dateError !== null) {
      return;
    }
    const minScore = draft.minScore === '' ? null : Number(draft.minScore);
    const switched = draftCampaign !== '' && draftCampaign !== campaignId;
    setFilters({
      q: draft.q.trim(),
      city: draft.city.trim(),
      status: draft.status,
      // a category belongs to one campaign, so switching campaigns drops it
      category: switched ? '' : draft.category,
      minScore: minScore === null || Number.isNaN(minScore) ? null : minScore,
      hasSignal: draft.hasSignal,
      ...dateRange(draft.dateMode, draft.seenFrom, draft.seenTo),
    });
    if (switched) {
      setChosenCampaign(draftCampaign);
      change({ category: '' });
    }
    setPage(1);
    setRevision((current) => current + 1);
  };

  const reset = () => {
    setDraft((current) => ({ campaignId: current.campaignId, ...EMPTY_DRAFT }));
    setFilters(NO_FILTERS);
    setPage(1);
  };

  /** The CSV of docs/10 with the filters as applied (S3-02); every exported lead notes it in its history. */
  const exportCsv = async () => {
    if (campaignId === null) {
      return;
    }
    setExporting(true);
    setExportNotice(null);
    setExportError(null);
    try {
      const { data, response } = await api.GET('/api/v1/campaigns/{campaignId}/leads.csv', {
        params: { path: { campaignId }, query: toQuery(filters) },
        parseAs: 'blob',
      });
      if (!response.ok || !data) {
        throw new Error(`HTTP ${response.status}`);
      }
      const disposition = response.headers.get('Content-Disposition') ?? '';
      saveFile(data, /filename="?([^";]+)"?/.exec(disposition)?.[1] ?? 'leads.csv');
      const rows = Number(response.headers.get('X-LeadLens-Rows') ?? 0);
      const suppressed = Number(response.headers.get('X-LeadLens-Suppressed') ?? 0);
      const exported = plural(rows, '1 lead exported.', '{count} leads exported.');
      const left =
        suppressed === 0
          ? ''
          : plural(
              suppressed,
              ' 1 company was left out because of the suppression list.',
              ' {count} companies were left out because of the suppression list.',
            );
      setExportNotice(exported + left);
    } catch {
      setExportError(
        t('The export failed. With more than 20,000 leads, narrow the filters first.'),
      );
    } finally {
      setExporting(false);
    }
  };

  const pager = (
    <Pager
      label={t('Leads')}
      count={items.length}
      page={leads.data?.page ?? page}
      pageSize={pageSize}
      total={total}
      busy={leads.isFetching}
      onPageChange={setPage}
      onPageSizeChange={(size) => {
        // Back to the first page: page 7 of 50-row pages is somewhere else entirely once pages hold 200 rows.
        setPageSize(size);
        setPage(1);
      }}
    />
  );

  return (
    <>
      <PageTitle>{t('Leads')}</PageTitle>

      <Card>
        <CardContent>
          {/* A grid, not fixed widths: the columns share the row evenly and wrap as the window narrows. */}
          <form
            className="grid grid-cols-[repeat(auto-fill,minmax(11rem,1fr))] items-start gap-x-4 gap-y-3"
            onSubmit={apply}
          >
            <SelectField
              className="col-span-2"
              label={t('Campaign')}
              value={draftCampaign}
              onChange={(value) => change({ campaignId: value })}
              options={(campaigns.data ?? []).map((c) => ({ value: c.id!, label: c.name ?? '' }))}
            />
            <Field label={t('Search')} className="col-span-2">
              {(id) => (
                <Input
                  id={id}
                  value={draft.q}
                  placeholder={t('Name, description or what they do')}
                  onChange={(event) => change({ q: event.target.value })}
                />
              )}
            </Field>
            <Field label={t('City')}>
              {(id) => (
                <Input
                  id={id}
                  value={draft.city}
                  onChange={(event) => change({ city: event.target.value })}
                />
              )}
            </Field>
            <SelectField
              label={t('Status')}
              value={draft.status}
              onChange={(value) => change({ status: value })}
              options={[
                { value: '', label: t('Any') },
                ...LEAD_STATUSES.map((status) => ({ value: status, label: statusLabel(status) })),
              ]}
            />
            <SelectField
              label={t('Category')}
              value={draft.category}
              onChange={(value) => change({ category: value })}
              options={[
                { value: '', label: t('Any') },
                ...(categories.data ?? []).map((c) => ({ value: c.code, label: c.label })),
              ]}
              hint={
                categories.data?.length === 0 ? t('This campaign has no categories.') : undefined
              }
            />
            <Field label={t('Minimum score')} hint={t('0–100')}>
              {(id) => (
                <Input
                  id={id}
                  type="number"
                  min={0}
                  max={100}
                  step={5}
                  value={draft.minScore}
                  onChange={(event) => change({ minScore: event.target.value })}
                />
              )}
            </Field>
            <SelectField
              label={t('First seen')}
              value={draft.dateMode}
              onChange={(value) => change({ dateMode: value as DateMode })}
              options={[
                { value: '', label: t('Any time') },
                { value: 'on', label: t('On one day') },
                { value: 'range', label: t('Between two days') },
              ]}
            />
            {draft.dateMode === 'on' && (
              <Field label={t('Day')}>
                {(id) => (
                  <Input
                    id={id}
                    type="date"
                    value={draft.seenFrom}
                    onChange={(event) => change({ seenFrom: event.target.value })}
                  />
                )}
              </Field>
            )}
            {draft.dateMode === 'range' && (
              <>
                <Field label={t('From')} hint={t('Leave empty for "any day up to"')}>
                  {(id) => (
                    <Input
                      id={id}
                      type="date"
                      value={draft.seenFrom}
                      onChange={(event) => change({ seenFrom: event.target.value })}
                    />
                  )}
                </Field>
                <Field label={t('To')} hint={t('Leave empty for "any day from"')} error={dateError}>
                  {(id) => (
                    <Input
                      id={id}
                      type="date"
                      value={draft.seenTo}
                      onChange={(event) => change({ seenTo: event.target.value })}
                    />
                  )}
                </Field>
              </>
            )}
            <Label className="mt-6 font-normal whitespace-nowrap">
              <Checkbox
                checked={draft.hasSignal}
                onCheckedChange={(checked) => change({ hasSignal: checked === true })}
              />
              {t('Only with a signal')}
            </Label>
            <div className="col-span-full flex gap-2">
              <Button type="submit" disabled={dateError !== null}>
                {t('Apply')}
              </Button>
              <Button type="button" variant="ghost" disabled={!hasFilters(filters)} onClick={reset}>
                {t('Reset')}
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>

      <div className="flex items-center justify-end gap-4">
        <ToggleGroup
          type="single"
          variant="outline"
          value={view}
          onValueChange={(value) => value && setView(value as 'table' | 'map')}
          aria-label={t('Table or map')}
        >
          <ToggleGroupItem value="table">
            <TableIcon />
            {t('Table')}
          </ToggleGroupItem>
          <ToggleGroupItem value="map">
            <MapIcon />
            {t('Map')}
          </ToggleGroupItem>
        </ToggleGroup>
        <Button variant="secondary" disabled={exporting} onClick={() => void exportCsv()}>
          <DownloadIcon />
          {t('Export CSV')}
        </Button>
      </div>

      {loading && <LoadingBar label={t('Loading leads')} />}
      <ErrorText>{error}</ErrorText>
      <ErrorText>{exportError}</ErrorText>
      <Notice>{exportNotice}</Notice>

      {view === 'map' ? (
        <>
          {features.length === 0 ? (
            <p className="text-sm text-muted-foreground">
              {t(
                'No company of this campaign has a known location yet. Coordinates come from OpenStreetMap, from a job posting or from looking up the address, which happens in the background.',
              )}
            </p>
          ) : (
            <div className="flex flex-wrap items-center justify-between gap-4">
              <p role="status" className="text-sm text-muted-foreground">
                {t('{count} locations. Click a marker for the company.', {
                  count: features.length,
                })}
              </p>
              <ul
                aria-label={t('What the colours mean')}
                className="flex items-center gap-3 text-xs text-muted-foreground"
              >
                {[
                  ['lead-marker--high', t('70+')],
                  ['lead-marker--mid', t('40–69')],
                  ['lead-marker--low', t('1–39')],
                  ['', t('not scored')],
                ].map(([band, label]) => (
                  <li key={label} className="flex items-center gap-1">
                    <span className={`lead-marker ${band}`} />
                    {label}
                  </li>
                ))}
              </ul>
            </div>
          )}
          {map.data?.truncated && (
            <p className="text-sm">
              {t('Only the first 5,000 locations are drawn. Narrow the filters to see the rest.')}
            </p>
          )}
          <LeadMap
            features={features}
            onOrganizationSelected={(id) => void navigate(`/organizations/${id}`)}
          />
        </>
      ) : !loading && items.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          {t(
            'No leads yet. A campaign produces leads once it has run and the sources have been read.',
          )}
        </p>
      ) : items.length > 0 ? (
        <>
          {pager}
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>{t('Company')}</TableHead>
                <TableHead>{t('Category')}</TableHead>
                <TableHead>{t('City')}</TableHead>
                <TableHead>{t('Score')}</TableHead>
                <TableHead>{t('Status')}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {items.map((lead) => (
                <TableRow key={lead.id}>
                  <TableCell>
                    <Link
                      to={`/organizations/${lead.organizationId}`}
                      className="font-medium underline-offset-4 hover:underline"
                    >
                      {lead.name}
                    </Link>
                    {lead.hasRegisterEntry && (
                      <Tip text={t('Commercial register entry known')}>
                        <span
                          role="img"
                          aria-label={t('Register entry known')}
                          className="ml-1 inline-block align-middle opacity-60"
                        >
                          <BadgeCheckIcon className="size-4" aria-hidden="true" />
                        </span>
                      </Tip>
                    )}
                  </TableCell>
                  <TableCell>{lead.category ?? '—'}</TableCell>
                  <TableCell>{lead.city ?? '—'}</TableCell>
                  <TableCell>
                    <ScoreBadge score={lead.score ?? 0} breakdown={lead.scoreBreakdown} />
                  </TableCell>
                  <TableCell>
                    <StatusChip status={lead.status} />
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
          {pager}
        </>
      ) : null}
    </>
  );
}
