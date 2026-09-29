import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { Pager } from './pager';

describe('Pager', () => {
  const renderPager = async (inputs: Partial<Record<string, unknown>> = {}) => {
    const next = vi.fn();
    const previous = vi.fn();
    const pageSizeChange = vi.fn();
    await render(Pager, {
      inputs: { count: 50, page: 1, pageSize: 50, hasNext: true, hasPrevious: false, ...inputs },
      on: { next, previous, pageSizeChange },
    });
    return { next, previous, pageSizeChange };
  };

  it('says which rows are on screen', async () => {
    await renderPager({ page: 3, pageSize: 25, count: 25 });

    // a cursor cannot count what it has not walked, so the total is "many"
    expect(screen.getByText(/51–75 of many/)).toBeTruthy();
  });

  it('shows the total when the backend knows it', async () => {
    await renderPager({ page: 1, pageSize: 25, count: 10, total: 10 });

    expect(screen.getByText(/1–10 of 10/)).toBeTruthy();
  });

  it('says so when the list is empty', async () => {
    await renderPager({ count: 0, hasNext: false });

    expect(screen.getByText('No entries')).toBeTruthy();
  });

  it('walks forwards and backwards', async () => {
    const { next, previous } = await renderPager({ page: 2, hasPrevious: true });

    await userEvent.click(screen.getByRole('button', { name: 'Next page' }));
    await userEvent.click(screen.getByRole('button', { name: 'Previous page' }));

    expect(next).toHaveBeenCalledTimes(1);
    expect(previous).toHaveBeenCalledTimes(1);
  });

  it('offers no way back from the first page and none forward from the last', async () => {
    await renderPager({ page: 1, hasPrevious: false, hasNext: false });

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
    await renderPager({ busy: true, hasNext: true, hasPrevious: true });

    expect(screen.getByRole('button', { name: 'Next page' })).toHaveProperty('disabled', true);
  });
});
