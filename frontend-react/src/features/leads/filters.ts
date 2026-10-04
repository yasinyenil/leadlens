/** The filters of docs/10, as the page holds them once applied. Empty strings mean "not filtered". */
export interface LeadFilters {
  q: string;
  city: string;
  status: string;
  minScore: number | null;
  category: string;
  hasSignal: boolean;
  /** When the lead was first seen, as yyyy-MM-dd calendar days, both ends inclusive (S3-20). */
  seenFrom: string;
  seenTo: string;
}

export const NO_FILTERS: LeadFilters = {
  q: '',
  city: '',
  status: '',
  minScore: null,
  category: '',
  hasSignal: false,
  seenFrom: '',
  seenTo: '',
};

/** How the date filter is being asked: not at all, one exact day, or a range (S3-20). */
export type DateMode = '' | 'on' | 'range';

export function hasFilters(filters: LeadFilters): boolean {
  return (
    filters.q !== '' ||
    filters.city !== '' ||
    filters.status !== '' ||
    filters.minScore !== null ||
    filters.category !== '' ||
    filters.hasSignal ||
    filters.seenFrom !== '' ||
    filters.seenTo !== ''
  );
}

/**
 * The two days the backend is asked for. One exact day is the same day at both ends — that is all "on" means, so
 * there is no second code path for it. In a range either end may stay empty, which asks an open-ended one.
 */
export function dateRange(
  mode: DateMode,
  seenFrom: string,
  seenTo: string,
): { seenFrom: string; seenTo: string } {
  if (mode === 'on') {
    return { seenFrom, seenTo: seenFrom };
  }
  return mode === 'range' ? { seenFrom, seenTo } : { seenFrom: '', seenTo: '' };
}

/** The query parameters of the list, the map and the export: what is not filtered is not sent. */
export function toQuery(filters: LeadFilters) {
  return {
    q: filters.q || undefined,
    city: filters.city || undefined,
    status: filters.status || undefined,
    minScore: filters.minScore ?? undefined,
    category: filters.category || undefined,
    hasSignal: filters.hasSignal || undefined,
    seenFrom: filters.seenFrom || undefined,
    seenTo: filters.seenTo || undefined,
  };
}
