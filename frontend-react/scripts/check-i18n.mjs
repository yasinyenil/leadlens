// S3-11: every text the source marks with t('…') or plural(…) has a German translation in public/i18n/de.json, with
// the same placeholders, and the file holds nothing that no longer exists. A new or changed English text is a new
// key, so this fails until someone translates it.
import { readFileSync } from 'node:fs';
import { extractKeys } from './i18n-keys.mjs';

const { keys, problems } = extractKeys();
const german = JSON.parse(readFileSync('public/i18n/de.json', 'utf8')).translations;

/** {name}, {count} … — what must survive translation. */
const placeholders = (text) => [...new Set(text.match(/\{\w+\}/g) ?? [])].sort().join(' ');

for (const key of keys) {
  if (!(key in german)) {
    problems.push(`missing: ${JSON.stringify(key)}`);
  } else if (placeholders(key) !== placeholders(german[key])) {
    problems.push(`placeholders differ: ${JSON.stringify(key)} → ${JSON.stringify(german[key])}`);
  }
}
for (const key of Object.keys(german)) {
  if (!keys.has(key)) {
    problems.push(`unused: ${JSON.stringify(key)}`);
  }
}

if (problems.length > 0) {
  console.error(`public/i18n/de.json is out of date (${problems.length}):\n` + problems.join('\n'));
  process.exit(1);
}
console.log(`i18n: ${keys.size} messages, all translated to German`);
