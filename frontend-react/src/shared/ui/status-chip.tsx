import { cn } from 'cn';
import { t } from '@/i18n';

/** The pipeline of docs/01, in order; LOST and DISQUALIFIED end it. */
export const LEAD_STATUSES = [
  'NEW',
  'QUALIFIED',
  'CONTACTED',
  'WON',
  'LOST',
  'DISQUALIFIED',
] as const;

/** The words for the statuses of leads, runs, activities and campaigns (S3-11: translated). */
export function statusLabel(status: string | null | undefined): string {
  switch (status) {
    case 'NEW':
      return t('New');
    case 'QUALIFIED':
      return t('Qualified');
    case 'CONTACTED':
      return t('Contacted');
    case 'WON':
      return t('Won');
    case 'LOST':
      return t('Lost');
    case 'DISQUALIFIED':
      return t('Disqualified');
    case 'RUNNING':
      return t('Running');
    case 'SUCCEEDED':
      return t('Succeeded');
    case 'FAILED':
      return t('Failed');
    case 'PARTIAL':
      return t('Partial');
    case 'SKIPPED':
      return t('Skipped');
    case 'NOTE':
      return t('Note');
    case 'CALL':
      return t('Call');
    case 'MEETING':
      return t('Meeting');
    case 'EXPORT':
      return t('Export');
    case 'ACTIVE':
      return t('Active');
    case 'PAUSED':
      return t('Paused');
    case 'ARCHIVED':
      return t('Archived');
    default:
      return status ? status.charAt(0) + status.slice(1).toLowerCase() : '—';
  }
}

export type StatusGroup = 'open' | 'progress' | 'good' | 'attention' | 'failed' | 'closed';

export function statusGroup(status: string | null | undefined): StatusGroup {
  switch (status) {
    case 'QUALIFIED':
    case 'CONTACTED':
    case 'RUNNING':
      return 'progress';
    case 'WON':
    case 'SUCCEEDED':
    case 'ACTIVE':
      return 'good';
    case 'PARTIAL':
    case 'PAUSED':
      return 'attention';
    case 'FAILED':
      return 'failed';
    case 'LOST':
    case 'DISQUALIFIED':
    case 'ARCHIVED':
    case 'SKIPPED':
      return 'closed';
    default:
      return 'open';
  }
}

const GROUPS: Record<StatusGroup, string> = {
  open: 'bg-muted text-foreground',
  progress: 'bg-sky-100 text-sky-900 dark:bg-sky-950 dark:text-sky-200',
  good: 'bg-emerald-100 text-emerald-900 dark:bg-emerald-950 dark:text-emerald-200',
  // Paused or partial: nothing is broken, but someone should look.
  attention: 'bg-amber-100 text-amber-900 dark:bg-amber-950 dark:text-amber-200',
  failed: 'bg-red-100 text-red-900 dark:bg-red-950 dark:text-red-200',
  closed: 'bg-transparent text-muted-foreground ring-1 ring-inset ring-border',
};

/**
 * A status as a small label (docs/11, S3-01), used for every status the product shows: leads, campaigns, runs and
 * imports (S3-17). The colour groups them by what they mean, and the word always carries the meaning, so the colour
 * is never the only signal.
 */
export function StatusChip({ status }: { status: string | null | undefined }) {
  const group = statusGroup(status);
  return (
    <span
      data-group={group}
      className={cn(
        'inline-block rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap',
        GROUPS[group],
      )}
    >
      {statusLabel(status)}
    </span>
  );
}
