import { describe, expect, it } from 'vitest';
import { detectDelimiter, parse, readPreview, suggestMapping } from './csv-preview';

const encode = (text: string) => new TextEncoder().encode(text).buffer as ArrayBuffer;

/** "Köln" as German Excel saves it: ö is the single byte 0xF6. */
const windows1252 = (text: string) =>
  new Uint8Array([...text].map((c) => c.charCodeAt(0))).buffer as ArrayBuffer;

describe('csv preview', () => {
  it('reads a semicolon file with quotes and a line break inside a cell', () => {
    const preview = readPreview(
      encode('Firma;Ort\n"Rheinlager; Krefeld GmbH";Krefeld\n"Kühlhaus\nKöln";Köln\n'),
    );

    expect(preview.delimiter).toBe(';');
    expect(preview.encoding).toBe('UTF-8');
    expect(preview.columns).toEqual(['Firma', 'Ort']);
    expect(preview.rows).toEqual([
      ['Rheinlager; Krefeld GmbH', 'Krefeld'],
      ['Kühlhaus\nKöln', 'Köln'],
    ]);
  });

  it('falls back to Windows-1252 when the bytes are not UTF-8', () => {
    const preview = readPreview(windows1252('Firma;Ort\nMuster GmbH;Köln\n'));

    expect(preview.encoding).toBe('windows-1252');
    expect(preview.rows[0]).toEqual(['Muster GmbH', 'Köln']);
  });

  it('stops after the requested number of rows', () => {
    const lines = ['Firma', ...Array.from({ length: 50 }, (_, i) => `Firma ${i}`)].join('\n');

    expect(readPreview(encode(lines), 3).rows).toHaveLength(3);
  });

  it('skips empty lines and handles doubled quotes', () => {
    expect(parse('a,b\n\n"say ""hi""",2\r\n', ',', 10)).toEqual([
      ['a', 'b'],
      ['say "hi"', '2'],
    ]);
  });

  it('detects tabs and commas', () => {
    expect(detectDelimiter('Firma\tOrt\tPLZ')).toBe('\t');
    expect(detectDelimiter('Firma,Ort')).toBe(',');
  });

  it('suggests a column for the fields it recognises', () => {
    expect(
      suggestMapping(['Aussteller', 'Straße', 'PLZ', 'Ort', 'Telefon', 'Homepage', 'Halle']),
    ).toEqual({
      name: 'Aussteller',
      street: 'Straße',
      postalCode: 'PLZ',
      city: 'Ort',
      phone: 'Telefon',
      website: 'Homepage',
    });
  });
});
