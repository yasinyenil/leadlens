import { describe, expect, it } from 'vitest';
import { markerClass } from './marker-style';

describe('Marker colour', () => {
  it('leaves an unscored lead without a colour class', () => {
    // every lead scores 0 until S2-06, and grey means "we do not know", not "we looked and it is bad"
    expect(markerClass(0)).toBe('');
  });

  it('colours by band', () => {
    expect(markerClass(10)).toBe('lead-marker--low');
    expect(markerClass(40)).toBe('lead-marker--mid');
    expect(markerClass(69)).toBe('lead-marker--mid');
    expect(markerClass(70)).toBe('lead-marker--high');
    expect(markerClass(100)).toBe('lead-marker--high');
  });
});
