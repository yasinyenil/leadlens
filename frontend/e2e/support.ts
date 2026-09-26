import { expect, Page } from '@playwright/test';

/**
 * The e2e login (S3-07). The compose e2e override (infra/docker-compose.e2e.yml) starts the backend with the bcrypt
 * hash of this password; locally, run the backend with the hash of your own E2E_PASSWORD.
 */
export const E2E_USER = process.env['E2E_USER'] ?? 'admin';
export const E2E_PASSWORD = process.env['E2E_PASSWORD'] ?? 'e2e-password';

export async function login(page: Page): Promise<void> {
  await page.goto('/login');
  await page.getByLabel('Username').fill(E2E_USER);
  await page.getByLabel('Password').fill(E2E_PASSWORD);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
}

/** Unique per run, so the flows can run again against the same database. */
export function unique(prefix: string): string {
  return `${prefix} ${Date.now().toString(36)}`;
}
