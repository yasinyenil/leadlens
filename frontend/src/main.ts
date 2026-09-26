import { registerLocaleData } from '@angular/common';
import localeDe from '@angular/common/locales/de';
import { LOCALE_ID } from '@angular/core';
import { loadTranslations } from '@angular/localize';
import { bootstrapApplication } from '@angular/platform-browser';
import { chosenLocale } from './locale';

/**
 * Loads the German translations (public/i18n/de.json) at runtime when German is chosen, then starts the app (S3-11).
 * One build serves both languages. The app is imported only afterwards: `$localize` strings at module level are
 * evaluated when their module loads, so they must find the translations already there.
 */
async function start(): Promise<void> {
  let localeId = 'en-US';
  if (chosenLocale() === 'de') {
    try {
      const response = await fetch('i18n/de.json');
      if (response.ok) {
        loadTranslations((await response.json()).translations);
        registerLocaleData(localeDe);
        localeId = 'de';
      }
    } catch {
      // the English source text is always there
    }
  }
  document.documentElement.lang = localeId === 'de' ? 'de' : 'en';
  const [{ appConfig }, { App }] = await Promise.all([
    import('./app/app.config'),
    import('./app/app'),
  ]);
  await bootstrapApplication(App, {
    ...appConfig,
    providers: [...appConfig.providers, { provide: LOCALE_ID, useValue: localeId }],
  });
}

start().catch((err) => console.error(err));
