/**
 * The UI language (S3-11): German or English, picked before the app starts because Angular's translations are
 * loaded once, at bootstrap. The operator's choice wins; otherwise the browser's language decides.
 */
export type AppLocale = 'de' | 'en';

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

/** Stores the choice and reloads, because the translations cannot be swapped in a running app. */
export function switchLocale(locale: AppLocale): void {
  try {
    localStorage.setItem(KEY, locale);
  } catch {
    return;
  }
  location.reload();
}
