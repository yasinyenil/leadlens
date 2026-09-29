import { computed, signal } from '@angular/core';

/** One page as every list endpoint of docs/10 returns it. */
export interface CursorPage<T> {
  items?: T[];
  nextCursor?: string | null;
}

/**
 * Walks a cursor-paged list back and forth (S3-17). Every list in the product pages this way, so the bookkeeping —
 * which cursor starts which page, whether there is a next one, which page is on screen — lives here once instead of
 * in each feature.
 *
 * <p>A cursor can only be followed forwards, so going back is remembering: the cursor that started each page visited
 * is kept, and "previous" replays it. That also means there is no total and no jumping to page seven, which is what
 * {@code app-pager} says out loud.
 */
export class CursorPages<T> {
  /** The cursor that starts each page; index 0 is the first page, which needs none. */
  private readonly cursors: (string | undefined)[] = [undefined];
  private readonly rows = signal<T[]>([]);
  private readonly current = signal(1);
  private readonly size = signal(50);
  private readonly next = signal<string | null>(null);
  private readonly loading = signal(false);
  private readonly failure = signal<string | null>(null);

  readonly items = this.rows.asReadonly();
  readonly page = this.current.asReadonly();
  readonly pageSize = this.size.asReadonly();
  readonly busy = this.loading.asReadonly();
  readonly error = this.failure.asReadonly();
  readonly hasNext = computed(() => this.next() !== null);
  readonly hasPrevious = computed(() => this.current() > 1);
  readonly isEmpty = computed(() => !this.loading() && this.rows().length === 0);

  /**
   * @param load fetches one page; the cursor is undefined for the first
   * @param whenFailed the message to show when a page cannot be loaded
   */
  constructor(
    private readonly load: (cursor: string | undefined, limit: number) => Promise<CursorPage<T>>,
    private readonly whenFailed: string,
  ) {}

  /** Loads the first page again, e.g. after the filters changed. */
  async reload(): Promise<void> {
    this.cursors.length = 1;
    await this.go(1);
  }

  async nextPage(): Promise<void> {
    if (this.hasNext()) {
      await this.go(this.current() + 1);
    }
  }

  async previousPage(): Promise<void> {
    if (this.hasPrevious()) {
      await this.go(this.current() - 1);
    }
  }

  async setPageSize(size: number): Promise<void> {
    if (size !== this.size()) {
      this.size.set(size);
      await this.reload();
    }
  }

  /** Drops everything, for a page that leaves its list behind (a campaign that is no longer selected). */
  clear(): void {
    this.cursors.length = 1;
    this.rows.set([]);
    this.current.set(1);
    this.next.set(null);
    this.failure.set(null);
  }

  private async go(page: number): Promise<void> {
    if (this.loading()) {
      return;
    }
    this.loading.set(true);
    this.failure.set(null);
    try {
      const result = await this.load(this.cursors[page - 1], this.size());
      this.rows.set(result.items ?? []);
      this.next.set(result.nextCursor ?? null);
      this.current.set(page);
      if (result.nextCursor) {
        this.cursors[page] = result.nextCursor;
      }
    } catch {
      this.failure.set(this.whenFailed);
    } finally {
      this.loading.set(false);
    }
  }
}
