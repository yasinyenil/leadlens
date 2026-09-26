import { describe, expect, it } from 'vitest';
import { CUSTOM, describeSchedule, presetOf } from './schedule';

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
