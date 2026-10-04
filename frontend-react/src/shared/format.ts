import { activeLocale } from '@/i18n';

const pad = (value: number) => String(value).padStart(2, '0');

function parse(iso: string | null | undefined): Date | null {
  if (!iso) {
    return null;
  }
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? null : date;
}

/** "26.09.2026 14:05" — the German date the users read, whatever the UI language. */
export function dateTime(iso: string | null | undefined): string {
  const d = parse(iso);
  return d
    ? `${pad(d.getDate())}.${pad(d.getMonth() + 1)}.${d.getFullYear()} ${pad(d.getHours())}:${pad(d.getMinutes())}`
    : '';
}

/** "26.09. 14:05" */
export function shortDateTime(iso: string | null | undefined): string {
  const d = parse(iso);
  return d
    ? `${pad(d.getDate())}.${pad(d.getMonth() + 1)}. ${pad(d.getHours())}:${pad(d.getMinutes())}`
    : '';
}

/** "14:05" */
export function hourMinute(iso: string | null | undefined): string {
  const d = parse(iso);
  return d ? `${pad(d.getHours())}:${pad(d.getMinutes())}` : '';
}

/** "14:05:09" */
export function time(iso: string | null | undefined): string {
  const d = parse(iso);
  return d ? `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}` : '';
}

/** "Sep 26, 2026" or "26.09.2026", following the UI language. */
export function mediumDate(iso: string | null | undefined): string {
  const d = parse(iso);
  return d
    ? new Intl.DateTimeFormat(activeLocale() === 'de' ? 'de-DE' : 'en-US', {
        dateStyle: 'medium',
      }).format(d)
    : '';
}
