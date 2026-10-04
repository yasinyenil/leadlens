import { cn } from 'cn';
import type { Schemas } from '@/api/client';
import { t } from '@/i18n';
import { Tip } from './feedback';
import { markerClass } from './map/marker-style';

type ScoreComponent = Schemas['ScoreComponent'];

const BANDS: Record<string, string> = {
  '': 'bg-slate-200 text-slate-800',
  'lead-marker--low': 'bg-red-200 text-red-950',
  'lead-marker--mid': 'bg-orange-300 text-orange-950',
  'lead-marker--high': 'bg-green-400 text-green-950',
};

/**
 * The score badge of docs/11: the number, coloured like the map markers, and on hover every component of the
 * score with its points and the reason (docs/09 §7). A score nobody can explain is a number nobody trusts.
 *
 * A lead with no breakdown was never scored, which is different from scoring 0: it shows a dash.
 */
export function ScoreBadge({ score, breakdown }: { score: number; breakdown?: ScoreComponent[] }) {
  const parts = breakdown ?? [];
  const scored = parts.length > 0;
  return (
    <Tip text={scoreExplanation(parts)}>
      <span
        role="img"
        aria-label={scored ? t('Score {score} of 100', { score }) : t('Not scored yet')}
        className={cn(
          'inline-block min-w-9 cursor-help rounded-full px-2 py-0.5 text-center text-sm font-medium tabular-nums',
          BANDS[scored ? markerClass(score) : ''],
        )}
      >
        {scored ? score : '–'}
      </span>
    </Tip>
  );
}

/** One line per component, e.g. "Job postings 15/25: 2 job postings in the last 30 days". */
export function scoreExplanation(breakdown: ScoreComponent[]): string {
  if (breakdown.length === 0) {
    return t('Not scored yet');
  }
  return breakdown
    .map((part) => `${part.label} ${part.points}/${part.max}: ${part.reason}`)
    .join('\n');
}
