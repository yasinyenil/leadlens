import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { statusLabel } from './lead-status';

/**
 * A lead's status as a small label (docs/11 status-chip, S3-01). The colour groups the pipeline into open (NEW),
 * in progress (QUALIFIED, CONTACTED), won and closed (LOST, DISQUALIFIED); the word always carries the meaning, so
 * the colour is never the only signal.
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

    .status-chip--won {
      background: var(--mat-sys-primary-container);
      color: var(--mat-sys-on-primary-container);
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
        return 'progress';
      case 'WON':
        return 'won';
      case 'LOST':
      case 'DISQUALIFIED':
        return 'closed';
      default:
        return 'open';
    }
  });
}
