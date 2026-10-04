import { computed, signal } from '@angular/core';

/** One page as every list endpoint of docs/10 returns it. */
export interface ListPage<T> {
  items?: T[];
  page?: number;
  pageSize?: number;
  total?: number;
  totalPages?: number;
}

/**
 * Holds which page of a list is on screen (S3-21). Every list in the product pages the same way, so the
 * bookkeeping — the page number, the page size, how many rows match in total — lives here once instead of in each
 * feature.
 *
 * <p>Pages are numbered, so any page can be asked for directly. That is the whole reason the backend moved from a
 * cursor to an offset: a cursor can only be followed forwards and cannot count what it has not walked, which left
 * the UI unable to show page numbers or a total.
 */
export class ListPages<T> {
  private readonly rows = signal<T[]>([]);
  private readonly current = signal(1);
  private readonly size = signal(50);
  private readonly count = signal(0);
  private readonly loading = signal(false);
  private readonly failure = signal<string | null>(null);

  readonly items = this.rows.asReadonly();
  readonly page = this.current.asReadonly();
  readonly pageSize = this.size.asReadonly();
  readonly total = this.count.asReadonly();
  readonly busy = this.loading.asReadonly();
  readonly error = this.failure.asReadonly();
  readonly totalPages = computed(() => Math.max(1, Math.ceil(this.total() / this.pageSize())));
  readonly isEmpty = computed(() => !this.loading() && this.rows().length === 0);

  /**
   * @param load fetches one page, counted from 1
   * @param whenFailed the message to show when a page cannot be loaded
   */
  constructor(
    private readonly load: (page: number, limit: number) => Promise<ListPage<T>>,
    private readonly whenFailed: string,
  ) {}

  /** Loads the first page again, e.g. after the filters changed. */
  async reload(): Promise<void> {
    await this.goTo(1);
  }

  /**
   * Loads a page. Out-of-range numbers are pulled back into range rather than refused: the page number comes from
   * a text field the user types into, and jumping to the last page is a friendlier answer than an error.
   */
  async goTo(page: number): Promise<void> {
    if (this.loading()) {
      return;
    }
    const wanted = Number.isFinite(page) ? Math.max(1, Math.min(Math.trunc(page), this.totalPages())) : 1;
    this.loading.set(true);
    this.failure.set(null);
    try {
      const result = await this.load(wanted, this.size());
      this.rows.set(result.items ?? []);
      this.count.set(result.total ?? 0);
      this.current.set(result.page ?? wanted);
    } catch {
      this.failure.set(this.whenFailed);
    } finally {
      this.loading.set(false);
    }
  }

  /**
   * Reads the page on screen again without the busy state, for a list that keeps itself up to date while
   * something is running (S3-23). A refresh that fails leaves what is shown: the next one tries again.
   */
  async refresh(): Promise<void> {
    if (this.loading()) {
      return;
    }
    try {
      const result = await this.load(this.current(), this.size());
      this.rows.set(result.items ?? []);
      this.count.set(result.total ?? 0);
    } catch {
      // ignored on purpose
    }
  }

  async setPageSize(size: number): Promise<void> {
    if (size !== this.size()) {
      this.size.set(size);
      // Back to the first page: page 7 of 50-row pages is somewhere else entirely once pages hold 200 rows.
      await this.goTo(1);
    }
  }

  /** Drops everything, for a page that leaves its list behind (a campaign that is no longer selected). */
  clear(): void {
    this.rows.set([]);
    this.current.set(1);
    this.count.set(0);
    this.failure.set(null);
  }
}
