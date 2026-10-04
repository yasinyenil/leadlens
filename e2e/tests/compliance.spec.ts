import { expect, test } from '@playwright/test';
import { login, unique } from '../support';

/** Settings (S3-03, S3-05): suppress a domain, then look up a person nobody stored. */
test('suppress a domain and remove it again', async ({ page }) => {
  const domain = `${unique('e2e').replace(' ', '-')}.example`;
  await login(page);
  await page.goto('/settings');

  await page.getByLabel('Value').fill(domain);
  await page.getByLabel('Reason').fill('Objection by email (e2e)');
  await page.getByRole('button', { name: /suppress/i }).click();
  await expect(page.getByRole('status')).toContainText('is suppressed from now on');

  const hint = (await page.getByRole('status').textContent())!.match(/Domain (\S+) is/)![1];
  await page.getByRole('button', { name: `Remove ${hint}` }).click();
  await page.getByRole('button', { name: 'Confirm removal' }).click();
  await expect(page.getByRole('status')).toContainText('can be collected again');
});

test('a subject request for an unknown person finds nothing', async ({ page }) => {
  await login(page);
  await page.goto('/settings');

  await page.getByLabel('Full name').fill('Erika Niemand');
  await page.getByRole('button', { name: /find data/i }).click();

  await expect(page.getByText('Nothing is stored about this person.')).toBeVisible();
});
