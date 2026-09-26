import { afterEach, describe, expect, it, vi } from 'vitest';
import { chosenLocale } from './locale';

describe('chosenLocale', () => {
  afterEach(() => {
    localStorage.clear();
    vi.unstubAllGlobals();
  });

  it('follows a German browser', () => {
    vi.stubGlobal('navigator', { language: 'de-DE' });

    expect(chosenLocale()).toBe('de');
  });

  it('falls back to English for any other browser language', () => {
    vi.stubGlobal('navigator', { language: 'fr-FR' });

    expect(chosenLocale()).toBe('en');
  });

  it('prefers the choice made in the language menu', () => {
    vi.stubGlobal('navigator', { language: 'de-DE' });
    localStorage.setItem('leadlens.locale', 'en');

    expect(chosenLocale()).toBe('en');
  });
});
