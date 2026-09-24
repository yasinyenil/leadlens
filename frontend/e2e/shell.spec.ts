import { expect, test } from '@playwright/test';

/**
 * Smoke test for the app shell. S3-07 adds the real flows:
 * login → create campaign → see leads → change status → export.
 */
test('shell renders the navigation and the attribution footer', async ({ page }) => {
  await page.goto('/');

  await expect(page).toHaveURL(/\/dashboard$/);
  await expect(page.getByRole('link', { name: 'Campaigns' })).toBeVisible();
  await expect(page.getByText('OpenStreetMap contributors')).toBeVisible();
});
