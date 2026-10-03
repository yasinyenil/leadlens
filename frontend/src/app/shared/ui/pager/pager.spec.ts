import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { GAP, Pager, pageSlots } from './pager';

describe('pageSlots', () => {
  it('lists every page when they all fit', () => {
    expect(pageSlots(1, 5)).toEqual([1, 2, 3, 4, 5]);
  });

  it('keeps the first and the last page reachable and puts a gap in between', () => {
    expect(pageSlots(10, 20)).toEqual([1, GAP, 9, 10, 11, GAP, 20]);
  });

  it('grows the window instead of drawing a gap next to the first page', () => {
    expect(pageSlots(2, 20)).toEqual([1, 2, 3, 4, 5, GAP, 20]);
  });

  it('grows the window instead of drawing a gap next to the last page', () => {
    expect(pageSlots(20, 20)).toEqual([1, GAP, 16, 17, 18, 19, 20]);
  });

  it('never shows more slots than it was given room for', () => {
    for (let page = 1; page <= 40; page++) {
      expect(pageSlots(page, 40).length).toBeLessThanOrEqual(7);
    }
  });
});

describe('Pager', () => {
  const renderPager = async (inputs: Partial<Record<string, unknown>> = {}) => {
    const pageChange = vi.fn();
    const pageSizeChange = vi.fn();
    await render(Pager, {
      inputs: { count: 50, page: 1, pageSize: 50, total: 500, ...inputs },
      on: { pageChange, pageSizeChange },
    });
    return { pageChange, pageSizeChange };
  };

  it('says which rows are on screen and how many there are in total', async () => {
    await renderPager({ page: 3, pageSize: 25, count: 25, total: 240 });

    expect(screen.getByText(/51–75 of 240/)).toBeTruthy();
  });

  it('says so when the list is empty', async () => {
    await renderPager({ count: 0, total: 0 });

    expect(screen.getByText('No entries')).toBeTruthy();
  });

  it('offers the page numbers as buttons', async () => {
    const { pageChange } = await renderPager({ page: 1, pageSize: 25, count: 25, total: 100 });

    await userEvent.click(screen.getByRole('button', { name: 'Page 3' }));

    expect(pageChange).toHaveBeenCalledWith(3);
  });

  it('marks the page on screen as the current one', async () => {
    await renderPager({ page: 2, pageSize: 25, count: 25, total: 100 });

    expect(screen.getByRole('button', { name: 'Page 2' }).getAttribute('aria-current')).toBe('page');
  });

  it('walks forwards and backwards', async () => {
    const { pageChange } = await renderPager({ page: 2, pageSize: 25, count: 25, total: 100 });

    await userEvent.click(screen.getByRole('button', { name: 'Next page' }));
    await userEvent.click(screen.getByRole('button', { name: 'Previous page' }));

    expect(pageChange).toHaveBeenNthCalledWith(1, 3);
    expect(pageChange).toHaveBeenNthCalledWith(2, 1);
  });

  it('jumps to a page typed into the box', async () => {
    const { pageChange } = await renderPager({ page: 1, pageSize: 25, count: 25, total: 500 });

    await userEvent.type(screen.getByRole('spinbutton', { name: /go to page/i }), '14{Enter}');

    expect(pageChange).toHaveBeenCalledWith(14);
  });

  it('pulls a page number beyond the last page back to the last page', async () => {
    const { pageChange } = await renderPager({ page: 1, pageSize: 25, count: 25, total: 100 });

    await userEvent.type(screen.getByRole('spinbutton', { name: /go to page/i }), '99{Enter}');

    expect(pageChange).toHaveBeenCalledWith(4);
  });

  it('offers no jump box when there is only one page', async () => {
    await renderPager({ page: 1, pageSize: 50, count: 3, total: 3 });

    expect(screen.queryByRole('spinbutton', { name: /go to page/i })).toBeNull();
  });

  it('offers no way back from the first page and none forward from the last', async () => {
    await renderPager({ page: 1, pageSize: 50, count: 10, total: 10 });

    expect(screen.getByRole('button', { name: 'Previous page' })).toHaveProperty('disabled', true);
    expect(screen.getByRole('button', { name: 'Next page' })).toHaveProperty('disabled', true);
  });

  it('reports a new page size', async () => {
    const { pageSizeChange } = await renderPager();

    await userEvent.click(screen.getByRole('combobox', { name: /per page/i }));
    await userEvent.click(screen.getByRole('option', { name: '100' }));

    expect(pageSizeChange).toHaveBeenCalledWith(100);
  });

  it('is quiet while a page is loading', async () => {
    await renderPager({ busy: true, page: 2, pageSize: 25, count: 25, total: 100 });

    expect(screen.getByRole('button', { name: 'Next page' })).toHaveProperty('disabled', true);
    expect(screen.getByRole('button', { name: 'Page 3' })).toHaveProperty('disabled', true);
  });
});
