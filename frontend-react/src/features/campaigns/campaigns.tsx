import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ArchiveIcon,
  ClockIcon,
  HistoryIcon,
  LoaderCircleIcon,
  type LucideIcon,
  PencilIcon,
  PlayIcon,
  PlusIcon,
} from 'lucide-react';
import { cn } from 'cn';
import { useState } from 'react';
import { Link } from 'react-router';
import { type Schemas, api, call, errorDetail } from '@/api/client';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { t } from '@/i18n';
import { dateTime, hourMinute, mediumDate, shortDateTime } from '@/shared/format';
import { ErrorText, LoadingBar, Notice, PageTitle, Tip } from '@/shared/ui/feedback';
import { MultiSelect } from '@/shared/ui/multi-select';
import { Pager } from '@/shared/ui/pager';
import { StatusChip } from '@/shared/ui/status-chip';
import { EditDialog } from './edit-dialog';
import { RunHistoryDialog } from './run-history-dialog';
import { describeRegion, describeSchedule } from './schedule';
import { ScheduleDialog } from './schedule-dialog';
import { useCampaignTypes } from './type-picker';

type CampaignView = Schemas['CampaignView'];

/** The dialog that is open, and the campaign it is about. */
type Open = { dialog: 'schedule' | 'runs' | 'edit'; campaign: CampaignView } | null;

/** How often the list asks again while a campaign is running, so the row changes when the run ends. */
const RUNNING_REFRESH_MS = 5000;

export function isRunning(campaign: CampaignView): boolean {
  return campaign.lastRunStatus === 'RUNNING';
}

/**
 * When a campaign last ran and how that ended (S3-23). A run that is still going is the one thing on this page
 * that is happening right now, so it is drawn differently: a spinner and when it started instead of a date.
 */
export function LastRun({ campaign }: { campaign: CampaignView }) {
  if (!campaign.lastRunAt) {
    return <span className="text-muted-foreground">{t('Never run')}</span>;
  }
  if (isRunning(campaign)) {
    return (
      <span className="inline-flex items-center gap-1.5 rounded-full bg-sky-600 px-2.5 py-0.5 text-xs font-medium whitespace-nowrap text-white">
        <LoaderCircleIcon className="size-3.5 animate-spin" aria-hidden="true" />
        {t('Running since {time}', { time: hourMinute(campaign.lastRunAt) })}
      </span>
    );
  }
  return (
    <div className="flex flex-col items-start gap-1">
      <span className="tabular-nums">{dateTime(campaign.lastRunAt)}</span>
      <StatusChip status={campaign.lastRunStatus} />
    </div>
  );
}

function RowAction({
  icon: Icon,
  label,
  tip,
  disabled,
  onClick,
}: {
  icon: LucideIcon;
  label: string;
  tip: string;
  disabled?: boolean;
  onClick: () => void;
}) {
  return (
    <Tip text={tip}>
      <Button variant="ghost" size="icon" aria-label={label} disabled={disabled} onClick={onClick}>
        <Icon />
      </Button>
    </Tip>
  );
}

/**
 * The campaign list (S1-02): what exists, where it searches, and a button to run it now (S1-12).
 *
 * The run is started and left alone: it collects in the background, and its leads appear on the leads page.
 */
export default function Campaigns() {
  const queryClient = useQueryClient();
  /** Archived campaigns are hidden by default (docs/10); this is how they are found again. */
  const [includeArchived, setIncludeArchived] = useState(false);
  /** Only campaigns that have every one of these types (S3-24); none = all campaigns. */
  const [typeFilter, setTypeFilter] = useState<string[]>([]);
  const types = useCampaignTypes().data ?? [];
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(50);
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  /** The campaign whose archiving has been asked for once; a second click does it. */
  const [confirmingArchive, setConfirmingArchive] = useState<string | null>(null);
  const [open, setOpen] = useState<Open>(null);

  const list = useQuery({
    queryKey: ['campaigns', 'list', page, pageSize, includeArchived, typeFilter],
    placeholderData: keepPreviousData,
    // keeps asking while something is running, and stops by itself once nothing is
    refetchInterval: (query) =>
      query.state.data?.items?.some(isRunning) ? RUNNING_REFRESH_MS : false,
    queryFn: () =>
      call(
        api.GET('/api/v1/campaigns', {
          params: { query: { page, limit: pageSize, includeArchived, type: typeFilter } },
        }),
      ),
  });
  const campaigns = list.data?.items ?? [];
  /** Every list of campaigns, the pickers on the other pages included. */
  const reload = () => queryClient.invalidateQueries({ queryKey: ['campaigns'] });

  /**
   * Archiving, not deleting: the campaign stops running and leaves the list, while its leads, notes and provenance
   * stay (that is what the API does). Asked twice rather than in a dialog, like the suppression list does it.
   */
  const archive = async (campaign: CampaignView) => {
    if (confirmingArchive !== campaign.id) {
      setConfirmingArchive(campaign.id ?? null);
      return;
    }
    setConfirmingArchive(null);
    setNotice(null);
    setError(null);
    try {
      await call(api.DELETE('/api/v1/campaigns/{id}', { params: { path: { id: campaign.id! } } }));
      setNotice(t('{name} was archived.', { name: campaign.name }));
      await reload();
    } catch (e) {
      setError(
        t('{name} could not be archived: {detail}.', {
          name: campaign.name,
          detail: errorDetail(e, t('unknown error')),
        }),
      );
    }
  };

  const run = async (campaign: CampaignView) => {
    setNotice(null);
    setError(null);
    try {
      await call(
        api.POST('/api/v1/campaigns/{id}/runs', { params: { path: { id: campaign.id! } } }),
      );
      setNotice(
        t('{name} is running. Its leads appear on the leads page as they come in.', {
          name: campaign.name,
        }),
      );
      // the row shows the run at once, and the list keeps itself up to date until it ends
      await reload();
    } catch (e) {
      // 409 carries the reason: not active, no sources, no approved keyword, already running (S1-12)
      setError(
        t('{name} could not be started: {detail}.', {
          name: campaign.name,
          detail: errorDetail(e, t('unknown error')),
        }),
      );
    }
  };

  const pager = (
    <Pager
      label={t('Campaigns')}
      count={campaigns.length}
      page={list.data?.page ?? page}
      pageSize={pageSize}
      total={list.data?.total ?? 0}
      busy={list.isPending || list.isPlaceholderData}
      onPageChange={setPage}
      onPageSizeChange={(size) => {
        setPageSize(size);
        setPage(1);
      }}
    />
  );

  return (
    <>
      <div className="flex flex-wrap items-center gap-4">
        <PageTitle>{t('Campaigns')}</PageTitle>
        {/* a type that is filtered by stays in the menu even when its last campaign lost it, so it can be unticked */}
        {(types.length > 0 || typeFilter.length > 0) && (
          <MultiSelect
            className="ml-auto max-w-72 min-w-44 justify-start"
            label={t('Filter by type')}
            placeholder={t('All types')}
            values={typeFilter}
            onChange={(chosen) => {
              setTypeFilter(chosen);
              setPage(1);
            }}
            options={[...new Set([...types, ...typeFilter])].map((name) => ({
              value: name,
              label: name,
            }))}
          />
        )}
        <Label
          className={cn('font-normal', types.length === 0 && typeFilter.length === 0 && 'ml-auto')}
        >
          <Switch
            checked={includeArchived}
            onCheckedChange={(checked) => {
              setIncludeArchived(checked);
              setPage(1);
            }}
          />
          {t('Show archived')}
        </Label>
        <Button asChild>
          <Link to="/campaigns/new">
            <PlusIcon />
            {t('New campaign')}
          </Link>
        </Button>
      </div>

      {(list.isPending || list.isPlaceholderData) && <LoadingBar label={t('Loading campaigns')} />}
      <ErrorText>
        {error ?? (list.isError ? t('The campaigns could not be loaded.') : null)}
      </ErrorText>
      <Notice>{notice}</Notice>

      {list.isSuccess && campaigns.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          {typeFilter.length > 0
            ? t('No campaign has all of these types.')
            : t(
                'No campaigns yet. A campaign says what to look for and where; create one to get leads.',
              )}
        </p>
      ) : campaigns.length > 0 ? (
        <>
          {pager}
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>{t('Name')}</TableHead>
                <TableHead>{t('Region')}</TableHead>
                <TableHead>{t('Sources')}</TableHead>
                <TableHead>{t('Schedule')}</TableHead>
                <TableHead>{t('Last run')}</TableHead>
                <TableHead>{t('Status')}</TableHead>
                <TableHead>{t('Created')}</TableHead>
                <TableHead>
                  <span className="sr-only">{t('Actions')}</span>
                </TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {campaigns.map((campaign) => (
                <TableRow
                  key={campaign.id}
                  aria-busy={isRunning(campaign) || undefined}
                  className={cn(
                    isRunning(campaign) &&
                      'bg-sky-50 shadow-[inset_3px_0_0_0_var(--color-sky-600)] hover:bg-sky-100 dark:bg-sky-950/40 dark:hover:bg-sky-950/60',
                  )}
                >
                  {/* a long name wraps instead of pushing the row actions out of the window */}
                  <TableCell className="max-w-72 min-w-40 font-medium whitespace-normal">
                    {campaign.name}
                    {campaign.types?.length ? (
                      <ul
                        aria-label={t('Types of {name}', { name: campaign.name })}
                        className="mt-1 flex flex-wrap gap-1"
                      >
                        {campaign.types.map((type) => (
                          <li key={type}>
                            <Badge variant="secondary" className="font-normal">
                              {type}
                            </Badge>
                          </li>
                        ))}
                      </ul>
                    ) : null}
                  </TableCell>
                  <TableCell className="whitespace-normal">{describeRegion(campaign)}</TableCell>
                  <TableCell>{campaign.sources?.join(', ')}</TableCell>
                  <TableCell>
                    {describeSchedule(campaign.scheduleCron)}
                    {campaign.nextRunAt ? (
                      <div className="text-xs text-muted-foreground">
                        {t('next {when}', { when: shortDateTime(campaign.nextRunAt) })}
                      </div>
                    ) : (
                      campaign.scheduleCron &&
                      campaign.status !== 'ACTIVE' && (
                        <div className="text-xs text-muted-foreground">{t('paused')}</div>
                      )
                    )}
                  </TableCell>
                  <TableCell>
                    <LastRun campaign={campaign} />
                  </TableCell>
                  <TableCell>
                    <StatusChip status={campaign.status} />
                  </TableCell>
                  <TableCell>{mediumDate(campaign.createdAt)}</TableCell>
                  <TableCell className="text-right whitespace-nowrap">
                    <RowAction
                      icon={PlayIcon}
                      label={t('Run {name}', { name: campaign.name })}
                      tip={t('Run now')}
                      disabled={campaign.status !== 'ACTIVE' || isRunning(campaign)}
                      onClick={() => void run(campaign)}
                    />
                    <RowAction
                      icon={ClockIcon}
                      label={t('Schedule of {name}', { name: campaign.name })}
                      tip={t('Schedule')}
                      disabled={campaign.status === 'ARCHIVED'}
                      onClick={() => setOpen({ dialog: 'schedule', campaign })}
                    />
                    <RowAction
                      icon={HistoryIcon}
                      label={t('Runs of {name}', { name: campaign.name })}
                      tip={t('Run history')}
                      onClick={() => setOpen({ dialog: 'runs', campaign })}
                    />
                    <RowAction
                      icon={PencilIcon}
                      label={t('Edit {name}', { name: campaign.name })}
                      tip={t('Edit')}
                      disabled={campaign.status === 'ARCHIVED'}
                      onClick={() => setOpen({ dialog: 'edit', campaign })}
                    />
                    {confirmingArchive === campaign.id ? (
                      <Button variant="secondary" onClick={() => void archive(campaign)}>
                        {t('Confirm archiving')}
                      </Button>
                    ) : (
                      <RowAction
                        icon={ArchiveIcon}
                        label={t('Archive {name}', { name: campaign.name })}
                        tip={t('Archive')}
                        disabled={campaign.status === 'ARCHIVED'}
                        onClick={() => void archive(campaign)}
                      />
                    )}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
          {pager}
        </>
      ) : null}

      {open?.dialog === 'schedule' && (
        <ScheduleDialog
          campaign={open.campaign}
          onClose={() => setOpen(null)}
          onSaved={(updated) => {
            setOpen(null);
            setNotice(`${updated.name}: ${describeSchedule(updated.scheduleCron).toLowerCase()}.`);
            void reload();
          }}
        />
      )}
      {open?.dialog === 'edit' && (
        <EditDialog
          campaign={open.campaign}
          onClose={() => setOpen(null)}
          onSaved={(updated) => {
            setOpen(null);
            setNotice(t('{name} was saved.', { name: updated.name }));
            void reload();
          }}
        />
      )}
      {open?.dialog === 'runs' && (
        <RunHistoryDialog campaign={open.campaign} onClose={() => setOpen(null)} />
      )}
    </>
  );
}
