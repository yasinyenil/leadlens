import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { MatIconRegistry } from '@angular/material/icon';
import {
  provideHttpClient,
  withFetch,
  withInterceptors,
  withXsrfConfiguration,
} from '@angular/common/http';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { routes } from './app.routes';
import { BASE_PATH } from './api/variables';
import { unauthorizedInterceptor } from './core/auth/unauthorized-interceptor';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // The icons are Material Symbols (self-hosted from the material-symbols package, S3-12); mat-icon would
    // otherwise look for the older "material-icons" font and show the ligature names as text.
    provideAppInitializer(() => {
      inject(MatIconRegistry).setDefaultFontSetClass('material-symbols-outlined');
    }),
    // The generated client would otherwise default to 'http://localhost', bypassing the dev proxy.
    // Relative URLs keep everything same-origin, which is what the session cookie needs (ADR-0009).
    { provide: BASE_PATH, useValue: '' },
    provideRouter(routes, withComponentInputBinding()),
    // Session cookie auth (ADR-0009): Angular reads the XSRF-TOKEN cookie Spring Security sets and
    // sends it back as X-XSRF-TOKEN on mutations. Same-origin via the dev proxy, so no CORS.
    provideHttpClient(
      withFetch(),
      withXsrfConfiguration({ cookieName: 'XSRF-TOKEN', headerName: 'X-XSRF-TOKEN' }),
      withInterceptors([unauthorizedInterceptor]),
    ),
  ],
};
