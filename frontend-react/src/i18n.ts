/**
 * Translations (S3-11). The English text is the key, as in the Angular app: `t('Sign in')` returns the German text
 * when German is loaded and the English one otherwise. Placeholders are named: `t('Run {name}', { name })`.
 *
 * <p>The first argument must be a string literal: `npm run i18n:check` reads the keys out of the source and fails
 * when one of them has no German translation in public/i18n/de.json.
 */
export type AppLocale = 'de' | 'en';

type Params = Record<string, string | number | null | undefined>;

let dictionary: Record<string, string> = {};
let current: AppLocale = 'en';

export function loadTranslations(locale: AppLocale, translations: Record<string, string>): void {
  current = locale;
  dictionary = translations;
}

export function activeLocale(): AppLocale {
  return current;
}

export function t(text: string, params?: Params): string {
  const template = dictionary[text] ?? text;
  if (!params) {
    return template;
  }
  return template.replace(/\{(\w+)\}/g, (placeholder, name: string) =>
    name in params ? String(params[name] ?? '') : placeholder,
  );
}

/** One text for exactly one, another for everything else; `{count}` is available in both. */
export function plural(count: number, one: string, other: string, params?: Params): string {
  return t(count === 1 ? one : other, { count, ...params });
}
