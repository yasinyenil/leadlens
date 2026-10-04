import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  GlobeIcon,
  IdCardIcon,
  type LucideIcon,
  MailIcon,
  PencilIcon,
  PhoneIcon,
  Trash2Icon,
} from 'lucide-react';
import { type FormEvent, type ReactNode, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router';
import { type Schemas, api, call } from '@/api/client';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { t } from '@/i18n';
import { mediumDate } from '@/shared/format';
import { ErrorText, LoadingBar, Notice, Tip } from '@/shared/ui/feedback';
import { Field, SelectField } from '@/shared/ui/field';
import { ProvenanceIcon } from '@/shared/ui/provenance-icon';
import { LeadPanel } from './lead-panel';
import { OrganizationEditDialog } from './organization-edit-dialog';

type OrganizationProfile = Schemas['OrganizationProfile'];
type FieldProvenance = Schemas['FieldProvenance'];

function contactIcon(type: string | undefined): LucideIcon {
  return type === 'EMAIL' ? MailIcon : type === 'PHONE' ? PhoneIcon : GlobeIcon;
}

/** docs/07 signal types, in the words the operator uses. */
function signalLabel(type: string | undefined): string {
  switch (type) {
    case 'JOB_POSTING':
      return t('Job posting');
    case 'NEW_LOCATION':
      return t('New location');
    case 'WEBSITE_CHANGE':
      return t('Website change');
    case 'MANUAL':
      return t('Note');
    default:
      return type ?? '';
  }
}

function Panel({
  title,
  className,
  children,
}: {
  title: string;
  className?: string;
  children: ReactNode;
}) {
  return (
    <Card className={className}>
      <CardHeader>
        <CardTitle>{title}</CardTitle>
      </CardHeader>
      <CardContent className="grid gap-2 text-sm">{children}</CardContent>
    </Card>
  );
}

/**
 * The organization profile of docs/11: what we know about a company and, next to every field, where it came from.
 *
 * Everything shown is something a source actually said. The sales side (status, notes) sits on top in its own
 * panel (S3-01), because it belongs to the campaign's lead, not to the company.
 */
export default function Organization() {
  const { id = '' } = useParams();
  // Keyed by the company: a "similar company" link stays on this route, and must not inherit the notices and the
  // half-typed forms of the company it came from.
  return <Profile key={id} id={id} />;
}

function Profile({ id }: { id: string }) {
  const queryClient = useQueryClient();
  const profileKey = useMemo(() => ['organization', id], [id]);

  const profile = useQuery({
    queryKey: profileKey,
    queryFn: () => call(api.GET('/api/v1/organizations/{id}', { params: { path: { id } } })),
  });
  // Loaded separately (S2-04): an organization not embedded yet simply has none, and the profile never waits.
  const similar = useQuery({
    queryKey: ['organization-similar', id],
    queryFn: () =>
      call(
        api.GET('/api/v1/organizations/{id}/similar', {
          params: { path: { id }, query: { limit: 8 } },
        }),
      ),
  });

  const [editing, setEditing] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [contactType, setContactType] = useState('WEBSITE');
  const [contactValue, setContactValue] = useState('');
  const [address, setAddress] = useState({ street: '', postalCode: '', city: '' });

  const organization = profile.data;

  /** The newest provenance entry per field, which is the one the icons show. */
  const latestByField = useMemo(() => {
    const byField = new Map<string, FieldProvenance>();
    for (const entry of organization?.provenance ?? []) {
      if (entry.field && !byField.has(entry.field)) {
        byField.set(entry.field, entry);
      }
    }
    return byField;
  }, [organization]);
  const source = (field: string) => <ProvenanceIcon entry={latestByField.get(field)} />;

  /**
   * S3-18: the sources are often almost right. Every correction answers with the whole profile, so there is
   * nothing to merge by hand and the page never guesses what was saved.
   */
  const change = async (write: () => Promise<OrganizationProfile>, whenFailed: string) => {
    setError(null);
    setNotice(null);
    setSaving(true);
    try {
      queryClient.setQueryData(profileKey, await write());
      setNotice(t('Saved.'));
      return true;
    } catch {
      setError(whenFailed);
      return false;
    } finally {
      setSaving(false);
    }
  };

  const addContact = async (event: FormEvent) => {
    event.preventDefault();
    const value = contactValue.trim();
    if (!value) {
      return;
    }
    const added = await change(
      () =>
        call(
          api.POST('/api/v1/organizations/{id}/contacts', {
            params: { path: { id } },
            body: { type: contactType, value },
          }),
        ),
      t('The contact could not be added.'),
    );
    if (added) {
      setContactValue('');
    }
  };

  const addLocation = async (event: FormEvent) => {
    event.preventDefault();
    if (!(address.street || address.postalCode || address.city).trim()) {
      return;
    }
    const added = await change(
      () =>
        call(
          api.POST('/api/v1/organizations/{id}/locations', {
            params: { path: { id } },
            body: {
              street: address.street.trim(),
              postalCode: address.postalCode.trim(),
              city: address.city.trim(),
            },
          }),
        ),
      t('The address could not be added.'),
    );
    if (added) {
      setAddress({ street: '', postalCode: '', city: '' });
    }
  };

  const register =
    organization?.registerCourt && organization.registerNumber
      ? `${organization.registerCourt} · ${organization.registerNumber}`
      : null;
  const notKnown = t('not known');

  return (
    <>
      {profile.isPending && <LoadingBar label={t('Loading organization')} />}
      <ErrorText>{profile.isError ? t('This organization could not be loaded.') : error}</ErrorText>

      {organization && (
        <>
          <header>
            <h1 className="text-2xl font-semibold tracking-tight">
              {organization.name}
              {source('name')}
              <Tip text={t('Correct the company')}>
                <Button
                  variant="ghost"
                  size="icon"
                  className="ml-1 align-middle"
                  aria-label={t('Correct the company')}
                  disabled={saving}
                  onClick={() => setEditing(true)}
                >
                  <PencilIcon />
                </Button>
              </Tip>
            </h1>
            {organization.legalForm && (
              <span className="text-sm text-muted-foreground">
                {organization.legalForm}
                {source('legal_form')}
              </span>
            )}
            {organization.staffingAgency && (
              <p
                role="note"
                className="mt-2 flex w-fit items-center gap-2 rounded-lg bg-sky-100 px-3 py-2 text-sm text-sky-900 dark:bg-sky-950 dark:text-sky-200"
              >
                <IdCardIcon className="size-4" aria-hidden="true" />
                {t('Staffing agency: its job postings are not counted as its own hiring.')}
                {source('is_staffing_agency')}
              </p>
            )}
          </header>

          <Notice>{notice}</Notice>

          {organization.description && (
            <p className="max-w-prose text-sm">
              {organization.description}
              {source('description')}
            </p>
          )}

          <LeadPanel organizationId={id} />

          <div className="grid grid-cols-[repeat(auto-fit,minmax(20rem,1fr))] gap-4">
            <Panel title={t('Legal identity')}>
              <dl className="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-1.5">
                <dt className="text-muted-foreground">{t('Commercial register')}</dt>
                <dd>
                  {register ?? notKnown}
                  {source('register_number')}
                </dd>
                <dt className="text-muted-foreground">{t('VAT identification number')}</dt>
                <dd>
                  {organization.vatId ?? notKnown}
                  {source('vat_id')}
                </dd>
                <dt className="text-muted-foreground">{t('Domain')}</dt>
                <dd>
                  {organization.domain ?? notKnown}
                  {source('domain')}
                </dd>
                <dt className="text-muted-foreground">{t('Employees')}</dt>
                <dd>
                  {organization.employeeRange ?? notKnown}
                  {source('employee_range')}
                </dd>
              </dl>
            </Panel>

            <Panel title={t('Locations')}>
              {(organization.locations ?? []).map((location) => (
                <div key={location.id} className="flex items-start justify-between gap-2">
                  <span>
                    {location.street && (
                      <>
                        {location.street}
                        <br />
                      </>
                    )}
                    {location.postalCode} {location.city}
                    {source('location')}
                    {!location.latitude && (
                      <span className="block text-xs text-muted-foreground">
                        {t('coordinates are being looked up')}
                      </span>
                    )}
                  </span>
                  <Button
                    variant="ghost"
                    size="icon"
                    aria-label={t('Remove the address in {city}', { city: location.city })}
                    disabled={saving}
                    onClick={() =>
                      void change(
                        () =>
                          call(
                            api.DELETE('/api/v1/organizations/{id}/locations/{locationId}', {
                              params: { path: { id, locationId: location.id! } },
                            }),
                          ),
                        t('The address could not be removed.'),
                      )
                    }
                  >
                    <Trash2Icon />
                  </Button>
                </div>
              ))}
              {organization.locations?.length ? null : <p>{t('No address known.')}</p>}
              <form
                className="mt-1 flex flex-wrap items-end gap-2 border-t pt-3"
                onSubmit={(event) => void addLocation(event)}
              >
                <Field label={t('Street')} className="min-w-32 flex-1">
                  {(fieldId) => (
                    <Input
                      id={fieldId}
                      value={address.street}
                      onChange={(event) =>
                        setAddress((current) => ({ ...current, street: event.target.value }))
                      }
                    />
                  )}
                </Field>
                <Field label={t('Postal code')} className="w-24">
                  {(fieldId) => (
                    <Input
                      id={fieldId}
                      value={address.postalCode}
                      onChange={(event) =>
                        setAddress((current) => ({ ...current, postalCode: event.target.value }))
                      }
                    />
                  )}
                </Field>
                <Field label={t('City')} className="min-w-32 flex-1">
                  {(fieldId) => (
                    <Input
                      id={fieldId}
                      value={address.city}
                      onChange={(event) =>
                        setAddress((current) => ({ ...current, city: event.target.value }))
                      }
                    />
                  )}
                </Field>
                <Button type="submit" variant="secondary" disabled={saving}>
                  {t('Add address')}
                </Button>
              </form>
            </Panel>

            <Panel title={t('Contact')}>
              <ul className="grid gap-1">
                {(organization.contacts ?? []).map((contact) => {
                  const Icon = contactIcon(contact.type);
                  return (
                    <li key={contact.id} className="flex items-center gap-3">
                      <Icon className="size-4 text-muted-foreground" aria-hidden="true" />
                      <span className="min-w-0 flex-1 break-words">{contact.value}</span>
                      <Button
                        variant="ghost"
                        size="icon"
                        aria-label={t('Remove {value}', { value: contact.value })}
                        disabled={saving}
                        onClick={() =>
                          void change(
                            () =>
                              call(
                                api.DELETE('/api/v1/organizations/{id}/contacts/{contactId}', {
                                  params: { path: { id, contactId: contact.id! } },
                                }),
                              ),
                            t('The contact could not be removed.'),
                          )
                        }
                      >
                        <Trash2Icon />
                      </Button>
                    </li>
                  );
                })}
              </ul>
              {organization.contacts?.length ? null : <p>{t('No contact details known.')}</p>}
              <form
                className="mt-1 flex flex-wrap items-end gap-2 border-t pt-3"
                onSubmit={(event) => void addContact(event)}
              >
                <SelectField
                  className="w-36"
                  label={t('Kind')}
                  value={contactType}
                  onChange={setContactType}
                  options={[
                    { value: 'WEBSITE', label: t('Website') },
                    { value: 'EMAIL', label: t('Email') },
                    { value: 'PHONE', label: t('Phone') },
                    { value: 'FAX', label: t('Fax') },
                    { value: 'FORM_URL', label: t('Contact form') },
                  ]}
                />
                <Field label={t('Value')} className="min-w-32 flex-1">
                  {(fieldId) => (
                    <Input
                      id={fieldId}
                      placeholder="https://example.de"
                      value={contactValue}
                      onChange={(event) => setContactValue(event.target.value)}
                    />
                  )}
                </Field>
                <Button type="submit" variant="secondary" disabled={saving}>
                  {t('Add')}
                </Button>
              </form>
            </Panel>

            <Panel title={t('People')}>
              {(organization.people ?? []).map((person) => (
                <p key={person.fullName}>
                  {person.fullName} <span className="text-muted-foreground">{person.role}</span>
                  {source(`person:${person.fullName ?? ''}`)}
                </p>
              ))}
              {organization.people?.length ? null : (
                <p>{t('Nobody named on the Impressum yet.')}</p>
              )}
            </Panel>

            <Panel title={t('Categories')}>
              {organization.wzCode && (
                <p>
                  {t('WZ {code} · {label}', {
                    code: organization.wzCode,
                    label: organization.wzLabel,
                  })}
                  {source('wz_code')}
                </p>
              )}
              {organization.categories?.length ? (
                <ul aria-label={t('Categories')} className="flex flex-wrap gap-1.5">
                  {organization.categories.map((category, index) => (
                    <li key={index}>
                      <Badge variant="secondary">{category.label}</Badge>
                    </li>
                  ))}
                </ul>
              ) : (
                !organization.wzCode && <p>{t('Not categorized yet.')}</p>
              )}
            </Panel>

            <Panel title={t('Signals')}>
              {(organization.signals ?? []).map((signal, index) => (
                <p key={index}>
                  <span className="inline-block min-w-28 text-muted-foreground tabular-nums">
                    {mediumDate(signal.occurredAt)}
                  </span>
                  {signal.url ? (
                    <a
                      href={signal.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="underline underline-offset-4"
                    >
                      {signal.title}
                    </a>
                  ) : (
                    signal.title
                  )}{' '}
                  <span className="text-muted-foreground">{signalLabel(signal.type)}</span>
                </p>
              ))}
              {organization.signals?.length ? null : (
                <p>
                  {t(
                    'No signals yet. Job postings appear here once the campaign searches Jobsuche.',
                  )}
                </p>
              )}
            </Panel>

            <Panel title={t('Similar companies')}>
              {(similar.data ?? []).map((other) => (
                <p key={other.organizationId} className="flex items-baseline gap-2">
                  <Link
                    to={`/organizations/${other.organizationId}`}
                    className="underline underline-offset-4"
                  >
                    {other.name}
                  </Link>
                  {other.city && <span className="text-muted-foreground">{other.city}</span>}
                  <Tip text={t('Similarity of what we know about both')}>
                    <span className="ml-auto text-muted-foreground tabular-nums">
                      {Math.round((other.similarity ?? 0) * 100)} %
                    </span>
                  </Tip>
                </p>
              ))}
              {similar.data?.length ? null : (
                <p>{t('None yet. Companies are compared a few minutes after they are found.')}</p>
              )}
            </Panel>

            {organization.aliases?.length ? (
              <Panel title={t('Also known as')}>
                <ul className="flex flex-wrap gap-1.5">
                  {organization.aliases.map((alias) => (
                    <li key={alias}>
                      <Badge variant="secondary">{alias}</Badge>
                    </li>
                  ))}
                </ul>
              </Panel>
            ) : null}

            <Panel title={t('Where this came from')} className="col-span-full">
              <table className="w-full border-collapse text-left">
                <thead>
                  <tr className="border-b">
                    <th scope="col" className="px-2 py-1.5 font-medium">
                      {t('Field')}
                    </th>
                    <th scope="col" className="px-2 py-1.5 font-medium">
                      {t('Source')}
                    </th>
                    <th scope="col" className="px-2 py-1.5 font-medium">
                      {t('Seen')}
                    </th>
                    <th scope="col" className="px-2 py-1.5 font-medium">
                      {t('Evidence')}
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {(organization.provenance ?? []).map((entry, index) => (
                    <tr key={index} className="border-b align-top">
                      <td className="px-2 py-1.5">{entry.field}</td>
                      <td className="px-2 py-1.5">
                        {entry.source} ({entry.method})
                      </td>
                      <td className="px-2 py-1.5">{mediumDate(entry.observedAt)}</td>
                      <td className="max-w-[40ch] px-2 py-1.5 text-muted-foreground">
                        {entry.evidence ?? '—'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </Panel>
          </div>

          {editing && (
            <OrganizationEditDialog
              organization={organization}
              onClose={() => setEditing(false)}
              onSaved={(saved) => {
                queryClient.setQueryData(profileKey, saved);
                setNotice(t('Saved.'));
                setEditing(false);
              }}
            />
          )}
        </>
      )}
    </>
  );
}
