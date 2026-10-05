import type { Schemas } from '@/api/client';
import { CUSTOM } from './schedule';

type CampaignKeyword = Schemas['CampaignKeyword'];
type KeywordSuggestions = Schemas['KeywordSuggestions'];
type CreateCampaign = Schemas['CreateCampaign'];
export type Source = CreateCampaign['sources'][number];

/** The sources the wizard offers as checkboxes, in the order they are sent. */
export const PICKABLE_SOURCES = ['OSM', 'JOBSUCHE', 'WIKIDATA', 'PLACES'] as const;
export type PickableSource = (typeof PICKABLE_SOURCES)[number];

export interface KeywordsStep {
  name: string;
  description: string;
  /** What the campaign is sorted by in the list (S3-24). */
  types: string[];
  seeds: string[];
  osmTags: string[];
  approvedSynonyms: string[];
  approvedTags: string[];
  approvedNegatives: string[];
}

export interface RegionStep {
  type: 'ADMIN_AREA' | 'RADIUS';
  regionCode: string;
  latitude: string;
  longitude: string;
  radiusKm: number;
}

export interface CategoryRow {
  /** Stable across edits and removals, for React's list key. */
  key: number;
  code: string;
  label: string;
  description: string;
}

/** Tags ticked among the suggestions plus the ones typed. */
export function allOsmTags(keywords: KeywordsStep): string[] {
  return [...new Set([...keywords.osmTags, ...keywords.approvedTags])];
}

export function keywordsValid(keywords: KeywordsStep): boolean {
  const name = keywords.name.trim();
  return (
    name.length > 0 &&
    name.length <= 200 &&
    keywords.description.length <= 2000 &&
    keywords.seeds.length > 0
  );
}

const within = (text: string, min: number, max: number) => {
  const value = Number(text);
  return text.trim() !== '' && Number.isFinite(value) && value >= min && value <= max;
};

/** Only the fields of the chosen region type are required, as the backend checks (CampaignService). */
export function regionValid(region: RegionStep): boolean {
  return region.type === 'RADIUS'
    ? within(region.latitude, -90, 90) && within(region.longitude, -180, 180)
    : region.regionCode !== '';
}

/**
 * Checked on the sources step rather than the keywords step because it depends on the source: OpenStreetMap is
 * searched by tag (the Overpass connector refuses a run without one), Jobsuche and Wikidata by the search terms.
 */
export function sourcesError(
  sources: Record<PickableSource, boolean>,
  keywords: KeywordsStep,
): 'required' | 'osmTagRequired' | null {
  if (!PICKABLE_SOURCES.some((source) => sources[source])) {
    return 'required';
  }
  return sources.OSM && allOsmTags(keywords).length === 0 ? 'osmTagRequired' : null;
}

export function categoriesValid(categories: CategoryRow[]): boolean {
  return categories.every((row) => {
    const label = row.label.trim();
    const description = row.description.trim();
    return (
      label.length > 0 && label.length <= 80 && description.length > 0 && description.length <= 500
    );
  });
}

/** A row without a code gets its label as code; the backend turns either into UPPER_SNAKE_CASE. */
export function toCategories(categories: CategoryRow[]): Schemas['TaxonomyCategory'][] {
  return categories.map(({ code, label, description }) => ({
    code: code.trim() || label.trim(),
    label: label.trim(),
    description: description.trim(),
  }));
}

export function toCreateCampaign(
  keywords: KeywordsStep,
  region: RegionStep,
  sources: Record<PickableSource, boolean>,
  schedule: { preset: string; cron: string },
): CreateCampaign {
  const scheduleCron = (schedule.preset === CUSTOM ? schedule.cron : schedule.preset).trim();
  const base = {
    name: keywords.name.trim(),
    description: keywords.description.trim() || undefined,
    types: keywords.types,
    sources: PICKABLE_SOURCES.filter((source) => sources[source]) as Source[],
    scheduleCron: scheduleCron || undefined,
  };
  return region.type === 'RADIUS'
    ? {
        ...base,
        regionType: 'RADIUS',
        centerLatitude: Number(region.latitude),
        centerLongitude: Number(region.longitude),
        radiusKm: region.radiusKm,
      }
    : { ...base, regionType: 'ADMIN_AREA', regionCode: region.regionCode };
}

/**
 * What the operator typed is saved as approved, because they typed it themselves; a suggestion is approved only
 * when its chip is ticked, and the unticked ones are kept as not approved (docs/09 §3: nothing reaches a source
 * without a human having ticked it).
 */
export function toKeywords(
  keywords: KeywordsStep,
  suggested: KeywordSuggestions | null,
): CampaignKeyword[] {
  const result: CampaignKeyword[] = [
    ...keywords.seeds.map((term) => ({ term, kind: 'SEED', language: 'de', approved: true })),
    ...keywords.osmTags.map((term) => ({ term, kind: 'OSM_TAG', approved: true })),
  ];
  const typed = new Set(result.map((k) => `${k.kind}:${k.term}`));
  const add = (term: string, kind: string, approved: boolean, language?: string) => {
    if (!typed.has(`${kind}:${term}`)) {
      result.push({ term, kind, approved, ...(language ? { language } : {}) });
    }
  };
  for (const term of suggested?.synonyms ?? []) {
    add(term, 'EXPANDED', keywords.approvedSynonyms.includes(term), 'de');
  }
  for (const { tag } of suggested?.osmTags ?? []) {
    if (tag) {
      add(tag, 'OSM_TAG', keywords.approvedTags.includes(tag));
    }
  }
  for (const term of suggested?.negatives ?? []) {
    add(term, 'NEGATIVE', keywords.approvedNegatives.includes(term), 'de');
  }
  return result;
}
