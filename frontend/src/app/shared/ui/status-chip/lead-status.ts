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

/** "QUALIFIED" → "Qualified". */
export function statusLabel(status: string | null | undefined): string {
  return status ? status.charAt(0) + status.slice(1).toLowerCase() : '—';
}
