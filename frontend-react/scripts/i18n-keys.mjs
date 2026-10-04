// Reads the translation keys out of the source (S3-11): the first argument of every t('…') and the two texts of
// every plural(n, '…', '…'). The English text is the key, so there is no extraction file to keep in step.
import { readFileSync, readdirSync } from 'node:fs';
import { join } from 'node:path';

function sourceFiles(dir) {
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const path = join(dir, entry.name);
    if (entry.isDirectory()) {
      return entry.name === 'api' ? [] : sourceFiles(path);
    }
    return /\.tsx?$/.test(entry.name) && !/\.test\.tsx?$/.test(entry.name) ? [path] : [];
  });
}

/** The string literal starting at or after `from` (whitespace skipped), or null when something else is there. */
function literalAt(source, from) {
  let i = from;
  while (/\s/.test(source[i])) {
    i++;
  }
  const quote = source[i];
  if (quote !== "'" && quote !== '"' && quote !== '`') {
    return null;
  }
  let end = i + 1;
  while (end < source.length && source[end] !== quote) {
    end += source[end] === '\\' ? 2 : 1;
  }
  const raw = source.slice(i, end + 1);
  if (quote === '`' && raw.includes('${')) {
    return null;
  }
  // the literal is evaluated the way the compiler would, so escapes mean what they mean in the source
  return { value: new Function(`return ${raw}`)(), end: end + 1 };
}

/** @returns {{ keys: Set<string>, problems: string[] }} */
export function extractKeys(root = 'src') {
  const keys = new Set();
  const problems = [];
  for (const file of sourceFiles(root)) {
    const source = readFileSync(file, 'utf8');
    for (const match of source.matchAll(/(?<![\w.$])(t|plural)\(/g)) {
      const at = match.index + match[0].length;
      const where = `${file}:${source.slice(0, match.index).split('\n').length}`;
      if (match[1] === 't') {
        const text = literalAt(source, at);
        if (text) {
          keys.add(text.value);
        } else if (!/^\s*(text|count)\b/.test(source.slice(at))) {
          // i18n.ts itself passes its own parameter on
          problems.push(`${where}: t() needs a string literal as its first argument`);
        }
      } else {
        const comma = source.indexOf(',', at);
        const one = literalAt(source, comma + 1);
        const other = one && literalAt(source, source.indexOf(',', one.end) + 1);
        if (one && other) {
          keys.add(one.value).add(other.value);
        } else if (!/^\s*count\b/.test(source.slice(at))) {
          problems.push(`${where}: plural() needs two string literals after the count`);
        }
      }
    }
  }
  return { keys, problems };
}
