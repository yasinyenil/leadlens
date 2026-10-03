// Creates the campaigns of scripts/campaign-scenarios.json through the REST API (docs/10), so the region polygon is
// resolved by the app instead of being missing, as it would be after a raw INSERT.
//
// Usage (Node 20+, backend running):
//   node scripts/seed-campaign-scenarios.mjs --password 'your-admin-password'
//   node scripts/seed-campaign-scenarios.mjs --password '…' --only nw-logistik,bw-erneuerbare
//   node scripts/seed-campaign-scenarios.mjs --dry-run
// Options:
//   --base-url   default http://localhost:8080
//   --user       default admin (or $LEADLENS_ADMIN_USER)
//   --password   admin password (or $LEADLENS_ADMIN_PASSWORD)
//   --only       comma-separated scenario keys; default: all
//   --variants   also create the "Tiefensuche" radius variants
//   --activate   leave the campaigns ACTIVE; without it they are PAUSED, so no schedule fires by accident
//   --dry-run    print what would be sent, call nothing
//
// Every campaign is created PAUSED by default: an ACTIVE campaign with a cron would start asking Overpass tonight.
// Scoring weights are not part of the API, so the script prints the SQL for them at the end.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const args = parseArgs(process.argv.slice(2));
const baseUrl = (args['base-url'] ?? 'http://localhost:8080').replace(/\/$/, '');
const dryRun = Boolean(args['dry-run']);
const withVariants = Boolean(args.variants);
const activate = Boolean(args.activate);

const { scenarios } = JSON.parse(readFileSync(join(here, 'campaign-scenarios.json'), 'utf8'));
const wanted = args.only ? String(args.only).split(',').map((k) => k.trim()) : scenarios.map((s) => s.key);
const unknown = wanted.filter((key) => !scenarios.some((s) => s.key === key));
if (unknown.length) {
  fail(`Unknown scenario key(s): ${unknown.join(', ')}. Known: ${scenarios.map((s) => s.key).join(', ')}`);
}

let cookie = '';
if (!dryRun) {
  const user = args.user ?? process.env.LEADLENS_ADMIN_USER ?? 'admin';
  const password = args.password ?? process.env.LEADLENS_ADMIN_PASSWORD;
  if (!password) {
    fail('No password. Pass --password or set LEADLENS_ADMIN_PASSWORD.');
  }
  cookie = await login(user, password);
}

const weightSql = [];
for (const scenario of scenarios.filter((s) => wanted.includes(s.key))) {
  await create(scenario.key, scenario.campaign, scenario);
  if (withVariants && scenario.radiusVariant) {
    await create(`${scenario.key}-radius`, variantCampaign(scenario), scenario, scenario.radiusVariant.extraOsmTags);
  }
}

if (weightSql.length) {
  console.log('\n-- Scoring weights (the API has no field for them yet). Run against the leadlens schema:');
  console.log(weightSql.join('\n'));
}

/** POSTs the campaign, then PUTs its keywords and taxonomy. */
async function create(key, campaign, scenario, extraOsmTags = []) {
  const keywords = scenario.keywords.concat(
    extraOsmTags.map((term) => ({ kind: 'OSM_TAG', term, approved: true })),
  );
  if (dryRun) {
    console.log(`\n# ${key}\nPOST /api/v1/campaigns ${JSON.stringify(campaign)}`);
    console.log(`PUT  /api/v1/campaigns/{id}/keywords ${keywords.length} terms`);
    console.log(`PUT  /api/v1/campaigns/{id}/taxonomy ${scenario.taxonomy.length} categories`);
    return;
  }
  const created = await api('POST', '/api/v1/campaigns', campaign);
  await api('PUT', `/api/v1/campaigns/${created.id}/keywords`, { keywords: withLanguage(keywords) });
  await api('PUT', `/api/v1/campaigns/${created.id}/taxonomy`, { categories: scenario.taxonomy });
  if (!activate) {
    await api('PATCH', `/api/v1/campaigns/${created.id}`, { status: 'PAUSED' });
  }
  weightSql.push(
    `update leadlens.campaign set scoring_weights = '${JSON.stringify(scenario.scoringWeights)}'::jsonb` +
      ` where id = '${created.id}';`,
  );
  console.log(`${key.padEnd(22)} ${created.id}  ${campaign.name}  (${activate ? 'ACTIVE' : 'PAUSED'})`);
}

function variantCampaign(scenario) {
  const v = scenario.radiusVariant;
  return {
    name: v.name,
    description: v.description,
    regionType: 'RADIUS',
    centerLatitude: v.centerLatitude,
    centerLongitude: v.centerLongitude,
    radiusKm: v.radiusKm,
    sources: scenario.campaign.sources,
    scheduleCron: v.scheduleCron,
  };
}

/** The API's CampaignKeyword has a language field; the scenarios are German throughout. */
function withLanguage(keywords) {
  return keywords.map((k) => ({ language: 'de', approved: false, ...k }));
}

async function login(username, password) {
  const response = await fetch(`${baseUrl}/api/v1/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password }),
  });
  if (!response.ok) {
    fail(`Login failed: ${response.status} ${await response.text()}`);
  }
  const header = response.headers.getSetCookie?.() ?? [];
  const session = header.map((c) => c.split(';')[0]).join('; ');
  if (!session) {
    fail('Login returned no session cookie.');
  }
  return session;
}

async function api(method, path, body) {
  const response = await fetch(`${baseUrl}${path}`, {
    method,
    headers: { 'Content-Type': 'application/json', Cookie: cookie },
    body: JSON.stringify(body),
  });
  if (!response.ok) {
    fail(`${method} ${path} → ${response.status} ${await response.text()}`);
  }
  return response.status === 204 ? null : response.json();
}

function parseArgs(argv) {
  const result = {};
  for (let i = 0; i < argv.length; i++) {
    if (!argv[i].startsWith('--')) continue;
    const name = argv[i].slice(2);
    const next = argv[i + 1];
    if (next && !next.startsWith('--')) {
      result[name] = next;
      i++;
    } else {
      result[name] = true;
    }
  }
  return result;
}

function fail(message) {
  console.error(message);
  process.exit(1);
}
