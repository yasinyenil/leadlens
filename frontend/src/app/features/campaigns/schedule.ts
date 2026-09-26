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
  { label: $localize`Manual only`, cron: '' },
  { label: $localize`Every night at 02:00`, cron: '0 2 * * *' },
  { label: $localize`Every Monday at 06:00`, cron: '0 6 * * 1' },
  { label: $localize`On the 1st of every month at 02:00`, cron: '0 2 1 * *' },
];

/** The select's value for "type a cron expression". */
export const CUSTOM = 'custom';

/** The name of a schedule as the operator chose it, or the cron itself when it is not one of the presets. */
export function describeSchedule(cron: string | null | undefined): string {
  const normalised = (cron ?? '').trim();
  return (
    SCHEDULE_PRESETS.find((p) => p.cron === normalised)?.label ?? $localize`Cron ${normalised}`
  );
}

/** Which select option a stored cron corresponds to. */
export function presetOf(cron: string | null | undefined): string {
  const normalised = (cron ?? '').trim();
  return SCHEDULE_PRESETS.some((p) => p.cron === normalised) ? normalised : CUSTOM;
}
