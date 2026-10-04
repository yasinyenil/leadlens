import { expect, test } from '@playwright/test';
import { login } from '../support';

test('an anonymous visitor is sent to the login page', async ({ page }) => {
  await page.goto('/leads');

  await expect(page).toHaveURL(/\/login/);
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
});

test('after login the shell shows the navigation and the attribution footer', async ({ page }) => {
  await login(page);

  await expect(
    page.getByRole('navigation').getByRole('link', { name: 'Campaigns', exact: true }),
  ).toBeVisible();
  await expect(page.getByText('OpenStreetMap contributors')).toBeVisible();
});
