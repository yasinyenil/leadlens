import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ScoreComponent } from '../../../api/model/score-component';
import { markerClass } from '../map/marker-style';

/**
 * The score badge of docs/11: the number, coloured like the map markers, and on hover every component of the
 * score with its points and the reason (docs/09 §7). A score nobody can explain is a number nobody trusts.
 *
 * A lead with no breakdown was never scored, which is different from scoring 0: it shows a dash.
 */
@Component({
  selector: 'app-score-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MatTooltipModule],
  template: `
    <span
      class="score-badge"
      [class]="band()"
      role="img"
      [attr.aria-label]="label()"
      [matTooltip]="explanation()"
      matTooltipClass="score-tooltip"
      >{{ scored() ? score() : '–' }}</span
    >
  `,
  styles: `
    .score-badge {
      display: inline-block;
      min-width: 2.25rem;
      padding: 0.125rem 0.5rem;
      border-radius: 1rem;
      text-align: center;
      font-variant-numeric: tabular-nums;
      font-weight: 500;
      cursor: help;
      background: #cfd8dc;
      color: #263238;
    }

    .lead-marker--low {
      background: #ef9a9a;
    }

    .lead-marker--mid {
      background: #ffb74d;
    }

    .lead-marker--high {
      background: #66bb6a;
    }
  `,
})
export class ScoreBadge {
  readonly score = input.required<number>();
  readonly breakdown = input<ScoreComponent[] | undefined>([]);

  protected readonly scored = computed(() => (this.breakdown() ?? []).length > 0);
  protected readonly band = computed(
    () => 'score-badge ' + (this.scored() ? markerClass(this.score()) : ''),
  );
  protected readonly explanation = computed(() => scoreExplanation(this.breakdown() ?? []));
  protected readonly label = computed(() =>
    this.scored() ? $localize`Score ${this.score()} of 100` : $localize`Not scored yet`,
  );
}

/** One line per component, e.g. "Job postings 15/25: 2 job postings in the last 30 days". */
export function scoreExplanation(breakdown: ScoreComponent[]): string {
  if (breakdown.length === 0) {
    return $localize`Not scored yet`;
  }
  return breakdown
    .map((part) => `${part.label} ${part.points}/${part.max}: ${part.reason}`)
    .join('\n');
}
