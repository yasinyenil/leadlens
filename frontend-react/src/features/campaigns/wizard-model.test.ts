import { describe, expect, it } from 'vitest';
import {
  type KeywordsStep,
  categoriesValid,
  keywordsValid,
  regionValid,
  sourcesError,
  toCategories,
  toCreateCampaign,
  toKeywords,
} from './wizard-model';

const keywords = (change: Partial<KeywordsStep> = {}): KeywordsStep => ({
  name: 'Warehouses NRW',
  description: '',
  types: [],
  seeds: ['Lager'],
  osmTags: ['building=warehouse'],
  approvedSynonyms: [],
  approvedTags: [],
  approvedNegatives: [],
  ...change,
});
const noSources = { OSM: false, JOBSUCHE: false, WIKIDATA: false, PLACES: false };
const adminArea = {
  type: 'ADMIN_AREA' as const,
  regionCode: 'DE-NW',
  latitude: '',
  longitude: '',
  radiusKm: 25,
};

describe('wizard steps', () => {
  it('keywordsValid_noNameOrNoSeed_isInvalid', () => {
    expect(keywordsValid(keywords())).toBe(true);
    expect(keywordsValid(keywords({ name: '  ' }))).toBe(false);
    expect(keywordsValid(keywords({ seeds: [] }))).toBe(false);
  });

  it('regionValid_requiresOnlyTheFieldsOfTheChosenType', () => {
    expect(regionValid(adminArea)).toBe(true);
    expect(regionValid({ ...adminArea, regionCode: '' })).toBe(false);
    expect(regionValid({ ...adminArea, type: 'RADIUS' })).toBe(false);
    expect(regionValid({ ...adminArea, type: 'RADIUS', latitude: '51.3', longitude: '6.5' })).toBe(
      true,
    );
    expect(regionValid({ ...adminArea, type: 'RADIUS', latitude: '91', longitude: '6.5' })).toBe(
      false,
    );
  });

  it('sourcesError_osmWithoutAnyTag_asksForATag', () => {
    expect(sourcesError(noSources, keywords())).toBe('required');
    expect(sourcesError({ ...noSources, OSM: true }, keywords({ osmTags: [] }))).toBe(
      'osmTagRequired',
    );
    // a tag ticked among the suggestions counts as much as a typed one
    expect(
      sourcesError(
        { ...noSources, OSM: true },
        keywords({ osmTags: [], approvedTags: ['shop=farm'] }),
      ),
    ).toBeNull();
    expect(sourcesError({ ...noSources, JOBSUCHE: true }, keywords({ osmTags: [] }))).toBeNull();
  });

  it('categoriesValid_rowWithoutDescription_isInvalid', () => {
    expect(categoriesValid([])).toBe(true);
    expect(categoriesValid([{ key: 1, code: '', label: 'Cold storage', description: ' ' }])).toBe(
      false,
    );
  });
});

describe('what the wizard sends', () => {
  it('toCreateCampaign_adminArea_sendsTheRegionCodeAndNoCentre', () => {
    expect(
      toCreateCampaign(
        keywords({ name: ' Warehouses NRW ', types: ['Logistik', 'NRW'] }),
        adminArea,
        { ...noSources, OSM: true, WIKIDATA: true },
        { preset: '0 2 * * *', cron: '' },
      ),
    ).toEqual({
      name: 'Warehouses NRW',
      description: undefined,
      types: ['Logistik', 'NRW'],
      sources: ['OSM', 'WIKIDATA'],
      scheduleCron: '0 2 * * *',
      regionType: 'ADMIN_AREA',
      regionCode: 'DE-NW',
    });
  });

  it('toCreateCampaign_radiusWithCustomCron_sendsTheCentreAndTheTypedCron', () => {
    const campaign = toCreateCampaign(
      keywords(),
      { ...adminArea, type: 'RADIUS', latitude: '51.3', longitude: '6.5', radiusKm: 40 },
      { ...noSources, OSM: true },
      { preset: 'custom', cron: ' 15 4 * * 2 ' },
    );

    expect(campaign).toMatchObject({
      regionType: 'RADIUS',
      centerLatitude: 51.3,
      centerLongitude: 6.5,
      radiusKm: 40,
      scheduleCron: '15 4 * * 2',
    });
    expect(campaign.regionCode).toBeUndefined();
  });

  it('toKeywords_suggestions_areApprovedOnlyWhenTicked', () => {
    const result = toKeywords(keywords({ approvedSynonyms: ['Logistik'], approvedNegatives: [] }), {
      synonyms: ['Logistik', 'Spedition'],
      osmTags: [{ tag: 'building=warehouse' }, { tag: 'industrial=logistics' }],
      negatives: ['Solarium'],
    });

    expect(result).toEqual([
      { term: 'Lager', kind: 'SEED', language: 'de', approved: true },
      { term: 'building=warehouse', kind: 'OSM_TAG', approved: true },
      { term: 'Logistik', kind: 'EXPANDED', approved: true, language: 'de' },
      { term: 'Spedition', kind: 'EXPANDED', approved: false, language: 'de' },
      // the typed tag is not repeated as a suggestion
      { term: 'industrial=logistics', kind: 'OSM_TAG', approved: false },
      { term: 'Solarium', kind: 'NEGATIVE', approved: false, language: 'de' },
    ]);
  });

  it('toCategories_rowWithoutCode_usesItsLabelAsCode', () => {
    expect(
      toCategories([{ key: 1, code: '', label: ' Cold storage ', description: ' Chilled goods ' }]),
    ).toEqual([{ code: 'Cold storage', label: 'Cold storage', description: 'Chilled goods' }]);
  });
});
