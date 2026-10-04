import type { AppLocale } from './i18n';

/**
 * The UI language (S3-11): German or English, picked before the app starts because the translations are loaded
 * once, at startup. The operator's choice wins; otherwise the browser's language decides.
 */
const KEY = 'leadlens.locale';

export function chosenLocale(): AppLocale {
  try {
    const stored = localStorage.getItem(KEY);
    if (stored === 'de' || stored === 'en') {
      return stored;
    }
  } catch {
    // storage blocked: fall back to the browser's language
  }
  return navigator.language?.toLowerCase().startsWith('de') ? 'de' : 'en';
}

/** Stores the choice and reloads, so every text, including the ones read at module level, is in one language. */
export function switchLocale(locale: AppLocale): void {
  try {
    localStorage.setItem(KEY, locale);
  } catch {
    return;
  }
  location.reload();
}
