import { useQuery, useQueryClient } from '@tanstack/react-query';
import { BanIcon, Trash2Icon } from 'lucide-react';
import { type FormEvent, useState } from 'react';
import { type Schemas, api, call, errorDetail } from '@/api/client';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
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
import { ErrorText, Notice, PageTitle } from '@/shared/ui/feedback';
import { Field, SelectField } from '@/shared/ui/field';
import { SubjectRequests } from './subject-requests';

type Suppression = Schemas['Suppression'];
type Kind = 'DOMAIN' | 'EMAIL' | 'PHONE' | 'ORG_REGISTER';

/** The kinds an operator adds by hand; "person at a company" comes with subject requests (S3-05). */
const KINDS: { value: Kind; label: string; placeholder: string }[] = [
  { value: 'DOMAIN', label: t('Domain'), placeholder: 'rheinlager.de' },
  { value: 'EMAIL', label: t('Email address'), placeholder: 'info@rheinlager.de' },
  { value: 'PHONE', label: t('Phone number'), placeholder: '+49 2151 123456' },
  { value: 'ORG_REGISTER', label: t('Register number'), placeholder: 'HRB 1234' },
];

const LABELS: Record<string, string> = {
  ...Object.fromEntries(KINDS.map((k) => [k.value, k.label])),
  PERSON_NAME_ORG: t('Person at a company'),
};

function kindLabel(kind: string | undefined): string {
  return (kind && LABELS[kind]) || kind || '';
}

const SUPPRESSIONS = ['suppressions'];

/**
 * The suppression list of docs/12 (S3-03): companies, addresses and numbers that must never be collected or exported
 * again. The server keeps only a hash and a masked hint, so the list shows "in…@rheinlager.de", never the value.
 */
export default function Settings() {
  const queryClient = useQueryClient();
  const [kind, setKind] = useState<Kind>('DOMAIN');
  const [value, setValue] = useState('');
  const [court, setCourt] = useState('');
  const [reason, setReason] = useState('');
  /** Set once Suppress has been pressed, so the missing fields are marked only after the first attempt. */
  const [attempted, setAttempted] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  /** The entry whose removal waits for a second click. */
  const [confirming, setConfirming] = useState<string | null>(null);

  const list = useQuery({
    queryKey: SUPPRESSIONS,
    queryFn: () => call(api.GET('/api/v1/compliance/suppressions')),
  });
  const entries = list.data ?? [];
  const isRegister = kind === 'ORG_REGISTER';
  const required = (text: string) =>
    attempted && !text.trim() ? t('This field is required.') : null;

  const add = async (event: FormEvent) => {
    event.preventDefault();
    setAttempted(true);
    if (saving || !value.trim() || !reason.trim() || (isRegister && !court.trim())) {
      return;
    }
    setSaving(true);
    setError(null);
    setNotice(null);
    try {
      const entry = await call(
        api.POST('/api/v1/compliance/suppressions', {
          body: {
            kind,
            value: isRegister ? `${court.trim()}|${value.trim()}` : value.trim(),
            reason: reason.trim(),
          },
        }),
      );
      queryClient.setQueryData<Suppression[]>(SUPPRESSIONS, (rows) => [entry, ...(rows ?? [])]);
      setNotice(
        t('{kind} {hint} is suppressed from now on.', { kind: kindLabel(kind), hint: entry.hint }),
      );
      setValue('');
      setCourt('');
      setReason('');
      setAttempted(false);
    } catch (e) {
      setError(errorDetail(e, t('The entry could not be added.')));
    } finally {
      setSaving(false);
    }
  };

  const remove = async (entry: Suppression) => {
    if (!entry.id) {
      return;
    }
    if (confirming !== entry.id) {
      setConfirming(entry.id);
      return;
    }
    setConfirming(null);
    setError(null);
    setNotice(null);
    try {
      await call(
        api.DELETE('/api/v1/compliance/suppressions/{id}', { params: { path: { id: entry.id } } }),
      );
      queryClient.setQueryData<Suppression[]>(SUPPRESSIONS, (rows) =>
        rows?.filter((row) => row.id !== entry.id),
      );
      setNotice(
        t('{kind} {hint} can be collected again.', {
          kind: kindLabel(entry.kind),
          hint: entry.hint,
        }),
      );
    } catch (e) {
      setError(errorDetail(e, t('The entry could not be removed.')));
    }
  };

  return (
    <>
      <PageTitle>{t('Settings')}</PageTitle>

      <Card>
        <CardHeader>
          <CardTitle>{t('Suppression list')}</CardTitle>
          <CardDescription>
            {t(
              'Companies, addresses and numbers that asked not to be contacted. LeadLens stops collecting them and leaves them out of every export. Only a masked hint is stored, never the value.',
            )}
          </CardDescription>
        </CardHeader>
        <CardContent className="grid gap-4">
          <form className="flex flex-wrap items-start gap-4" onSubmit={(event) => void add(event)}>
            <SelectField
              className="w-44"
              label={t('Kind')}
              value={kind}
              onChange={(next) => setKind(next as Kind)}
              options={KINDS}
            />
            {isRegister && (
              <Field label={t('Register court')} error={required(court)} className="w-44">
                {(id) => (
                  <Input
                    id={id}
                    maxLength={100}
                    placeholder={t('Krefeld')}
                    value={court}
                    onChange={(event) => setCourt(event.target.value)}
                  />
                )}
              </Field>
            )}
            <Field label={t('Value')} error={required(value)} className="w-64">
              {(id) => (
                <Input
                  id={id}
                  maxLength={300}
                  placeholder={KINDS.find((k) => k.value === kind)?.placeholder}
                  value={value}
                  onChange={(event) => setValue(event.target.value)}
                />
              )}
            </Field>
            <Field label={t('Reason')} error={required(reason)} className="min-w-64 flex-1">
              {(id) => (
                <Input
                  id={id}
                  maxLength={500}
                  placeholder={t('Objection by email on 26.09.2026')}
                  value={reason}
                  onChange={(event) => setReason(event.target.value)}
                />
              )}
            </Field>
            <Button type="submit" className="mt-5" disabled={saving}>
              <BanIcon />
              {t('Suppress')}
            </Button>
          </form>

          <ErrorText>
            {error ?? (list.isError ? t('The suppression list could not be loaded.') : null)}
          </ErrorText>
          <Notice>{notice}</Notice>

          {entries.length > 0 ? (
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>{t('Kind')}</TableHead>
                  <TableHead>{t('Entry')}</TableHead>
                  <TableHead>{t('Reason')}</TableHead>
                  <TableHead>{t('Added by')}</TableHead>
                  <TableHead>{t('Added')}</TableHead>
                  <TableHead>
                    <span className="sr-only">{t('Actions')}</span>
                  </TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {entries.map((entry) => (
                  <TableRow key={entry.id}>
                    <TableCell>{kindLabel(entry.kind)}</TableCell>
                    <TableCell>{entry.hint}</TableCell>
                    <TableCell className="whitespace-normal">{entry.reason}</TableCell>
                    <TableCell>{entry.createdBy ?? '—'}</TableCell>
                    <TableCell>{dateTime(entry.createdAt)}</TableCell>
                    <TableCell className="text-right">
                      {confirming === entry.id ? (
                        <Button variant="secondary" onClick={() => void remove(entry)}>
                          {t('Confirm removal')}
                        </Button>
                      ) : (
                        <Button
                          variant="ghost"
                          size="icon"
                          aria-label={t('Remove {value}', { value: entry.hint })}
                          onClick={() => void remove(entry)}
                        >
                          <Trash2Icon />
                        </Button>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          ) : (
            list.isSuccess && (
              <p className="text-sm text-muted-foreground">{t('Nothing is suppressed yet.')}</p>
            )
          )}
        </CardContent>
      </Card>

      <SubjectRequests />
    </>
  );
}
