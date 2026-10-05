import { describe, expect, it } from 'vitest';
import { MAX_TYPES, cleanType, typeOptions, withTypedType } from './campaign-types';

describe('campaign types (S3-24)', () => {
  it('cleanType_untidyText_isTrimmedWithSingleSpaces', () => {
    expect(cleanType('  Erneuerbare   Energien ')).toBe('Erneuerbare Energien');
  });

  it('withTypedType_newName_isAdded', () => {
    expect(withTypedType(['Wind'], ['Wind', 'Solar'], ' Wasserstoff ')).toEqual([
      'Wind',
      'Wasserstoff',
    ]);
  });

  it('withTypedType_nameThatExistsInAnotherSpelling_picksTheExistingType', () => {
    expect(withTypedType([], ['Windenergie'], 'windenergie')).toEqual(['Windenergie']);
  });

  it('withTypedType_nameThatIsChosenAlreadyOrBlank_changesNothing', () => {
    expect(withTypedType(['Wind'], ['Wind'], 'WIND')).toEqual(['Wind']);
    expect(withTypedType(['Wind'], ['Wind'], '   ')).toEqual(['Wind']);
  });

  it('withTypedType_campaignThatIsFull_isRefused', () => {
    const full = Array.from({ length: MAX_TYPES }, (_, i) => `Type ${i}`);

    expect(withTypedType(full, [], 'One more')).toBeNull();
  });

  it('typeOptions_typeAddedHere_isOfferedNextToTheExistingOnes', () => {
    expect(typeOptions(['Wind', 'Bayern'], ['wind', 'Solar'])).toEqual(['Bayern', 'Solar', 'Wind']);
  });
});
