import { cn } from 'cn';
import { ChevronLeftIcon, ChevronRightIcon } from 'lucide-react';
import { useId } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select';
import { t } from '@/i18n';

/** The page sizes every list offers. 50 is the default the backend uses when no limit is given. */
export const PAGE_SIZES = [25, 50, 100, 200] as const;

/** A gap in the page strip, drawn as an ellipsis. */
export const GAP = 'gap';
export type PageSlot = number | typeof GAP;

/**
 * The page numbers to draw: the first and last page are always reachable, the current one sits in a window of
 * neighbours, and the jumps in between become gaps (S3-21).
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

interface PagerProps {
  /** How many rows the list shows right now. */
  count: number;
  /** The page currently on screen, counted from 1. */
  page: number;
  pageSize: number;
  /** How many rows match in total, across every page. */
  total: number;
  busy?: boolean;
  /** What this pager pages through, for screen readers, e.g. "Leads". */
  label?: string;
  onPageChange: (page: number) => void;
  onPageSizeChange: (pageSize: number) => void;
}

/**
 * One pager for every list in the product (S3-17, numbered pages in S3-21). It says how many rows match in total,
 * which rows are on screen, and offers every page as a button, a box to jump to a page by number, and the page
 * size.
 *
 * <p>It is presentational: the page it sits on holds the state. The same component serves a list the backend pages
 * and one the page slices itself, which is why it takes the total rather than working it out.
 */
export function Pager({
  count,
  page,
  pageSize,
  total,
  busy = false,
  label,
  onPageChange,
  onPageSizeChange,
}: PagerProps) {
  const jumpId = useId();
  const sizeId = useId();
  const totalPages = Math.max(1, Math.ceil(total / Math.max(1, pageSize)));
  const from = (page - 1) * pageSize + 1;
  const to = from + count - 1;

  /** Reads the jump box and clears it, so the number that is shown is always the page you are on. */
  const jumpTo = (input: HTMLInputElement) => {
    const wanted = input.valueAsNumber;
    input.value = '';
    if (Number.isFinite(wanted) && wanted !== page) {
      onPageChange(Math.max(1, Math.min(Math.trunc(wanted), totalPages)));
    }
  };

  return (
    <nav
      aria-label={label ? t('Pagination for {label}', { label }) : t('Pagination')}
      className="flex flex-wrap items-center justify-end gap-3 py-2 text-sm text-muted-foreground"
    >
      {/* No live region: the page already announces its own notices, and two of them talk over each other. */}
      <span className="mr-auto">
        {total === 0 ? t('No entries') : t('{from}–{to} of {total}', { from, to, total })}
      </span>

      <div className="flex flex-wrap items-center gap-0.5">
        <Button
          variant="ghost"
          size="icon"
          aria-label={t('Previous page')}
          disabled={busy || page <= 1}
          onClick={() => onPageChange(page - 1)}
        >
          <ChevronLeftIcon />
        </Button>
        {pageSlots(page, totalPages).map((slot, index) =>
          slot === GAP ? (
            <span key={`gap-${index}`} aria-hidden="true" className="px-1">
              …
            </span>
          ) : (
            <Button
              key={slot}
              variant={slot === page ? 'secondary' : 'ghost'}
              className={cn('min-w-9 px-2', slot === page && 'font-semibold')}
              aria-label={t('Page {page}', { page: slot })}
              aria-current={slot === page ? 'page' : undefined}
              disabled={busy}
              onClick={() => onPageChange(slot)}
            >
              {slot}
            </Button>
          ),
        )}
        <Button
          variant="ghost"
          size="icon"
          aria-label={t('Next page')}
          disabled={busy || page >= totalPages}
          onClick={() => onPageChange(page + 1)}
        >
          <ChevronRightIcon />
        </Button>
      </div>

      {totalPages > 1 && (
        <div className="flex items-center gap-2">
          <Label htmlFor={jumpId} className="font-normal">
            {t('Go to page')}
          </Label>
          <Input
            id={jumpId}
            type="number"
            min={1}
            max={totalPages}
            disabled={busy}
            className="w-20"
            onKeyDown={(event) => {
              if (event.key === 'Enter') {
                jumpTo(event.currentTarget);
              }
            }}
            onBlur={(event) => jumpTo(event.currentTarget)}
          />
        </div>
      )}

      <div className="flex items-center gap-2">
        <Label htmlFor={sizeId} className="font-normal">
          {t('Per page')}
        </Label>
        <Select
          value={String(pageSize)}
          onValueChange={(size) => onPageSizeChange(Number(size))}
          disabled={busy}
        >
          <SelectTrigger id={sizeId} className="w-20">
            <SelectValue />
          </SelectTrigger>
          <SelectContent position="popper">
            {PAGE_SIZES.map((size) => (
              <SelectItem key={size} value={String(size)}>
                {size}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </div>
    </nav>
  );
}
