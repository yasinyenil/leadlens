import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatFormFieldModule } from '@angular/material/form-field';

/** The page sizes every list offers. 50 is the default the backend uses when no limit is given. */
export const PAGE_SIZES = [25, 50, 100, 200] as const;

/** A gap in the page strip, drawn as an ellipsis. */
export const GAP = 'gap';
export type PageSlot = number | typeof GAP;

/**
 * The page numbers to draw: the first and last page are always reachable, the current one sits in a window of
 * neighbours, and the jumps in between become gaps (S3-21).
 *
 * <p>Exported because it is the only part of this component worth testing on its own — the alternative is asserting
 * on rendered buttons for every shape of list.
 *
 * @param slots how many numbers to show at most; below 5 there is no room for two gaps, so it is raised to 5
 */
export function pageSlots(page: number, totalPages: number, slots = 7): PageSlot[] {
  const room = Math.max(5, slots);
  if (totalPages <= room) {
    return Array.from({ length: totalPages }, (_, index) => index + 1);
  }
  // Two of the slots are the first and last page, two more are the gaps that can replace their neighbours.
  const window = room - 4;
  const half = Math.floor(window / 2);
  let from = Math.min(Math.max(page - half, 2), totalPages - window);
  let to = from + window - 1;
  // Against the ends there is no gap to draw, so the window grows into the space the gap would have taken.
  if (from <= 3) {
    from = 2;
    to = from + window;
  }
  if (to >= totalPages - 2) {
    to = totalPages - 1;
    from = to - window;
  }

  const result: PageSlot[] = [1];
  if (from > 2) {
    result.push(GAP);
  }
  for (let candidate = from; candidate <= to; candidate++) {
    result.push(candidate);
  }
  if (to < totalPages - 1) {
    result.push(GAP);
  }
  result.push(totalPages);
  return result;
}

/**
 * One pager for every list in the product (S3-17, numbered pages in S3-21). It says how many rows match in total,
 * which rows are on screen, and offers every page as a button, a box to jump to a page by number, and the page
 * size.
 *
 * <p>It is presentational: the page it sits on holds the state and answers {@link pageChange}. The same component
 * serves a list the backend pages and one the page slices itself, which is why it takes the total rather than
 * working it out. Lists show it above and below the table, so a long table needs no scrolling to change page.
 */
@Component({
  selector: 'app-pager',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MatButtonModule, MatIconModule, MatSelectModule, MatFormFieldModule, MatInputModule],
  template: `
    <nav class="pager" [attr.aria-label]="ariaLabel()">
      <!-- No live region: the page already announces its own notices, and two of them talk over each other. -->
      <span class="pager-range">
        @if (total() === 0) {
          <ng-container i18n>No entries</ng-container>
        } @else {
          <ng-container i18n>{{ from() }}–{{ to() }} of {{ total() }}</ng-container>
        }
      </span>

      <div class="pager-pages">
        <button
          matIconButton
          type="button"
          aria-label="Previous page"
          i18n-aria-label
          [disabled]="busy() || page() <= 1"
          (click)="pageChange.emit(page() - 1)"
        >
          <mat-icon>chevron_left</mat-icon>
        </button>

        @for (slot of slots(); track $index) {
          @if (slot === gap) {
            <span class="pager-gap" aria-hidden="true">…</span>
          } @else {
            <!-- One button, not one per variant: matButton is matched when the template is compiled, so the
                 current page is marked with a class rather than by swapping the variant. -->
            <button
              matButton="text"
              class="pager-number"
              [class.is-current]="slot === page()"
              type="button"
              [attr.aria-label]="pageLabel(slot)"
              [attr.aria-current]="slot === page() ? 'page' : null"
              [disabled]="busy()"
              (click)="pageChange.emit(slot)"
            >
              {{ slot }}
            </button>
          }
        }

        <button
          matIconButton
          type="button"
          aria-label="Next page"
          i18n-aria-label
          [disabled]="busy() || page() >= totalPages()"
          (click)="pageChange.emit(page() + 1)"
        >
          <mat-icon>chevron_right</mat-icon>
        </button>
      </div>

      @if (totalPages() > 1) {
        <mat-form-field class="pager-jump" subscriptSizing="dynamic">
          <mat-label i18n>Go to page</mat-label>
          <input
            matInput
            #jump
            type="number"
            min="1"
            [max]="totalPages()"
            [disabled]="busy()"
            (keydown.enter)="jumpTo(jump)"
            (blur)="jumpTo(jump)"
          />
        </mat-form-field>
      }

      <mat-form-field class="pager-size" subscriptSizing="dynamic">
        <mat-label i18n>Per page</mat-label>
        <mat-select [value]="pageSize()" (valueChange)="pageSizeChange.emit($event)" [disabled]="busy()">
          @for (size of sizes; track size) {
            <mat-option [value]="size">{{ size }}</mat-option>
          }
        </mat-select>
      </mat-form-field>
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

    .pager-pages {
      display: flex;
      align-items: center;
      gap: 0.125rem;
      flex-wrap: wrap;
    }

    .pager-number {
      min-width: 2.25rem;
      padding: 0 0.5rem;
    }

    .pager-number.is-current {
      background: var(--mat-sys-secondary-container);
      color: var(--mat-sys-on-secondary-container);
      font-weight: 600;
    }

    .pager-gap {
      padding: 0 0.25rem;
    }

    .pager-jump {
      width: 6.5rem;
    }

    .pager-size {
      width: 7rem;
    }
  `,
})
export class Pager {
  /** How many rows the list shows right now. */
  readonly count = input.required<number>();
  /** The page currently on screen, counted from 1. */
  readonly page = input.required<number>();
  readonly pageSize = input.required<number>();
  /** How many rows match in total, across every page. */
  readonly total = input.required<number>();
  readonly busy = input(false);
  /** What this pager pages through, for screen readers, e.g. "Leads". */
  readonly label = input<string>('');

  /** The page the user asked for, counted from 1. */
  readonly pageChange = output<number>();
  readonly pageSizeChange = output<number>();

  protected readonly sizes = PAGE_SIZES;
  protected readonly gap = GAP;

  protected readonly totalPages = computed(() => Math.max(1, Math.ceil(this.total() / Math.max(1, this.pageSize()))));
  protected readonly slots = computed(() => pageSlots(this.page(), this.totalPages()));
  protected readonly from = computed(() => (this.page() - 1) * this.pageSize() + 1);
  protected readonly to = computed(() => this.from() + this.count() - 1);
  protected readonly ariaLabel = computed(() =>
    this.label() ? $localize`Pagination for ${this.label()}` : $localize`Pagination`,
  );

  protected pageLabel(page: number): string {
    return $localize`Page ${page}`;
  }

  /** Reads the jump box and clears it, so the number that is shown is always the page you are on. */
  protected jumpTo(input: HTMLInputElement): void {
    const wanted = input.valueAsNumber;
    input.value = '';
    if (Number.isFinite(wanted) && wanted !== this.page()) {
      this.pageChange.emit(Math.max(1, Math.min(Math.trunc(wanted), this.totalPages())));
    }
  }
}
