import { useQuery } from '@tanstack/react-query';
import { type Schemas, api, call } from '@/api/client';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { t } from '@/i18n';
import { dateTime } from '@/shared/format';
import { ErrorText, LoadingBar } from '@/shared/ui/feedback';

type CampaignRun = Schemas['CampaignRun'];

/** "4 min", "35 s"; a run still going says so. */
export function duration(run: CampaignRun): string {
  if (!run.startedAt || !run.finishedAt) {
    return run.status === 'RUNNING' ? 'running' : '—';
  }
  const seconds = Math.round((Date.parse(run.finishedAt) - Date.parse(run.startedAt)) / 1000);
  return seconds < 60 ? `${seconds} s` : `${Math.round(seconds / 60)} min`;
}

interface Props {
  campaign: Schemas['CampaignView'];
  onClose: () => void;
}

/**
 * The run history of one campaign (S2-08): when it ran, who or what started it, how it ended and what each source
 * delivered. Newest first, as the API returns it.
 */
export function RunHistoryDialog({ campaign, onClose }: Props) {
  const runs = useQuery({
    queryKey: ['campaign-runs', campaign.id],
    queryFn: () =>
      call(api.GET('/api/v1/campaigns/{id}/runs', { params: { path: { id: campaign.id! } } })),
  });

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent
        className="max-h-[90vh] overflow-y-auto sm:max-w-5xl"
        showCloseButton={false}
        aria-describedby={undefined}
      >
        <DialogHeader>
          <DialogTitle>{t('Runs of {name}', { name: campaign.name })}</DialogTitle>
        </DialogHeader>
        {runs.isPending ? (
          <LoadingBar label={t('Loading the runs')} />
        ) : runs.isError ? (
          <ErrorText>{t('The runs could not be loaded.')}</ErrorText>
        ) : runs.data.length === 0 ? (
          <p className="text-sm">{t('This campaign has not run yet.')}</p>
        ) : (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>{t('Started')}</TableHead>
                <TableHead>{t('Started by')}</TableHead>
                <TableHead>{t('Took')}</TableHead>
                <TableHead>{t('Status')}</TableHead>
                <TableHead>{t('Stored / fetched')}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {runs.data.map((run) => (
                <TableRow key={run.id} className="align-top">
                  <TableCell>{dateTime(run.startedAt)}</TableCell>
                  <TableCell>
                    {run.triggeredBy === 'schedule' ? 'Schedule' : (run.triggeredBy ?? '—')}
                  </TableCell>
                  <TableCell>{duration(run)}</TableCell>
                  <TableCell className="whitespace-normal">
                    {run.status ? run.status.charAt(0) + run.status.slice(1).toLowerCase() : '—'}
                    {run.error && <div className="text-xs text-muted-foreground">{run.error}</div>}
                  </TableCell>
                  <TableCell className="whitespace-normal">
                    {run.outcomes?.length
                      ? run.outcomes.map((outcome) => (
                          <div key={outcome.source}>
                            {outcome.source} {outcome.stored ?? 0}/{outcome.fetched ?? 0}
                            {outcome.error && (
                              <span className="text-xs text-muted-foreground">
                                {' '}
                                — {outcome.error}
                              </span>
                            )}
                          </div>
                        ))
                      : '—'}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
        <DialogFooter>
          <Button variant="ghost" onClick={onClose}>
            {t('Close')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
