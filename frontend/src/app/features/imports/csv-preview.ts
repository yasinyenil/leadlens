/**
 * Reads the first rows of a CSV in the browser, so the column mapping can be chosen before anything is uploaded
 * (S2-10). The server parses the whole file again with the same rules: separator ; , or tab (the most frequent one
 * in the header, outside quotes), UTF-8 or else Windows-1252 as German Excel saves it.
 */
export interface CsvPreview {
  readonly delimiter: string;
  readonly encoding: 'UTF-8' | 'windows-1252';
  readonly columns: string[];
  readonly rows: string[][];
}

/** The LeadLens fields a column can be mapped to, in form order; only name is required. */
export const CSV_FIELDS = [
  {
    key: 'name',
    label: $localize`Company name`,
    hints: ['firma', 'name', 'unternehmen', 'company', 'aussteller', 'firmenname'],
  },
  {
    key: 'website',
    label: $localize`Website`,
    hints: ['website', 'internet', 'homepage', 'url', 'web', 'www'],
  },
  {
    key: 'street',
    label: $localize`Street`,
    hints: ['straße', 'strasse', 'street', 'adresse', 'anschrift'],
  },
  {
    key: 'postalCode',
    label: $localize`Postal code`,
    hints: ['plz', 'postleitzahl', 'zip', 'postal code', 'postcode'],
  },
  { key: 'city', label: $localize`City`, hints: ['ort', 'stadt', 'city', 'town'] },
  { key: 'phone', label: $localize`Phone`, hints: ['telefon', 'tel', 'phone', 'telefonnummer'] },
  { key: 'email', label: $localize`Email`, hints: ['e-mail', 'email', 'mail'] },
  {
    key: 'description',
    label: $localize`Description`,
    hints: ['beschreibung', 'description', 'tätigkeit', 'branche'],
  },
] as const;

export type CsvField = (typeof CSV_FIELDS)[number]['key'];

export function readPreview(bytes: ArrayBuffer, maxRows = 5): CsvPreview {
  const { text, encoding } = decode(bytes);
  const delimiter = detectDelimiter(text);
  const records = parse(text, delimiter, maxRows + 1);
  const [columns = [], ...rows] = records;
  return { delimiter, encoding, columns, rows };
}

/** For each field the first column whose header matches one of its hints, compared without case and spaces. */
export function suggestMapping(columns: string[]): Partial<Record<CsvField, string>> {
  const mapping: Partial<Record<CsvField, string>> = {};
  const taken = new Set<string>();
  for (const field of CSV_FIELDS) {
    const column = columns.find(
      (c) => !taken.has(c) && (field.hints as readonly string[]).includes(normalise(c)),
    );
    if (column) {
      mapping[field.key] = column;
      taken.add(column);
    }
  }
  return mapping;
}

export function detectDelimiter(text: string): string {
  const header = text.split(/\r?\n/, 1)[0] ?? '';
  let best = ',';
  let bestCount = 0;
  for (const candidate of [';', ',', '\t']) {
    let count = 0;
    let quoted = false;
    for (const c of header) {
      if (c === '"') {
        quoted = !quoted;
      } else if (c === candidate && !quoted) {
        count++;
      }
    }
    if (count > bestCount) {
      best = candidate;
      bestCount = count;
    }
  }
  return best;
}

/** RFC 4180: quotes, doubled quotes and line breaks inside quotes; stops after maxRecords. */
export function parse(text: string, delimiter: string, maxRecords: number): string[][] {
  const records: string[][] = [];
  let record: string[] = [];
  let field = '';
  let quoted = false;
  for (let i = 0; i < text.length && records.length < maxRecords; i++) {
    const c = text[i];
    if (quoted) {
      if (c === '"' && text[i + 1] === '"') {
        field += '"';
        i++;
      } else if (c === '"') {
        quoted = false;
      } else {
        field += c;
      }
    } else if (c === '"') {
      quoted = true;
    } else if (c === delimiter) {
      record.push(field.trim());
      field = '';
    } else if (c === '\n' || c === '\r') {
      if (c === '\r' && text[i + 1] === '\n') {
        i++;
      }
      record.push(field.trim());
      field = '';
      if (record.some((value) => value !== '')) {
        records.push(record);
      }
      record = [];
    } else {
      field += c;
    }
  }
  if (records.length < maxRecords && (field !== '' || record.length > 0)) {
    record.push(field.trim());
    if (record.some((value) => value !== '')) {
      records.push(record);
    }
  }
  return records;
}

function decode(bytes: ArrayBuffer): { text: string; encoding: 'UTF-8' | 'windows-1252' } {
  try {
    // fatal: throws on invalid UTF-8 instead of inserting replacement characters; the BOM is dropped
    return { text: new TextDecoder('utf-8', { fatal: true }).decode(bytes), encoding: 'UTF-8' };
  } catch {
    return { text: new TextDecoder('windows-1252').decode(bytes), encoding: 'windows-1252' };
  }
}

function normalise(header: string): string {
  return header.trim().toLowerCase().replace(/\s+/g, ' ');
}
