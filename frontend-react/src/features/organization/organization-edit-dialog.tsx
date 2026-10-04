import { useState } from 'react';
import { type Schemas, api, call, errorDetail } from '@/api/client';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { t } from '@/i18n';
import { ErrorText } from '@/shared/ui/feedback';
import { Field, SelectField } from '@/shared/ui/field';

type OrganizationProfile = Schemas['OrganizationProfile'];

/** The employee ranges the schema allows (docs/07). */
const EMPLOYEE_RANGES = ['1-9', '10-49', '50-249', '250-999', '1000+'] as const;

const TEXT_FIELDS = [
  'name',
  'legalForm',
  'domain',
  'registerCourt',
  'registerNumber',
  'vatId',
  'employeeRange',
  'description',
] as const;

type TextField = (typeof TEXT_FIELDS)[number];
type Form = Record<TextField, string> & { staffingAgency: boolean };

/** Only what actually changed: a field that is not sent keeps whatever a source proved about it. */
export function changes(before: OrganizationProfile, now: Form): Schemas['PatchOrganization'] {
  const changed: Schemas['PatchOrganization'] = {};
  for (const field of TEXT_FIELDS) {
    if (now[field] !== (before[field] ?? '')) {
      changed[field] = now[field].trim();
    }
  }
  if (now.staffingAgency !== (before.staffingAgency ?? false)) {
    changed.staffingAgency = now.staffingAgency;
  }
  return changed;
}

interface Props {
  organization: OrganizationProfile;
  onSaved: (saved: OrganizationProfile) => void;
  onClose: () => void;
}

/**
 * Corrects what the sources got wrong (S3-18). Only the fields that changed are sent, and an empty field clears the
 * value rather than leaving the old one — that is how a wrong domain or a nonsense description is removed.
 *
 * <p>Everything changed here is recorded as a manual decision, which the profile then shows behind the source icon
 * and which no later crawl overwrites.
 */
export function OrganizationEditDialog({ organization, onSaved, onClose }: Props) {
  const [form, setForm] = useState<Form>({
    name: organization.name ?? '',
    legalForm: organization.legalForm ?? '',
    domain: organization.domain ?? '',
    registerCourt: organization.registerCourt ?? '',
    registerNumber: organization.registerNumber ?? '',
    vatId: organization.vatId ?? '',
    employeeRange: organization.employeeRange ?? '',
    description: organization.description ?? '',
    staffingAgency: organization.staffingAgency ?? false,
  });
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const text = (
    field: TextField,
    id: string,
    extra?: { maxLength?: number; placeholder?: string },
  ) => (
    <Input
      id={id}
      value={form[field]}
      onChange={(event) => setForm((current) => ({ ...current, [field]: event.target.value }))}
      {...extra}
    />
  );

  const save = async () => {
    setSaving(true);
    setError(null);
    try {
      onSaved(
        await call(
          api.PATCH('/api/v1/organizations/{id}', {
            params: { path: { id: organization.id! } },
            body: changes(organization, form),
          }),
        ),
      );
    } catch (e) {
      setError(errorDetail(e, t('The correction could not be saved.')));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="sm:max-w-xl" showCloseButton={false} aria-describedby={undefined}>
        <DialogHeader>
          <DialogTitle>{t('Correct the company')}</DialogTitle>
        </DialogHeader>
        <div className="grid gap-4">
          <Field
            label={t('Company name')}
            hint={t('The old name is kept as an alias, so nothing is lost.')}
          >
            {(id) => text('name', id, { maxLength: 300 })}
          </Field>
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label={t('Legal form')}>
              {(id) => text('legalForm', id, { maxLength: 100, placeholder: 'GmbH' })}
            </Field>
            <Field label={t('Domain')}>
              {(id) => text('domain', id, { maxLength: 253, placeholder: 'example.de' })}
            </Field>
            <Field label={t('Register court')}>
              {(id) => text('registerCourt', id, { maxLength: 200 })}
            </Field>
            <Field label={t('Register number')}>
              {(id) => text('registerNumber', id, { maxLength: 100 })}
            </Field>
            <Field label={t('VAT identification number')}>
              {(id) => text('vatId', id, { maxLength: 40 })}
            </Field>
            <SelectField
              label={t('Employees')}
              value={form.employeeRange}
              onChange={(employeeRange) => setForm((current) => ({ ...current, employeeRange }))}
              options={[
                { value: '', label: t('not known') },
                ...EMPLOYEE_RANGES.map((range) => ({ value: range, label: range })),
              ]}
            />
          </div>
          <Field label={t('Description')}>
            {(id) => (
              <Textarea
                id={id}
                rows={3}
                maxLength={4000}
                value={form.description}
                onChange={(event) =>
                  setForm((current) => ({ ...current, description: event.target.value }))
                }
              />
            )}
          </Field>
          <Label className="font-normal">
            <Checkbox
              checked={form.staffingAgency}
              onCheckedChange={(checked) =>
                setForm((current) => ({ ...current, staffingAgency: checked === true }))
              }
            />
            {t('Staffing agency — its job postings are not counted as its own hiring')}
          </Label>
          <ErrorText>{error}</ErrorText>
        </div>
        <DialogFooter>
          <Button variant="ghost" onClick={onClose}>
            {t('Cancel')}
          </Button>
          <Button disabled={saving || !form.name.trim()} onClick={() => void save()}>
            {t('Save')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
