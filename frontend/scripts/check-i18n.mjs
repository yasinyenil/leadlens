// S3-11: every message the source marks (src/locale/messages.json, from `npm run i18n:extract`) has a German
// translation in public/i18n/de.json, with the same placeholders, and the file holds nothing that no longer exists.
// A new or changed English text gets a new id, so this fails until someone translates it.
import { readFileSync } from 'node:fs';

const source = JSON.parse(readFileSync('src/locale/messages.json', 'utf8')).translations;
const german = JSON.parse(readFileSync('public/i18n/de.json', 'utf8')).translations;

/** {$INTERPOLATION}, {$START_LINK}, {$ICU_1}, VAR_PLURAL, {INTERPOLATION} … — what must survive translation. */
const placeholders = (text) =>
  [...text.matchAll(/\{\$[A-Z0-9_]+\}|VAR_[A-Z]+|\{INTERPOLATION(?:_\d+)?\}/g)]
    .map((m) => m[0])
    .sort();

const problems = [];
for (const [id, text] of Object.entries(source)) {
  if (!(id in german)) {
    problems.push(`missing ${id}: ${JSON.stringify(text)}`);
  } else if (JSON.stringify(placeholders(text)) !== JSON.stringify(placeholders(german[id]))) {
    problems.push(
      `placeholders differ for ${id}: ${JSON.stringify(text)} → ${JSON.stringify(german[id])}`,
    );
  }
}
for (const id of Object.keys(german)) {
  if (!(id in source)) {
    problems.push(`unused ${id}: ${JSON.stringify(german[id])}`);
  }
}

if (problems.length > 0) {
  console.error(`public/i18n/de.json is out of date (${problems.length}):\n` + problems.join('\n'));
  process.exit(1);
}
console.log(`i18n: ${Object.keys(source).length} messages, all translated to German`);
