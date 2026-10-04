import { defineConfig, devices } from '@playwright/test';

/**
 * The e2e flows of S3-07. They talk to the app through roles and labels, so the same specs run against either
 * frontend (ADR-0015): `E2E_FRONTEND=angular` (the default) or `E2E_FRONTEND=react`.
 *
 * CI runs them against the compose `app` profile with the e2e override (`infra/docker-compose.e2e.yml`: fake LLM,
 * no crawling, a known admin password) and sets `E2E_BASE_URL`. Without it Playwright starts the chosen frontend's
 * dev server itself and expects a backend on :8080.
 */
const frontends = {
  angular: { dir: '../frontend', url: 'http://localhost:4200' },
  react: { dir: '../frontend-react', url: 'http://localhost:5173' },
} as const;

const chosen = process.env['E2E_FRONTEND'] ?? 'angular';
if (!(chosen in frontends)) {
  throw new Error(`E2E_FRONTEND must be one of ${Object.keys(frontends).join(', ')}, not "${chosen}"`);
}
const frontend = frontends[chosen as keyof typeof frontends];

export default defineConfig({
  testDir: './tests',
  fullyParallel: true,
  forbidOnly: !!process.env['CI'],
  retries: process.env['CI'] ? 2 : 0,
  reporter: process.env['CI'] ? [['github'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: process.env['E2E_BASE_URL'] ?? frontend.url,
    trace: 'on-first-retry',
    // a Chromium that is already installed (cloud sessions, some CI images); unset uses Playwright's own
    launchOptions: { executablePath: process.env['PW_CHROMIUM_PATH'] || undefined },
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  // Locally Playwright starts the dev server itself; in CI the app runs in compose (S3-07).
  webServer: process.env['E2E_BASE_URL']
    ? undefined
    : {
        command: 'npm start',
        cwd: frontend.dir,
        url: frontend.url,
        reuseExistingServer: !process.env['CI'],
        timeout: 120_000,
      },
});
