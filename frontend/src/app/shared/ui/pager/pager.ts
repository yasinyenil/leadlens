import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatSelectModule } from '@angular/material/select';
import { MatFormFieldModule } from '@angular/material/form-field';

/** The page sizes every list offers. 50 is the default the backend uses when no limit is given. */
export const PAGE_SIZES = [25, 50, 100, 200] as const;

/**
 * One pager for every list in the product (S3-17). The lists are paged by cursor (docs/10), so there is no page
 * number to jump to: this walks forwards and backwards a page at a time, which is what a cursor can do honestly,
 * and says which rows are on screen.
 *
 * <p>It is presentational: the page it sits on keeps the cursors and answers {@link next} and {@link previous}. The
 * same component also serves a list the backend returns in one piece, where the page simply slices the array.
 */
@Component({
  selector: 'app-pager',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MatButtonModule, MatIconModule, MatSelectModule, MatFormFieldModule],
  template: `
    <nav class="pager" [attr.aria-label]="ariaLabel()">
      <!-- No live region: the page already announces its own notices, and two of them talk over each other. -->
      <span class="pager-range">
        @if (count() === 0) {
          <ng-container i18n>No entries</ng-container>
        } @else {
          <ng-container i18n>{{ from() }}–{{ to() }} of {{ totalLabel() }}</ng-container>
        }
      </span>
      <mat-form-field class="pager-size" subscriptSizing="dynamic">
        <mat-label i18n>Per page</mat-label>
        <mat-select
          [value]="pageSize()"
          (valueChange)="pageSizeChange.emit($event)"
          [disabled]="busy()"
        >
          @for (size of sizes; track size) {
            <mat-option [value]="size">{{ size }}</mat-option>
          }
        </mat-select>
      </mat-form-field>
      <button
        matIconButton
        type="button"
        aria-label="Previous page"
        i18n-aria-label
        [disabled]="busy() || !hasPrevious()"
        (click)="previous.emit()"
      >
        <mat-icon>chevron_left</mat-icon>
      </button>
      <span class="pager-page" i18n>Page {{ page() }}</span>
      <button
        matIconButton
        type="button"
        aria-label="Next page"
        i18n-aria-label
        [disabled]="busy() || !hasNext()"
        (click)="next.emit()"
      >
        <mat-icon>chevron_right</mat-icon>
      </button>
    </nav>
  `,
  styles: `
    .pager {
      display: flex;
      align-items: center;
      justify-content: flex-end;
      gap: 0.75rem;
      flex-wrap: wrap;
      padding: 0.5rem 0;
      color: var(--mat-sys-on-surface-variant);
      font: var(--mat-sys-body-small);
    }

    .pager-range {
      margin-right: auto;
    }

    .pager-size {
      width: 7rem;
    }

    .pager-page {
      white-space: nowrap;
    }
  `,
})
export class Pager {
  /** How many rows the list shows right now. */
  readonly count = input.required<number>();
  /** The page currently on screen, counted from 1. */
  readonly page = input.required<number>();
  readonly pageSize = input.required<number>();
  readonly hasNext = input(false);
  readonly hasPrevious = input(false);
  readonly busy = input(false);
  /** The total number of rows when the backend knows it; a cursor-paged list does not. */
  readonly total = input<number | null>(null);
  /** What this pager pages through, for screen readers, e.g. "Leads". */
  readonly label = input<string>('');

  readonly next = output<void>();
  readonly previous = output<void>();
  readonly pageSizeChange = output<number>();

  protected readonly sizes = PAGE_SIZES;

  protected readonly from = computed(() => (this.page() - 1) * this.pageSize() + 1);
  protected readonly to = computed(() => this.from() + this.count() - 1);
  /** Without a total, "of many" is the honest answer: a cursor cannot count what it has not walked. */
  protected readonly totalLabel = computed(() => this.total() ?? $localize`many`);
  protected readonly ariaLabel = computed(() =>
    this.label() ? $localize`Pagination for ${this.label()}` : $localize`Pagination`,
  );
}
