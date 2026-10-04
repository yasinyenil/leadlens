import { describe, expect, it } from 'vitest';
import { CUSTOM, OSM_TAG, describeRegion, describeSchedule, presetOf } from './schedule';

describe('schedule', () => {
  it('names the presets and shows anything else as cron', () => {
    expect(describeSchedule(null)).toBe('Manual only');
    expect(describeSchedule('0 2 * * *')).toBe('Every night at 02:00');
    expect(describeSchedule('15 4 * * 2')).toBe('Cron 15 4 * * 2');
  });

  it('maps a stored cron to its select option', () => {
    expect(presetOf(undefined)).toBe('');
    expect(presetOf('0 6 * * 1')).toBe('0 6 * * 1');
    expect(presetOf('15 4 * * 2')).toBe(CUSTOM);
  });
});

describe('describeRegion', () => {
  it('names an administrative area and falls back to its code', () => {
    expect(
      describeRegion({ regionType: 'ADMIN_AREA', regionName: 'Hessen', regionCode: 'DE-HE' }),
    ).toBe('Hessen');
    expect(describeRegion({ regionType: 'ADMIN_AREA', regionCode: 'DE-HE' })).toBe('DE-HE');
  });

  it('spells out a radius', () => {
    expect(
      describeRegion({
        regionType: 'RADIUS',
        radiusKm: 25,
        centerLatitude: 51.3,
        centerLongitude: 6.5,
      }),
    ).toBe('25 km around 51.3, 6.5');
  });
});

describe('OSM_TAG', () => {
  it('accepts key=value and refuses anything else', () => {
    expect(OSM_TAG.test('building=warehouse')).toBe(true);
    expect(OSM_TAG.test('industrial=logistics|warehouse')).toBe(true);
    expect(OSM_TAG.test('warehouse')).toBe(false);
    expect(OSM_TAG.test('Building=warehouse')).toBe(false);
  });
});
