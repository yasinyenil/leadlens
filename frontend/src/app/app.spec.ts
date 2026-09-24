import { render, screen } from '@testing-library/angular';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { App } from './app';
import { routes } from './app.routes';

/** Queries by role and text, like a user would (CLAUDE.md). */
describe('App shell', () => {
  const renderShell = () => render(App, { providers: [provideRouter(routes)] });

  it('shows every navigation entry from docs/11', async () => {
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

  it('hides the navigation when the menu button is toggled', async () => {
    const { fixture } = await renderShell();
    const toggle = screen.getByRole('button', { name: /toggle navigation/i });

    toggle.click();
    fixture.detectChanges();

    // mat-sidenav keeps the element but marks it closed
    expect(document.querySelector('mat-sidenav.mat-drawer-opened')).toBeNull();
  });
});
