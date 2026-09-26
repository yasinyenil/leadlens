import { defineConfig, devices } from '@playwright/test';

/**
 * The e2e flows of S3-07. CI runs them against the compose `app` profile with the e2e override
 * (`infra/docker-compose.e2e.yml`: fake LLM, no crawling, a known admin password); set `E2E_BASE_URL` to test a
 * running stack, otherwise Playwright starts `ng serve` and expects a backend on :8080.
 */
export default defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  forbidOnly: !!process.env['CI'],
  retries: process.env['CI'] ? 2 : 0,
  reporter: process.env['CI'] ? [['github'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: process.env['E2E_BASE_URL'] ?? 'http://localhost:4200',
    trace: 'on-first-retry',
    // a Chromium that is already installed (cloud sessions, some CI images); unset uses Playwright's own
    launchOptions: { executablePath: process.env['PW_CHROMIUM_PATH'] || undefined },
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  // Locally Playwright starts `ng serve` itself; in CI the app runs in compose (S3-07).
  webServer: process.env['E2E_BASE_URL']
    ? undefined
    : {
        command: 'npm start',
        url: 'http://localhost:4200',
        reuseExistingServer: !process.env['CI'],
        timeout: 120_000,
      },
});
