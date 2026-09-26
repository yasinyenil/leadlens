/** The pipeline of docs/01, in order; LOST and DISQUALIFIED end it. */
export const LEAD_STATUSES = [
  'NEW',
  'QUALIFIED',
  'CONTACTED',
  'WON',
  'LOST',
  'DISQUALIFIED',
] as const;

export type LeadStatus = (typeof LEAD_STATUSES)[number];

/** The words for the statuses of leads and runs (S3-11: translated). An unknown one is shown as "Qualified" style. */
export function statusLabel(status: string | null | undefined): string {
  switch (status) {
    case 'NEW':
      return $localize`New`;
    case 'QUALIFIED':
      return $localize`Qualified`;
    case 'CONTACTED':
      return $localize`Contacted`;
    case 'WON':
      return $localize`Won`;
    case 'LOST':
      return $localize`Lost`;
    case 'DISQUALIFIED':
      return $localize`Disqualified`;
    case 'RUNNING':
      return $localize`Running`;
    case 'SUCCEEDED':
      return $localize`Succeeded`;
    case 'FAILED':
      return $localize`Failed`;
    case 'PARTIAL':
      return $localize`Partial`;
    case 'SKIPPED':
      return $localize`Skipped`;
    case 'NOTE':
      return $localize`Note`;
    case 'CALL':
      return $localize`Call`;
    case 'MEETING':
      return $localize`Meeting`;
    case 'EXPORT':
      return $localize`Export`;
    case 'ACTIVE':
      return $localize`Active`;
    case 'PAUSED':
      return $localize`Paused`;
    case 'ARCHIVED':
      return $localize`Archived`;
    default:
      return status ? status.charAt(0) + status.slice(1).toLowerCase() : '—';
  }
}
