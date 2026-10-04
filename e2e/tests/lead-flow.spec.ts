import { expect, Page, test } from '@playwright/test';
import { readFile } from 'node:fs/promises';
import { login } from '../support';

/**
 * The main flow of docs/13 S3-07 against the real backend with the fake LLM profile: create a campaign, import a list
 * into it (no network needed, unlike an OpenStreetMap run), see the leads, qualify one, note a call and export.
 */
test.describe.configure({ mode: 'serial' });

const run = Date.now().toString(36);
const campaign = `E2E Warehouses ${run}`;
// Unique name and address per run: entity resolution rightly merges a company seen again at the same address, so a
// second run against the same database would otherwise find the first run's company under the old name.
const company = `${run.toUpperCase()} Rheinlager Logistik GmbH`;
const house = 10 + (Date.now() % 900);
const csv = [
  'Firma;Straße;PLZ;Ort',
  `${company};Hafenstraße ${house};47809;Krefeld`,
  `${run.toUpperCase()} Kühlhaus Köln GmbH;Industriestraße ${house};50735;Köln`,
].join('\n');

test('create a campaign with the wizard', async ({ page }) => {
  await login(page);
  await page.goto('/campaigns/new');

  await page.getByLabel('Name').fill(campaign);
  await page.getByRole('textbox', { name: 'Search terms' }).fill('Lager');
  await page.getByRole('textbox', { name: 'Search terms' }).press('Enter');
  await page.getByRole('textbox', { name: 'OSM tags' }).fill('building=warehouse');
  await page.getByRole('textbox', { name: 'OSM tags' }).press('Enter');
  await next(page, 'Keywords', 'Region');

  await page.getByRole('combobox', { name: 'Bundesland' }).click();
  await page.getByRole('option', { name: 'Nordrhein-Westfalen' }).click();
  await next(page, 'Region', 'Sources');
  await next(page, 'Sources', 'Categories');
  await next(page, 'Categories', 'Review');
  await page.getByRole('button', { name: 'Create', exact: true }).click();

  await expect(page).toHaveURL(/\/campaigns$/);
  await expect(page.getByText(campaign)).toBeVisible();
});

test('import a list into it and see the leads', async ({ page }) => {
  test.setTimeout(120_000);
  await login(page);
  await page.goto('/imports');

  await page.getByRole('combobox', { name: 'Campaign' }).click();
  await page.getByRole('option', { name: campaign }).click();
  await page.getByLabel('Where the list comes from').fill('E2E trade fair exhibitors');
  await page.getByLabel('CSV file').setInputFiles({
    name: 'exhibitors.csv',
    mimeType: 'text/csv',
    buffer: Buffer.from(csv, 'utf-8'),
  });
  await page.getByRole('button', { name: 'Import' }).click();
  await expect(page.getByRole('status')).toContainText('2 new');

  // the pipeline runs after the upload's transaction: rules, organization, lead, score
  await expect(async () => {
    await showLeads(page);
    await expect(page.getByRole('link', { name: company })).toBeVisible({ timeout: 2_000 });
  }).toPass({ timeout: 90_000 });
});

test('qualify a lead, note a call and export the campaign', async ({ page }) => {
  await login(page);
  await showLeads(page);
  await page.getByRole('link', { name: company }).click();

  await expect(page.getByRole('heading', { name: company })).toBeVisible();
  await page.getByRole('combobox', { name: 'Status' }).click();
  await page.getByRole('option', { name: 'Qualified', exact: true }).click();
  await expect(page.getByRole('list', { name: 'History' })).toContainText('NEW → QUALIFIED');

  await page.getByRole('combobox', { name: 'Type' }).click();
  await page.getByRole('option', { name: 'Call', exact: true }).click();
  await page.getByLabel('What happened').fill('Asked about cold storage capacity');
  // The profile has more than one "Add" since the corrections of S3-18 (and "Add address", "Remove the address"),
  // so the button is looked for in the form the note was typed into.
  await page
    .locator('form')
    .filter({ has: page.getByLabel('What happened') })
    .getByRole('button', { name: 'Add', exact: true })
    .click();
  await expect(page.getByRole('list', { name: 'History' })).toContainText(
    'Asked about cold storage capacity',
  );

  await showLeads(page);
  await expect(page.getByRole('link', { name: company })).toBeVisible();
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: /export csv/i }).click();
  const file = await readFile(await (await download).path(), 'utf-8');

  const row = file.split('\n').find((line) => line.startsWith(company));
  expect(row).toContain('QUALIFIED');
  expect(row).toContain('Krefeld');
});

/** Each step's content is a region named after it; its Next button opens the following step. */
async function next(page: Page, from: string, to: string): Promise<void> {
  await page.getByRole('region', { name: from }).getByRole('button', { name: 'Next' }).click();
  await expect(page.getByRole('region', { name: to })).toBeVisible();
}

/** The leads page applies its filters, the campaign included, with the Apply button. */
async function showLeads(page: Page): Promise<void> {
  await page.goto('/leads');
  await page.getByRole('combobox', { name: 'Campaign' }).click();
  await page.getByRole('option', { name: campaign }).click();
  await page.getByRole('button', { name: 'Apply' }).click();
}
