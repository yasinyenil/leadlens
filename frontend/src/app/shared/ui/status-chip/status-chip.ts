import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { statusLabel } from './lead-status';

/**
 * A status as a small label (docs/11 status-chip, S3-01), used for every status the product shows: leads, campaigns,
 * runs and imports (S3-17). The colour groups them by what they mean — open, in progress, good, needs attention,
 * failed, closed — and the word always carries the meaning, so the colour is never the only signal.
 */
@Component({
  selector: 'app-status-chip',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span class="status-chip" [class]="'status-chip status-chip--' + group()">{{
    label()
  }}</span>`,
  styles: `
    .status-chip {
      display: inline-block;
      padding: 0.125rem 0.5rem;
      border-radius: 1rem;
      font: var(--mat-sys-label-medium);
      white-space: nowrap;
      background: var(--mat-sys-surface-container-high);
      color: var(--mat-sys-on-surface);
    }

    .status-chip--progress {
      background: var(--mat-sys-secondary-container);
      color: var(--mat-sys-on-secondary-container);
    }

    .status-chip--good {
      background: var(--mat-sys-primary-container);
      color: var(--mat-sys-on-primary-container);
    }

    /* Paused or partial: nothing is broken, but someone should look. */
    .status-chip--attention {
      background: var(--mat-sys-tertiary-container);
      color: var(--mat-sys-on-tertiary-container);
    }

    .status-chip--failed {
      background: var(--mat-sys-error-container);
      color: var(--mat-sys-on-error-container);
    }

    .status-chip--closed {
      background: transparent;
      color: var(--mat-sys-on-surface-variant);
      box-shadow: inset 0 0 0 1px var(--mat-sys-outline-variant);
    }
  `,
})
export class StatusChip {
  readonly status = input<string | undefined>();

  protected readonly label = computed(() => statusLabel(this.status()));
  protected readonly group = computed(() => {
    switch (this.status()) {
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
  });
}
