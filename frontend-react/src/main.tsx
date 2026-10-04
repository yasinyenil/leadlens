import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { activeLocale, loadTranslations } from './i18n';
import './index.css';
import { chosenLocale } from './locale';

/**
 * Loads the German translations (public/i18n/de.json) when German is chosen, then starts the app (S3-11). One build
 * serves both languages. The app is imported only afterwards: texts read at module level (`const KINDS = [...]`)
 * are evaluated when their module loads, so they must find the translations already there.
 */
async function start(): Promise<void> {
  if (chosenLocale() === 'de') {
    try {
      const response = await fetch('/i18n/de.json');
      if (response.ok) {
        loadTranslations('de', (await response.json()).translations);
      }
    } catch {
      // the English source text is always there
    }
  }
  document.documentElement.lang = activeLocale();
  const { App } = await import('./app/app');
  createRoot(document.getElementById('root')!).render(
    <StrictMode>
      <App />
    </StrictMode>,
  );
}

start().catch((err) => console.error(err));
