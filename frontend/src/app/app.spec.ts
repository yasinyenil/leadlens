import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { render, screen } from '@testing-library/angular';
import { signal } from '@angular/core';
import { describe, expect, it } from 'vitest';
import { App } from './app';
import { routes } from './app.routes';
import { AuthStore } from './core/auth/auth-store';
import { BASE_PATH } from './api/variables';

/** Queries by role and text, like a user would (CLAUDE.md). */
describe('App shell', () => {
  const signedInStore = {
    isAuthenticated: signal(true),
    user: signal({ username: 'operator', roles: ['ROLE_ADMIN'] }),
    logout: () => Promise.resolve(),
    clear: () => undefined,
  };

  const renderShell = (auth: unknown = signedInStore) =>
    render(App, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter(routes),
        { provide: BASE_PATH, useValue: '' },
        { provide: AuthStore, useValue: auth },
      ],
    });

  it('shows every navigation entry from docs/11 when signed in', async () => {
    await renderShell();

    for (const label of ['Dashboard', 'Campaigns', 'Leads', 'Review', 'Settings']) {
      expect(screen.getByRole('link', { name: new RegExp(label) })).toBeTruthy();
    }
  });

  it('shows the OpenStreetMap and Bundesagentur attribution required by docs/08', async () => {
    await renderShell();

    expect(screen.getByText(/OpenStreetMap contributors/)).toBeTruthy();
    expect(screen.getByText(/Bundesagentur für Arbeit/)).toBeTruthy();
  });

  it('shows the signed-in operator and a sign-out button', async () => {
    await renderShell();

    expect(screen.getByText('operator')).toBeTruthy();
    expect(screen.getByRole('button', { name: /sign out/i })).toBeTruthy();
  });

  it('hides the navigation when the menu button is toggled', async () => {
    const { fixture } = await renderShell();

    screen.getByRole('button', { name: /toggle navigation/i }).click();
    fixture.detectChanges();

    expect(document.querySelector('mat-sidenav.mat-drawer-opened')).toBeNull();
  });

  it('renders no chrome for a signed-out visitor, so the login page fills the window', async () => {
    await renderShell({
      isAuthenticated: signal(false),
      user: signal(null),
      logout: () => Promise.resolve(),
      clear: () => undefined,
    });

    expect(screen.queryByRole('link', { name: /Dashboard/ })).toBeNull();
  });
});
