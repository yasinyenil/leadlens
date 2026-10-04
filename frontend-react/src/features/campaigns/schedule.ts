import { t } from '@/i18n';

/**
 * Campaign schedules (S2-08). The backend takes standard cron in German time and refuses anything more often than
 * hourly; the operator mostly wants one of a few rhythms, so those are offered by name and cron stays for the rest.
 */
export interface SchedulePreset {
  readonly label: string;
  /** '' = manual only */
  readonly cron: string;
}

export const SCHEDULE_PRESETS: readonly SchedulePreset[] = [
  { label: t('Manual only'), cron: '' },
  { label: t('Every night at 02:00'), cron: '0 2 * * *' },
  { label: t('Every Monday at 06:00'), cron: '0 6 * * 1' },
  { label: t('On the 1st of every month at 02:00'), cron: '0 2 1 * *' },
];

/** The select's value for "type a cron expression". */
export const CUSTOM = 'custom';

/** The presets and "Custom (cron)" as the options of a schedule select. */
export function scheduleOptions() {
  return [
    ...SCHEDULE_PRESETS.map((preset) => ({ value: preset.cron, label: preset.label })),
    { value: CUSTOM, label: t('Custom (cron)') },
  ];
}

/** The name of a schedule as the operator chose it, or the cron itself when it is not one of the presets. */
export function describeSchedule(cron: string | null | undefined): string {
  const normalised = (cron ?? '').trim();
  return (
    SCHEDULE_PRESETS.find((p) => p.cron === normalised)?.label ??
    t('Cron {cron}', { cron: normalised })
  );
}

/** Which select option a stored cron corresponds to. */
export function presetOf(cron: string | null | undefined): string {
  const normalised = (cron ?? '').trim();
  return SCHEDULE_PRESETS.some((p) => p.cron === normalised) ? normalised : CUSTOM;
}

/** Where a campaign searches, in one line. */
export function describeRegion(campaign: {
  regionType?: string;
  radiusKm?: number;
  centerLatitude?: number;
  centerLongitude?: number;
  regionName?: string;
  regionCode?: string;
}): string {
  if (campaign.regionType === 'RADIUS') {
    return t('{radius} km around {latitude}, {longitude}', {
      radius: campaign.radiusKm,
      latitude: campaign.centerLatitude,
      longitude: campaign.centerLongitude,
    });
  }
  return campaign.regionName ?? campaign.regionCode ?? '—';
}

/** Same rule as the backend (CampaignKeywordService): an OSM tag is key=value. */
export const OSM_TAG = /^[a-z_:]+=[A-Za-z0-9_:*|-]+$/;
