import { expect, test } from '@playwright/test';
import { E2E_PASSWORD, E2E_USER } from '../support';

/** S3-11: a German browser gets the German UI; the language menu switches and remembers the choice. */
test.describe('German UI', () => {
  test.use({ locale: 'de-DE' });

  test('a German browser sees the German login and shell', async ({ page }) => {
    await page.goto('/login');

    await expect(page.getByText('Bei LeadLens anmelden')).toBeVisible();
    await page.getByLabel('Benutzername').fill(E2E_USER);
    await page.getByLabel('Passwort').fill(E2E_PASSWORD);
    await page.getByRole('button', { name: 'Anmelden' }).click();

    await expect(
      page.getByRole('navigation').getByRole('link', { name: 'Kampagnen' }),
    ).toBeVisible();
    await expect(page.getByText('OpenStreetMap-Mitwirkende')).toBeVisible();
    await expect(page.locator('html')).toHaveAttribute('lang', 'de');
  });

  test('the language menu switches to English and keeps it', async ({ page }) => {
    await page.goto('/login');
    await page.getByLabel('Benutzername').fill(E2E_USER);
    await page.getByLabel('Passwort').fill(E2E_PASSWORD);
    await page.getByRole('button', { name: 'Anmelden' }).click();

    await page.getByRole('button', { name: 'Sprache' }).click();
    await page.getByRole('menuitem', { name: 'English' }).click();

    await expect(
      page.getByRole('navigation').getByRole('link', { name: 'Campaigns', exact: true }),
    ).toBeVisible();
    await page.reload();
    await expect(
      page.getByRole('navigation').getByRole('link', { name: 'Campaigns', exact: true }),
    ).toBeVisible();
  });
});
