import { afterEach, describe, expect, it } from 'vitest';
import { activeLocale, loadTranslations, plural, t } from './i18n';

describe('i18n', () => {
  afterEach(() => loadTranslations('en', {}));

  it('t_withoutTranslations_returnsTheEnglishTextWithItsParameters', () => {
    expect(t('Run {name}', { name: 'Warehouses' })).toBe('Run Warehouses');
    expect(activeLocale()).toBe('en');
  });

  it('t_withGermanLoaded_translatesAndLetsTheTranslationReorderParameters', () => {
    loadTranslations('de', {
      'Sign in': 'Anmelden',
      '{radius} km around {latitude}, {longitude}': '{radius} km um {latitude}, {longitude}',
    });

    expect(t('Sign in')).toBe('Anmelden');
    expect(
      t('{radius} km around {latitude}, {longitude}', { radius: 25, latitude: 51, longitude: 6 }),
    ).toBe('25 km um 51, 6');
    expect(activeLocale()).toBe('de');
  });

  it('t_textWithoutTranslation_fallsBackToEnglish', () => {
    loadTranslations('de', {});

    expect(t('Something new')).toBe('Something new');
  });

  it('t_placeholderWithoutAValue_isLeftForTheCaller', () => {
    expect(t('before {link} after')).toBe('before {link} after');
    expect(t('before {link} after', { other: 1 })).toBe('before {link} after');
  });

  it('plural_picksTheTextByCount', () => {
    expect(plural(1, '1 lead exported.', '{count} leads exported.')).toBe('1 lead exported.');
    expect(plural(0, '1 lead exported.', '{count} leads exported.')).toBe('0 leads exported.');
    expect(plural(12, '1 lead exported.', '{count} leads exported.')).toBe('12 leads exported.');
  });
});
