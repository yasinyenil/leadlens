import { DownloadIcon, UserSearchIcon } from 'lucide-react';
import { type FormEvent, useState } from 'react';
import { type Schemas, api, call, errorDetail } from '@/api/client';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { plural, t } from '@/i18n';
import { saveFile } from '@/shared/save-file';
import { ErrorText, Notice } from '@/shared/ui/feedback';
import { Field } from '@/shared/ui/field';

type SubjectRequestResult = Schemas['SubjectRequestResult'];

/** A person record of the export (organization module, docs/12). */
interface FoundPerson {
  organizationId: string;
  organizationName: string;
  fullName: string;
  role?: string | null;
}

interface Query {
  name: string;
  email?: string;
}

/** What an export holds, counted for the summary line. */
export function countHoldings(result: SubjectRequestResult | null) {
  const holdings = result?.holdings ?? {};
  const records = holdings['person'] ?? [];
  const persons = records.filter((r) => r['kind'] === 'person') as unknown as FoundPerson[];
  return {
    persons,
    contacts: records.filter((r) => r['kind'] === 'contact').length,
    notes: holdings['leadActivity']?.length ?? 0,
    pages: holdings['rawDocument']?.length ?? 0,
  };
}

/**
 * Subject requests of docs/12 (S3-05): a person asks what LeadLens stores about them (access) or to have it deleted
 * (erasure, objection). "Find" shows what is stored and offers it as a JSON file for the answer; deleting is per
 * company, because the same name at another company is someone else, or by the email address they gave.
 */
export function SubjectRequests() {
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [result, setResult] = useState<SubjectRequestResult | null>(null);
  /** The query the shown result belongs to, so deleting acts on what is on screen, not on edited fields. */
  const [query, setQuery] = useState<Query | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  /** The pending deletion awaiting its second click: an organization id, or 'email'. */
  const [confirming, setConfirming] = useState<string | null>(null);

  const counts = countHoldings(result);
  const empty = counts.persons.length + counts.contacts + counts.notes + counts.pages === 0;
  const nameError =
    name.trim().length > 0 && name.trim().length < 3 ? t('At least three characters.') : null;

  const lookUp = async (subject: Query) => {
    setBusy(true);
    setError(null);
    setConfirming(null);
    try {
      setResult(
        await call(
          api.POST('/api/v1/compliance/subject-requests', {
            body: {
              type: 'EXPORT',
              name: subject.name,
              ...(subject.email ? { email: subject.email } : {}),
            },
          }),
        ),
      );
    } catch (e) {
      setResult(null);
      setError(errorDetail(e, t('The data could not be looked up.')));
    } finally {
      setBusy(false);
    }
  };

  const find = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (name.trim().length < 3 || busy || !event.currentTarget.checkValidity()) {
      return;
    }
    const subject = { name: name.trim(), email: email.trim() || undefined };
    setQuery(subject);
    setNotice(null);
    await lookUp(subject);
  };

  const download = () => {
    if (!result || !query) {
      return;
    }
    const day = (result.processedAt ?? new Date().toISOString()).slice(0, 10);
    saveFile(
      new Blob([JSON.stringify({ subject: query, ...result }, null, 2)], {
        type: 'application/json',
      }),
      `subject-export-${day}.json`,
    );
  };

  /** At one company (by name) or, with 'email', wherever the address is stored. */
  const erase = async (target: string) => {
    if (!query || busy) {
      return;
    }
    if (confirming !== target) {
      setConfirming(target);
      return;
    }
    setConfirming(null);
    setBusy(true);
    setError(null);
    try {
      const deletion = await call(
        api.POST('/api/v1/compliance/subject-requests', {
          body: {
            type: 'DELETE',
            name: query.name,
            ...(query.email ? { email: query.email } : {}),
            ...(target !== 'email' ? { organizationId: target } : {}),
          },
        }),
      );
      const rows = Object.values(deletion.deleted ?? {}).reduce((sum, n) => sum + n, 0);
      const suppressed = deletion.suppressed ?? [];
      setNotice(
        plural(rows, '1 record deleted or redacted.', '{count} records deleted or redacted.') +
          (suppressed.length
            ? t(' Suppressed from now on: {hints}.', { hints: suppressed.join(', ') })
            : ''),
      );
    } catch (e) {
      setError(errorDetail(e, t('The data could not be deleted.')));
    } finally {
      setBusy(false);
    }
    await lookUp(query);
  };

  return (
    <Card>
      <CardHeader>
        <CardTitle>{t('Subject requests')}</CardTitle>
        <CardDescription>
          {t(
            'Someone asks what LeadLens stores about them, or asks to have it deleted (GDPR Art. 15, 17, 21). Find the data first; the answer can be downloaded as a JSON file.',
          )}
        </CardDescription>
      </CardHeader>
      <CardContent className="grid gap-4">
        <form className="flex flex-wrap items-start gap-4" onSubmit={(event) => void find(event)}>
          <Field label={t('Full name')} error={nameError} className="w-64">
            {(id) => (
              <Input
                id={id}
                maxLength={200}
                placeholder={t('Max Muster')}
                value={name}
                onChange={(event) => setName(event.target.value)}
              />
            )}
          </Field>
          <Field label={t('Email address (optional)')} className="w-72">
            {(id) => (
              <Input
                id={id}
                type="email"
                maxLength={320}
                placeholder={t('max.muster@rheinlager.de')}
                value={email}
                onChange={(event) => setEmail(event.target.value)}
              />
            )}
          </Field>
          <Button type="submit" className="mt-5" disabled={busy}>
            <UserSearchIcon />
            {t('Find data')}
          </Button>
        </form>

        <ErrorText>{error}</ErrorText>
        <Notice>{notice}</Notice>

        {result && (
          <>
            {empty ? (
              <p className="text-sm text-muted-foreground">
                {t('Nothing is stored about this person.')}
              </p>
            ) : (
              <>
                <p className="text-sm">
                  {t('Found: {persons}, {contacts}, {notes} mentioning them, {pages}.', {
                    persons: plural(counts.persons.length, '1 person', '{count} persons'),
                    contacts: plural(
                      counts.contacts,
                      '1 company contact',
                      '{count} company contacts',
                    ),
                    notes: plural(counts.notes, '1 note', '{count} notes'),
                    pages: plural(counts.pages, '1 stored page', '{count} stored pages'),
                  })}
                </p>
                <ul className="grid gap-2 text-sm">
                  {counts.persons.map((person) => (
                    <li
                      key={person.organizationId + person.fullName}
                      className="flex flex-wrap items-center justify-between gap-3"
                    >
                      <span>
                        <strong>{person.fullName}</strong>
                        {person.role && ` · ${person.role}`} · {person.organizationName}
                      </span>
                      <Button
                        variant={confirming === person.organizationId ? 'secondary' : 'ghost'}
                        disabled={busy}
                        onClick={() => void erase(person.organizationId)}
                      >
                        {confirming === person.organizationId
                          ? t('Confirm: delete and suppress')
                          : t('Delete at {organization}', {
                              organization: person.organizationName,
                            })}
                      </Button>
                    </li>
                  ))}
                </ul>
              </>
            )}
            <div className="flex flex-wrap gap-2">
              <Button variant="secondary" onClick={download}>
                <DownloadIcon />
                {t('Download JSON')}
              </Button>
              {query?.email && !empty && (
                <Button
                  variant={confirming === 'email' ? 'secondary' : 'ghost'}
                  disabled={busy}
                  onClick={() => void erase('email')}
                >
                  {confirming === 'email'
                    ? t('Confirm: delete and suppress')
                    : t('Delete everything linked to {email}', { email: query.email })}
                </Button>
              )}
            </div>
          </>
        )}
      </CardContent>
    </Card>
  );
}
