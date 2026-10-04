import { describe, expect, it } from 'vitest';
import { keywordsChanged, termsOf, toKeywords } from './edit-dialog';

const loaded = [
  { term: 'Lager', kind: 'SEED', language: 'de', approved: true },
  { term: 'Logistik', kind: 'EXPANDED', language: 'de', approved: true },
  { term: 'Spedition', kind: 'EXPANDED', language: 'de', approved: false },
  { term: 'building=warehouse', kind: 'OSM_TAG', approved: true },
  { term: 'Solarium', kind: 'NEGATIVE', language: 'de', approved: true },
];

describe('campaign keywords in the edit dialog', () => {
  it('termsOf_showsOnlyApprovedTerms_withSuggestedOnesAmongTheSearchTerms', () => {
    expect(termsOf(loaded)).toEqual({
      terms: ['Lager', 'Logistik'],
      osmTags: ['building=warehouse'],
      negatives: ['Solarium'],
    });
  });

  it('keywordsChanged_untouchedLists_isFalse', () => {
    expect(keywordsChanged(loaded, termsOf(loaded))).toBe(false);
  });

  it('keywordsChanged_removedTerm_isTrue', () => {
    const edited = { ...termsOf(loaded), negatives: [] };

    expect(keywordsChanged(loaded, edited)).toBe(true);
  });

  it('toKeywords_termTheModelSuggested_keepsItsKindAndLanguage', () => {
    const edited = { ...termsOf(loaded), terms: ['Lager', 'Logistik', 'Spedition', 'Kühlhaus'] };

    expect(toKeywords(loaded, edited).filter((k) => k.kind !== 'OSM_TAG')).toEqual([
      { term: 'Lager', kind: 'SEED', language: 'de', approved: true },
      { term: 'Logistik', kind: 'EXPANDED', language: 'de', approved: true },
      // approving a suggestion does not turn it into something the operator typed
      { term: 'Spedition', kind: 'EXPANDED', language: 'de', approved: true },
      { term: 'Kühlhaus', kind: 'SEED', language: undefined, approved: true },
      { term: 'Solarium', kind: 'NEGATIVE', language: 'de', approved: true },
    ]);
  });
});
