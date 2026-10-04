import { render, screen } from '@testing-library/react';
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
  const renderPager = (props: Partial<Parameters<typeof Pager>[0]> = {}) => {
    const onPageChange = vi.fn();
    const onPageSizeChange = vi.fn();
    render(
      <Pager
        count={50}
        page={1}
        pageSize={50}
        total={500}
        onPageChange={onPageChange}
        onPageSizeChange={onPageSizeChange}
        {...props}
      />,
    );
    return { onPageChange, onPageSizeChange };
  };

  it('says which rows are on screen and how many there are in total', () => {
    renderPager({ page: 3, pageSize: 25, count: 25, total: 240 });

    expect(screen.getByText(/51–75 of 240/)).toBeInTheDocument();
  });

  it('says so when the list is empty', () => {
    renderPager({ count: 0, total: 0 });

    expect(screen.getByText('No entries')).toBeInTheDocument();
  });

  it('offers the page numbers as buttons and marks the current one', async () => {
    const { onPageChange } = renderPager({ page: 1, pageSize: 25, count: 25, total: 100 });

    expect(screen.getByRole('button', { name: 'Page 1' })).toHaveAttribute('aria-current', 'page');
    await userEvent.click(screen.getByRole('button', { name: 'Page 3' }));

    expect(onPageChange).toHaveBeenCalledWith(3);
  });

  it('cannot go back from the first page or forward from the last', () => {
    renderPager({ page: 1, pageSize: 50, count: 50, total: 50 });

    expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Next page' })).toBeDisabled();
  });

  it('jumps to a typed page, pulled back into range, and clears the box', async () => {
    const { onPageChange } = renderPager({ page: 1, pageSize: 50, count: 50, total: 500 });
    const jump = screen.getByLabelText('Go to page');

    await userEvent.type(jump, '99{Enter}');

    expect(onPageChange).toHaveBeenCalledWith(10);
    expect(jump).toHaveValue(null);
  });

  it('names what it pages through for screen readers', () => {
    renderPager({ label: 'Leads' });

    expect(screen.getByRole('navigation', { name: 'Pagination for Leads' })).toBeInTheDocument();
  });
});
