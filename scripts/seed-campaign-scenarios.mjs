// Creates the campaigns of a scenario file through the REST API (docs/10), so the region polygon is resolved by the
// app instead of being missing, as it would be after a raw INSERT.
//
// Usage (Node 20+, backend running):
//   node scripts/seed-campaign-scenarios.mjs --password 'your-admin-password'
//   node scripts/seed-campaign-scenarios.mjs --password '…' --only nw-logistik,bw-erneuerbare
//   node scripts/seed-campaign-scenarios.mjs --dry-run
//   node scripts/seed-campaign-scenarios.mjs --file campaign-scenarios-erneuerbare-de.json --themes wind --dry-run
// Options:
//   --file       scenario file next to this script; default campaign-scenarios.json. A file with "regions" and
//                "themes" is a matrix: one campaign per theme and region, keyed "<theme>-<region>"
//   --base-url   default http://localhost:8080
//   --user       default admin (or $LEADLENS_ADMIN_USER)
//   --password   admin password (or $LEADLENS_ADMIN_PASSWORD)
//   --only       comma-separated scenario keys; default: all
//   --themes     matrix files: comma-separated theme keys; default: all
//   --regions    matrix files: comma-separated region keys; default: all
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

/** The session and XSRF cookies, kept up to date from every answer: both change when the login succeeds. */
const cookies = new Map();
const weightSql = [];

try {
  await main();
} catch (error) {
  // not process.exit(): on Windows it trips a libuv assertion while a fetch socket is still closing
  console.error(error.message);
  process.exitCode = 1;
}

async function main() {
  const file = JSON.parse(readFileSync(join(here, args.file ?? 'campaign-scenarios.json'), 'utf8'));
  const scenarios = file.scenarios ?? matrix(file);
  const wanted = args.only ? list(args.only) : scenarios.map((s) => s.key);
  const unknown = wanted.filter((key) => !scenarios.some((s) => s.key === key));
  if (unknown.length) {
    fail(`Unknown scenario key(s): ${unknown.join(', ')}. Known: ${scenarios.map((s) => s.key).join(', ')}`);
  }

  if (!dryRun) {
    const user = args.user ?? process.env.LEADLENS_ADMIN_USER ?? 'admin';
    const password = args.password ?? process.env.LEADLENS_ADMIN_PASSWORD;
    if (!password) {
      fail('No password. Pass --password or set LEADLENS_ADMIN_PASSWORD.');
    }
    await login(user, password);
  }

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

/**
 * One scenario per theme and region of a matrix file. The region is a centre and a radius; the campaign's types are
 * the file's common ones, the theme's, and the Bundesländer the circle lies in. Each theme runs on its own weekday
 * and each region at its own time, so no two campaigns of the file start together.
 */
function matrix({ regions, themes, commonTypes = [], sources, schedule }) {
  const themeKeys = args.themes ? list(args.themes) : themes.map((t) => t.key);
  const regionKeys = args.regions ? list(args.regions) : regions.map((r) => r.key);
  const missing = [
    ...themeKeys.filter((key) => !themes.some((t) => t.key === key)),
    ...regionKeys.filter((key) => !regions.some((r) => r.key === key)),
  ];
  if (missing.length) {
    fail(`Unknown theme or region: ${missing.join(', ')}`);
  }
  const [hour, minute] = schedule.firstSlot.split(':').map(Number);
  return themes
    .filter((theme) => themeKeys.includes(theme.key))
    .flatMap((theme) =>
      regions
        .map((region, position) => ({ region, position }))
        .filter(({ region }) => regionKeys.includes(region.key))
        .map(({ region, position }) => {
          const slot = hour * 60 + minute + position * schedule.minutesBetweenRegions;
          // a slot past midnight belongs to the next day; cron counts Monday to Sunday as 1 to 7
          const weekday = ((theme.weekday - 1 + Math.floor(slot / 1440)) % 7) + 1;
          return {
            key: `${theme.key}-${region.key}`,
            campaign: {
              name: `${theme.label} · Raum ${region.name}`,
              description:
                `${theme.description} Suchgebiet: ${region.radiusKm} km um ${region.name}` +
                ` (${region.laender.join(', ')}).`,
              regionType: 'RADIUS',
              centerLatitude: region.centerLatitude,
              centerLongitude: region.centerLongitude,
              radiusKm: region.radiusKm,
              sources,
              scheduleCron: `${slot % 60} ${Math.floor(slot / 60) % 24} * * ${weekday}`,
              types: [...commonTypes, theme.type, ...region.laender],
            },
            scoringWeights: theme.scoringWeights,
            keywords: theme.keywords,
            taxonomy: theme.taxonomy,
          };
        }),
    );
}

function list(value) {
  return String(value)
    .split(',')
    .map((key) => key.trim());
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
    types: scenario.campaign.types,
  };
}

/** The API's CampaignKeyword has a language field; the scenarios are German throughout. */
function withLanguage(keywords) {
  return keywords.map((k) => ({ language: 'de', approved: false, ...k }));
}

/**
 * Spring Security wants the XSRF token back as a header on every POST, PUT and PATCH, the login included, and the
 * token only exists once the backend has answered something: one /auth/me probe (401, on purpose) sets the cookie.
 */
async function login(username, password) {
  await send('GET', '/api/v1/auth/me');
  const response = await send('POST', '/api/v1/auth/login', { username, password });
  if (!response.ok) {
    fail(`Login failed: ${response.status} ${await response.text()}`);
  }
}

async function api(method, path, body) {
  const response = await send(method, path, body);
  if (!response.ok) {
    fail(`${method} ${path} → ${response.status} ${await response.text()}`);
  }
  return response.status === 204 ? null : response.json();
}

async function send(method, path, body) {
  const headers = { Cookie: [...cookies].map(([name, value]) => `${name}=${value}`).join('; ') };
  if (cookies.has('XSRF-TOKEN')) {
    headers['X-XSRF-TOKEN'] = decodeURIComponent(cookies.get('XSRF-TOKEN'));
  }
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  const response = await fetch(`${baseUrl}${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  for (const header of response.headers.getSetCookie?.() ?? []) {
    const [pair] = header.split(';');
    const [name, value] = [pair.slice(0, pair.indexOf('=')), pair.slice(pair.indexOf('=') + 1)];
    if (value) {
      cookies.set(name, value);
    } else {
      cookies.delete(name);
    }
  }
  return response;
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
  throw new Error(message);
}
