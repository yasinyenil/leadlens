import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { RefreshCwIcon } from 'lucide-react';
import { type ReactNode, useState } from 'react';
import { Link } from 'react-router';
import { type Schemas, api, call } from '@/api/client';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { plural, t } from '@/i18n';
import { dateTime, shortDateTime, time } from '@/shared/format';
import { ErrorText, LoadingBar, PageTitle, WithLink } from '@/shared/ui/feedback';
import { SelectField } from '@/shared/ui/field';
import { StatusChip, statusLabel } from '@/shared/ui/status-chip';
import { useCampaigns } from '@/shared/use-campaigns';
import { DailyChart } from './daily-chart';

type CampaignRun = Schemas['CampaignRun'];
type WorkStatus = Schemas['WorkStatus'];

/** How many runs the "last runs" table shows; the full history is one click away on the campaigns page. */
const RUNS = 5;

/** How often the "at work" panel asks what the background workers are doing. */
const WORK_REFRESH_MS = 5000;

/** What each job kind is called in the UI; an unknown kind is shown by its key rather than hidden. */
export function jobLabel(kind: string | undefined): string {
  switch (kind) {
    case 'WEBSITE_CRAWL':
      return t('Crawling company websites');
    case 'LEGAL_NOTICE_READING':
      return t('Reading legal notices with the local model');
    case 'EMBEDDING':
      return t('Computing similarity vectors');
    case 'GEOCODING':
      return t('Looking up coordinates');
    case 'RESCORING':
      return t('Rescoring leads');
    case 'RETENTION':
      return t('Deleting what is past its retention');
    case 'SCHEDULED_CAMPAIGN_RUN':
      return t('Scheduled campaign run');
    default:
      return kind ?? '—';
  }
}

export function isBusy(work: WorkStatus): boolean {
  return (
    (work.running ?? []).length > 0 ||
    (work.queuedRecords ?? 0) > 0 ||
    (work.jobs ?? []).some((job) => (job.enqueued ?? 0) + (job.scheduled ?? 0) > 0)
  );
}

/**
 * "JOBSUCHE 0 new of 773 fetched" rather than "JOBSUCHE 0/773" (S3-19). The short form read like a failed source,
 * while it says the opposite: every one of the 773 job postings was already known, so there was nothing to store.
 */
export function sourcesOf(run: CampaignRun): string {
  return (run.outcomes ?? [])
    .map(
      (o) =>
        `${o.source} ${t('{stored} new of {fetched} fetched', {
          stored: o.stored ?? 0,
          fetched: o.fetched ?? 0,
        })}`,
    )
    .join(' · ');
}

function Tile({ label, value, note }: { label: string; value: ReactNode; note?: ReactNode }) {
  return (
    <Card>
      <CardContent className="grid gap-1">
        <span className="text-sm text-muted-foreground">{label}</span>
        <span className="text-3xl font-semibold tabular-nums">{value}</span>
        {note && <span className="text-xs text-muted-foreground">{note}</span>}
      </CardContent>
    </Card>
  );
}

/**
 * The dashboard of docs/11 (S2-07): four KPI tiles, leads per status, new leads per day, and the last runs. It opens
 * on every campaign at once and narrows to one when the operator picks it (S3-16). Every number comes from the
 * backend in one snapshot (`GET /stats` or `GET /campaigns/{id}/stats`), so the tiles and the charts never disagree.
 *
 * <p>The "at work" panel polls what the background workers are doing: a run finishes when the sources have been
 * fetched, while the leads keep arriving for hours afterwards, and without this the application looked stuck.
 */
export default function Dashboard() {
  const campaigns = useCampaigns();
  /** null for every campaign together, which is what the dashboard opens with */
  const [campaignId, setCampaignId] = useState<string | null>(null);

  const snapshot = useQuery({
    queryKey: ['dashboard', campaignId],
    placeholderData: keepPreviousData,
    queryFn: async () => {
      const [stats, runs] = await Promise.all([
        campaignId === null
          ? call(api.GET('/api/v1/stats'))
          : call(
              api.GET('/api/v1/campaigns/{campaignId}/stats', { params: { path: { campaignId } } }),
            ),
        campaignId === null
          ? call(api.GET('/api/v1/runs', { params: { query: { limit: RUNS } } }))
          : call(api.GET('/api/v1/campaigns/{id}/runs', { params: { path: { id: campaignId } } })),
      ]);
      return { stats, runs: runs.slice(0, RUNS) };
    },
  });

  // A failed poll leaves the last answer on screen: the panel is a live view, not something to show an error for.
  const work = useQuery({
    queryKey: ['work-status'],
    refetchInterval: WORK_REFRESH_MS,
    queryFn: () => call(api.GET('/api/v1/system/work')),
  }).data;

  const stats = snapshot.data?.stats;
  const runs = snapshot.data?.runs ?? [];
  /** The longest bar fills the track; the others are drawn to the same scale. */
  const statusMax = Math.max(1, ...(stats?.byStatus ?? []).map((s) => s.count ?? 0));
  const error = campaigns.isError
    ? t('The campaigns could not be loaded.')
    : snapshot.isError
      ? t('The dashboard could not be loaded.')
      : null;
  const campaignName = (run: CampaignRun) =>
    campaigns.data?.find((campaign) => campaign.id === run.campaignId)?.name ?? '—';

  return (
    <>
      <PageTitle>{t('Dashboard')}</PageTitle>

      {campaigns.isSuccess && campaigns.data.length === 0 ? (
        <p className="text-sm">
          <WithLink
            text={t('No campaigns yet. {link} to see its numbers here.')}
            link={
              <Link to="/campaigns/new" className="underline underline-offset-4">
                {t('Create the first one')}
              </Link>
            }
          />
        </p>
      ) : (
        <SelectField
          className="w-72"
          label={t('Campaign')}
          value={campaignId ?? ''}
          onChange={(value) => setCampaignId(value || null)}
          options={[
            { value: '', label: t('All campaigns') },
            ...(campaigns.data ?? []).map((c) => ({ value: c.id!, label: c.name ?? '' })),
          ]}
        />
      )}

      {snapshot.isFetching && <LoadingBar label={t('Loading the dashboard')} />}
      <ErrorText>{error}</ErrorText>

      {work && (
        <Card>
          <CardHeader>
            <CardTitle>{t('At work right now')}</CardTitle>
          </CardHeader>
          <CardContent className="grid gap-3 text-sm">
            {!isBusy(work) ? (
              <p>
                {t(
                  'Nothing is running. A campaign run only collects documents; everything after it — following company websites, reading their legal notices, scoring — appears here while it happens.',
                )}
              </p>
            ) : (
              <>
                {work.running?.length ? (
                  <ul className="grid gap-1">
                    {work.running.map((job, index) => (
                      <li key={index} className="flex items-center gap-2">
                        <RefreshCwIcon
                          className="size-4 animate-spin text-muted-foreground"
                          aria-hidden="true"
                        />
                        <span>{jobLabel(job.kind)}</span>
                        <span className="text-muted-foreground">
                          {t('since {time}', { time: time(job.since) })}
                        </span>
                      </li>
                    ))}
                  </ul>
                ) : null}
                <Table>
                  <TableHeader>
                    <TableRow>
                      <TableHead>{t('Work')}</TableHead>
                      <TableHead>{t('Waiting')}</TableHead>
                      <TableHead>{t('Running')}</TableHead>
                      <TableHead>{t('Done in 24 h')}</TableHead>
                      <TableHead>{t('Failed in 24 h')}</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {(work.jobs ?? []).map((job) => (
                      <TableRow key={job.kind}>
                        <TableCell>{jobLabel(job.kind)}</TableCell>
                        <TableCell>{(job.enqueued ?? 0) + (job.scheduled ?? 0)}</TableCell>
                        <TableCell>{job.processing}</TableCell>
                        <TableCell>{job.succeededLastDay}</TableCell>
                        <TableCell>{job.failedLastDay}</TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
                {(work.queuedRecords ?? 0) > 0 && (
                  <p>
                    {t(
                      '{count} collected records are waiting to become companies and leads, the oldest since {since}.',
                      {
                        count: work.queuedRecords,
                        since: shortDateTime(work.oldestQueuedRecord),
                      },
                    )}
                  </p>
                )}
              </>
            )}
          </CardContent>
        </Card>
      )}

      {stats && (
        <>
          <section
            aria-label={t('Key figures')}
            className="grid grid-cols-[repeat(auto-fit,minmax(12rem,1fr))] gap-4"
          >
            <Tile label={t('Leads total')} value={stats.leadsTotal} />
            <Tile label={t('New in 7 days')} value={stats.newLast7Days} />
            <Tile
              label={t('Qualified')}
              value={stats.qualified}
              note={t('qualified, contacted or won')}
            />
            <Tile
              label={t('Average score')}
              value={stats.averageScore ?? '–'}
              note={
                stats.averageScore === null || stats.averageScore === undefined
                  ? t('no lead scored yet')
                  : plural(stats.scoredLeads ?? 0, 'of 1 scored lead', 'of {count} scored leads')
              }
            />
          </section>

          <div className="grid gap-4 lg:grid-cols-2">
            <Card>
              <CardHeader>
                <CardTitle>{t('Leads by status')}</CardTitle>
              </CardHeader>
              <CardContent>
                <ul className="grid gap-2 text-sm">
                  {(stats.byStatus ?? []).map((entry) => (
                    <li key={entry.status} className="grid grid-cols-[7rem_1fr] items-center gap-3">
                      <span>{statusLabel(entry.status)}</span>
                      <span className="flex items-center gap-2">
                        <span
                          className="h-3 min-w-0.5 rounded-sm bg-primary"
                          style={{ width: `${((entry.count ?? 0) / statusMax) * 85}%` }}
                        />
                        <span className="tabular-nums">{entry.count}</span>
                      </span>
                    </li>
                  ))}
                </ul>
              </CardContent>
            </Card>

            <Card>
              <CardHeader>
                <CardTitle>{t('New leads per day')}</CardTitle>
              </CardHeader>
              <CardContent>
                <DailyChart days={stats.newPerDay ?? []} />
              </CardContent>
            </Card>
          </div>

          <Card>
            <CardHeader>
              <CardTitle>{t('Last runs')}</CardTitle>
            </CardHeader>
            <CardContent>
              {runs.length === 0 ? (
                <p className="text-sm">
                  <WithLink
                    text={t('Nothing has run yet. Start a campaign from the {link} page.')}
                    link={
                      <Link to="/campaigns" className="underline underline-offset-4">
                        {t('Campaigns')}
                      </Link>
                    }
                  />
                </p>
              ) : (
                <Table>
                  <TableHeader>
                    <TableRow>
                      <TableHead>{t('Started')}</TableHead>
                      {/* The campaign column only earns its place while several campaigns are mixed together. */}
                      {campaignId === null && <TableHead>{t('Campaign')}</TableHead>}
                      <TableHead>{t('Status')}</TableHead>
                      <TableHead>{t('Result per source')}</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {runs.map((run) => (
                      <TableRow key={run.id}>
                        <TableCell>{dateTime(run.startedAt)}</TableCell>
                        {campaignId === null && <TableCell>{campaignName(run)}</TableCell>}
                        <TableCell>
                          <StatusChip status={run.status} />
                        </TableCell>
                        <TableCell className="whitespace-normal">{sourcesOf(run) || '—'}</TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              )}
            </CardContent>
          </Card>
        </>
      )}
    </>
  );
}
