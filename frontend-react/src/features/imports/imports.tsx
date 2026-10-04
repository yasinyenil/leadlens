import { useQuery, useQueryClient } from '@tanstack/react-query';
import { UploadIcon } from 'lucide-react';
import { type ChangeEvent, useRef, useState } from 'react';
import { Link } from 'react-router';
import { type Schemas, api, call, errorDetail } from '@/api/client';
import { Button } from '@/components/ui/button';
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { t } from '@/i18n';
import { dateTime } from '@/shared/format';
import { ErrorText, LoadingBar, PageTitle, WithLink } from '@/shared/ui/feedback';
import { Field, SelectField } from '@/shared/ui/field';
import { useCampaigns } from '@/shared/use-campaigns';
import {
  CSV_FIELDS,
  type CsvField,
  type CsvPreview,
  readPreview,
  suggestMapping,
} from './csv-preview';

type CsvImport = Schemas['CsvImport'];

/** docs/08 row 4. */
const MAX_BYTES = 10 * 1024 * 1024;

const NO_MAPPING = Object.fromEntries(CSV_FIELDS.map((f) => [f.key, ''])) as Record<
  CsvField,
  string
>;

/** FileReader rather than Blob.arrayBuffer(): the latter is missing from some test DOMs. */
function readBytes(file: File): Promise<ArrayBuffer> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result as ArrayBuffer);
    reader.onerror = () => reject(reader.error);
    reader.readAsArrayBuffer(file);
  });
}

/**
 * The CSV import of docs/11 (S2-10): a list the operator legitimately has, e.g. a trade fair's exhibitors, with a
 * label saying where it comes from. The first rows are read in the browser, so the columns can be mapped before
 * anything is uploaded; the upload then runs every row through the same pipeline as OpenStreetMap.
 */
export default function Imports() {
  const queryClient = useQueryClient();
  const campaigns = useCampaigns();
  const fileInput = useRef<HTMLInputElement>(null);

  const [chosenCampaign, setChosenCampaign] = useState('');
  const [sourceLabel, setSourceLabel] = useState('');
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState<CsvPreview | null>(null);
  /** One entry per LeadLens field; the value is a CSV column, '' for "not in this file". */
  const [mapping, setMapping] = useState(NO_MAPPING);
  const [result, setResult] = useState<CsvImport | null>(null);
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const campaignId = chosenCampaign || campaigns.data?.[0]?.id || '';

  const historyKey = ['imports', campaignId];
  const history = useQuery({
    queryKey: historyKey,
    enabled: campaignId !== '',
    queryFn: () =>
      call(api.GET('/api/v1/campaigns/{campaignId}/imports', { params: { path: { campaignId } } })),
  });

  const mappedFields = CSV_FIELDS.filter((field) => mapping[field.key]);
  const canImport =
    !uploading && !!preview && !!campaignId && !!sourceLabel.trim() && !!mapping.name;

  const chooseFile = async (event: ChangeEvent<HTMLInputElement>) => {
    const chosen = event.target.files?.[0] ?? null;
    setResult(null);
    setError(null);
    setPreview(null);
    setFile(null);
    if (!chosen) {
      return;
    }
    if (chosen.size > MAX_BYTES) {
      setError(
        t('{name} is larger than 10 MB. Split it into smaller files.', { name: chosen.name }),
      );
      return;
    }
    const read = readPreview(await readBytes(chosen));
    if (read.columns.length === 0) {
      setError(t('{name} has no header row.', { name: chosen.name }));
      return;
    }
    setFile(chosen);
    setPreview(read);
    setMapping({ ...NO_MAPPING, ...suggestMapping(read.columns) });
  };

  /** A preview cell: the value of the column mapped to this field. */
  const cell = (row: string[], field: CsvField) => {
    const index = preview?.columns.indexOf(mapping[field]) ?? -1;
    return index >= 0 ? (row[index] ?? '') : '';
  };

  const upload = async () => {
    if (!file || !preview || !canImport) {
      return;
    }
    setUploading(true);
    setError(null);
    try {
      const imported = await call(
        api.POST('/api/v1/imports/csv', {
          params: {
            query: {
              campaignId,
              sourceLabel: sourceLabel.trim(),
              mapping: JSON.stringify(
                Object.fromEntries(Object.entries(mapping).filter(([, column]) => column)),
              ),
              delimiter: preview.delimiter,
            },
          },
          // the contract types a binary part as a string; the browser sends the file as multipart/form-data
          body: { file: file as unknown as string },
          bodySerializer: (body) => {
            const form = new FormData();
            form.append('file', (body as unknown as { file: File }).file);
            return form;
          },
        }),
      );
      setResult(imported);
      queryClient.setQueryData<CsvImport[]>(historyKey, (rows) => [imported, ...(rows ?? [])]);
    } catch (e) {
      setError(errorDetail(e, t('The file could not be imported.')));
    } finally {
      setUploading(false);
    }
  };

  return (
    <>
      <PageTitle>{t('Import a list')}</PageTitle>
      <p className="max-w-prose text-sm text-muted-foreground">
        {t(
          "A CSV you are allowed to use, such as a trade fair's exhibitor list or your own CRM export. Every row with a company name becomes a lead of the campaign, and runs through the same checks as the other sources.",
        )}
      </p>

      <div className="flex flex-wrap items-start gap-4">
        <SelectField
          className="w-64"
          label={t('Campaign')}
          value={campaignId}
          onChange={setChosenCampaign}
          options={(campaigns.data ?? []).map((c) => ({ value: c.id!, label: c.name ?? '' }))}
        />
        <Field
          className="w-80"
          label={t('Where the list comes from')}
          hint={t('Shown as the source of every company it adds')}
        >
          {(id) => (
            <Input
              id={id}
              maxLength={200}
              placeholder={t('LogiMAT 2026 exhibitors')}
              value={sourceLabel}
              onChange={(event) => setSourceLabel(event.target.value)}
            />
          )}
        </Field>
        <div className="mt-5 flex items-center gap-3 text-sm">
          <Button variant="secondary" onClick={() => fileInput.current?.click()}>
            <UploadIcon />
            {t('Choose CSV file')}
          </Button>
          <input
            ref={fileInput}
            hidden
            type="file"
            accept=".csv,text/csv"
            aria-label={t('CSV file')}
            onChange={(event) => void chooseFile(event)}
          />
          {file ? (
            <span>{file.name}</span>
          ) : (
            <span className="text-muted-foreground">
              {t('UTF-8 or Excel (Windows-1252), up to 10 MB')}
            </span>
          )}
        </div>
      </div>

      <ErrorText>
        {error ?? (campaigns.isError ? t('The campaigns could not be loaded.') : null)}
      </ErrorText>

      {preview && (
        <Card>
          <CardHeader>
            <CardTitle>{t('Columns')}</CardTitle>
            <CardDescription>
              {t('{count} columns, separated by {separator}, {encoding}', {
                count: preview.columns.length,
                separator: preview.delimiter === '\t' ? t('tabs') : `"${preview.delimiter}"`,
                encoding: preview.encoding,
              })}
            </CardDescription>
          </CardHeader>
          <CardContent className="grid gap-4">
            <div className="grid grid-cols-[repeat(auto-fill,minmax(12rem,1fr))] gap-4">
              {CSV_FIELDS.map((field) => (
                <SelectField
                  key={field.key}
                  label={field.label + (field.key === 'name' ? ' *' : '')}
                  value={mapping[field.key]}
                  onChange={(column) =>
                    setMapping((current) => ({ ...current, [field.key]: column }))
                  }
                  options={[
                    { value: '', label: t('— not in this file —') },
                    ...[...new Set(preview.columns)]
                      .filter((column) => column !== '')
                      .map((column) => ({ value: column, label: column })),
                  ]}
                />
              ))}
            </div>

            {mappedFields.length > 0 && (
              <>
                <h3 className="text-sm font-medium">{t('First rows as they will be read')}</h3>
                <Table>
                  <TableHeader>
                    <TableRow>
                      {mappedFields.map((field) => (
                        <TableHead key={field.key}>{field.label}</TableHead>
                      ))}
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {preview.rows.map((row, index) => (
                      <TableRow key={index}>
                        {mappedFields.map((field) => (
                          <TableCell key={field.key}>{cell(row, field.key)}</TableCell>
                        ))}
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </>
            )}
            {uploading && <LoadingBar label={t('Importing')} />}
          </CardContent>
          <CardFooter>
            <Button disabled={!canImport} onClick={() => void upload()}>
              {t('Import')}
            </Button>
          </CardFooter>
        </Card>
      )}

      {result && (
        <Card role="status">
          <CardHeader>
            <CardTitle>{t('{file} imported', { file: result.fileName })}</CardTitle>
          </CardHeader>
          <CardContent className="grid gap-2 text-sm">
            <p>
              {t('{total} rows: {stored} new, {unchanged} already imported, {skipped} skipped.', {
                total: result.rowsTotal,
                stored: result.rowsStored,
                unchanged: result.rowsUnchanged,
                skipped: result.rowsSkipped,
              })}
            </p>
            {result.errors?.length ? (
              <ul className="list-disc pl-5 text-muted-foreground">
                {result.errors.map((problem, index) => (
                  <li key={index}>{problem}</li>
                ))}
              </ul>
            ) : null}
            <p>
              <WithLink
                text={t('The companies appear on the {link} as they are processed.')}
                link={
                  <Link to="/leads" className="underline underline-offset-4">
                    {t('leads page')}
                  </Link>
                }
              />
            </p>
          </CardContent>
        </Card>
      )}

      {history.data?.length ? (
        <>
          <h2 className="text-lg font-semibold">{t('Earlier imports')}</h2>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>{t('Imported')}</TableHead>
                <TableHead>{t('Source')}</TableHead>
                <TableHead>{t('File')}</TableHead>
                <TableHead>{t('New / already / skipped')}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {history.data.map((entry) => (
                <TableRow key={entry.id}>
                  <TableCell>{dateTime(entry.createdAt)}</TableCell>
                  <TableCell>{entry.sourceLabel}</TableCell>
                  <TableCell>{entry.fileName}</TableCell>
                  <TableCell>
                    {entry.rowsStored} / {entry.rowsUnchanged} / {entry.rowsSkipped}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </>
      ) : null}
    </>
  );
}
