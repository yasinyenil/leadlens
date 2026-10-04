import { describe, expect, it, vi } from 'vitest';
import { ListPages } from './list-pages';

/** A backend that answers with whatever page was asked for, out of 240 rows. */
const backend = (total = 240) =>
  vi.fn(async (page: number, limit: number) => ({
    items: Array.from({ length: Math.max(0, Math.min(limit, total - (page - 1) * limit)) }, (_, i) => i),
    page,
    pageSize: limit,
    total,
  }));

describe('ListPages', () => {
  it('starts on the first page and keeps the total the backend reports', async () => {
    const pages = new ListPages(backend(), 'failed');

    await pages.reload();

    expect(pages.page()).toBe(1);
    expect(pages.total()).toBe(240);
    expect(pages.totalPages()).toBe(5);
    expect(pages.items()).toHaveLength(50);
  });

  it('asks the backend for the page it was sent to', async () => {
    const load = backend();
    const pages = new ListPages(load, 'failed');
    await pages.reload();

    await pages.goTo(4);

    expect(load).toHaveBeenLastCalledWith(4, 50);
    expect(pages.page()).toBe(4);
  });

  it('pulls a page beyond the last one back to the last page', async () => {
    const load = backend();
    const pages = new ListPages(load, 'failed');
    await pages.reload();

    await pages.goTo(99);

    expect(load).toHaveBeenLastCalledWith(5, 50);
  });

  it('reads a page below one as the first page', async () => {
    const load = backend();
    const pages = new ListPages(load, 'failed');
    await pages.reload();

    await pages.goTo(0);

    expect(load).toHaveBeenLastCalledWith(1, 50);
  });

  it('goes back to the first page when the page size changes', async () => {
    const load = backend();
    const pages = new ListPages(load, 'failed');
    await pages.reload();
    await pages.goTo(4);

    await pages.setPageSize(100);

    expect(load).toHaveBeenLastCalledWith(1, 100);
    expect(pages.totalPages()).toBe(3);
  });

  it('refreshes the page on screen without the busy state and keeps the rows when that fails', async () => {
    let rows = ['a'];
    let fail = false;
    const pages = new ListPages<string>(
      () => (fail ? Promise.reject(new Error('down')) : Promise.resolve({ items: rows, total: rows.length })),
      'failed',
    );
    await pages.reload();

    rows = ['a', 'b'];
    const refreshing = pages.refresh();
    expect(pages.busy()).toBe(false);
    await refreshing;
    expect(pages.items()).toEqual(['a', 'b']);

    fail = true;
    await pages.refresh();
    expect(pages.items()).toEqual(['a', 'b']);
    expect(pages.error()).toBeNull();
  });

  it('shows the message when a page cannot be loaded', async () => {
    const pages = new ListPages(async () => {
      throw new Error('offline');
    }, 'The leads could not be loaded.');

    await pages.reload();

    expect(pages.error()).toBe('The leads could not be loaded.');
    expect(pages.busy()).toBe(false);
  });

  it('is empty, not page two of nothing, when the list has no rows', async () => {
    const pages = new ListPages(backend(0), 'failed');

    await pages.reload();

    expect(pages.isEmpty()).toBe(true);
    expect(pages.totalPages()).toBe(1);
  });
});
