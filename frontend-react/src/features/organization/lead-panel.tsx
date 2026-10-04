import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ArrowLeftRightIcon,
  DownloadIcon,
  type LucideIcon,
  PhoneIcon,
  StickyNoteIcon,
  UsersIcon,
} from 'lucide-react';
import { type FormEvent, useState } from 'react';
import { type Schemas, api, call, errorDetail } from '@/api/client';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Textarea } from '@/components/ui/textarea';
import { t } from '@/i18n';
import { dateTime } from '@/shared/format';
import { ErrorText } from '@/shared/ui/feedback';
import { Field, SelectField } from '@/shared/ui/field';
import { ScoreBadge } from '@/shared/ui/score-badge';
import { LEAD_STATUSES, statusLabel } from '@/shared/ui/status-chip';

type Lead = Schemas['Lead'];
type LeadActivity = Schemas['LeadActivity'];

function iconOf(type: string | undefined): LucideIcon {
  switch (type) {
    case 'CALL':
      return PhoneIcon;
    case 'MEETING':
      return UsersIcon;
    case 'STATUS_CHANGE':
      return ArrowLeftRightIcon;
    case 'EXPORT':
      return DownloadIcon;
    default:
      return StickyNoteIcon;
  }
}

/**
 * The sales side of a company on its profile (S3-01, docs/11 "status dropdown" and "activity"): its lead in each
 * campaign that found it, the status, and the history of what people did, with a form to add to it. A status change
 * shows up in the history at once, because the backend writes it there.
 */
export function LeadPanel({ organizationId }: { organizationId: string }) {
  const queryClient = useQueryClient();
  const [pickedId, setPickedId] = useState<string | null>(null);
  const [type, setType] = useState('NOTE');
  const [body, setBody] = useState('');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const leadsKey = ['organization-leads', organizationId];
  const leads = useQuery({
    queryKey: leadsKey,
    queryFn: () =>
      call(
        api.GET('/api/v1/organizations/{organizationId}/leads', {
          params: { path: { organizationId } },
        }),
      ),
  });
  const rows = leads.data ?? [];
  const selected = rows.find((lead) => lead.id === pickedId) ?? rows[0] ?? null;

  const historyKey = ['lead-activities', selected?.id];
  const history = useQuery({
    queryKey: historyKey,
    enabled: !!selected?.id,
    queryFn: () =>
      call(api.GET('/api/v1/leads/{id}/activities', { params: { path: { id: selected!.id! } } })),
  });

  const changeStatus = async (status: string) => {
    if (!selected || status === selected.status) {
      return;
    }
    setError(null);
    try {
      const updated = await call(
        api.PATCH('/api/v1/leads/{id}', {
          params: { path: { id: selected.id! } },
          body: { status },
        }),
      );
      queryClient.setQueryData<Lead[]>(leadsKey, (current) =>
        current?.map((row) => (row.id === updated.id ? updated : row)),
      );
      await queryClient.invalidateQueries({ queryKey: historyKey });
    } catch (e) {
      setError(errorDetail(e, t('The status could not be changed.')));
    }
  };

  const addActivity = async (event: FormEvent) => {
    event.preventDefault();
    if (!selected || !body.trim()) {
      return;
    }
    setSaving(true);
    setError(null);
    try {
      const created = await call(
        api.POST('/api/v1/leads/{id}/activities', {
          params: { path: { id: selected.id! } },
          body: { type, body: body.trim() },
        }),
      );
      queryClient.setQueryData<LeadActivity[]>(historyKey, (current) => [
        created,
        ...(current ?? []),
      ]);
      setBody('');
    } catch (e) {
      setError(errorDetail(e, t('The entry could not be saved.')));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Card>
      <CardHeader>
        <CardTitle>{t('Sales')}</CardTitle>
      </CardHeader>
      <CardContent className="grid gap-4">
        {leads.isSuccess && rows.length === 0 && (
          <p className="text-sm">{t('This company is not a lead in any campaign.')}</p>
        )}
        {rows.length > 1 && (
          <SelectField
            className="w-64"
            label={t('Campaign')}
            value={selected?.id ?? ''}
            onChange={setPickedId}
            options={rows.map((lead) => ({ value: lead.id!, label: lead.campaignName ?? '' }))}
          />
        )}

        {selected && (
          <>
            <div className="flex flex-wrap items-end gap-4">
              {rows.length === 1 && (
                <span className="pb-1.5 text-sm font-medium">{selected.campaignName}</span>
              )}
              <span className="pb-1">
                <ScoreBadge score={selected.score ?? 0} breakdown={selected.scoreBreakdown} />
              </span>
              <SelectField
                className="w-48"
                label={t('Status')}
                value={selected.status ?? ''}
                onChange={(status) => void changeStatus(status)}
                options={LEAD_STATUSES.map((status) => ({
                  value: status,
                  label: statusLabel(status),
                }))}
              />
            </div>

            <form
              className="flex flex-wrap items-start gap-3"
              onSubmit={(event) => void addActivity(event)}
            >
              <SelectField
                className="w-36"
                label={t('Type')}
                value={type}
                onChange={setType}
                options={[
                  { value: 'NOTE', label: t('Note') },
                  { value: 'CALL', label: t('Call') },
                  { value: 'MEETING', label: t('Meeting') },
                ]}
              />
              <Field label={t('What happened')} className="min-w-80 flex-1">
                {(id) => (
                  <Textarea
                    id={id}
                    rows={2}
                    maxLength={4000}
                    value={body}
                    onChange={(event) => setBody(event.target.value)}
                  />
                )}
              </Field>
              <Button type="submit" className="mt-5" disabled={!body.trim() || saving}>
                {t('Add')}
              </Button>
            </form>

            <ol aria-label={t('History')} className="grid gap-3">
              {(history.data ?? []).map((entry) => {
                const Icon = iconOf(entry.type);
                return (
                  <li key={entry.id} className="flex gap-3">
                    <Icon className="mt-0.5 size-4 text-muted-foreground" aria-hidden="true" />
                    <div>
                      <div className="text-xs text-muted-foreground">
                        {entry.type === 'STATUS_CHANGE' ? t('Status') : statusLabel(entry.type)} ·{' '}
                        {dateTime(entry.createdAt)}
                        {entry.author && ` · ${entry.author}`}
                      </div>
                      <div className="text-sm break-words whitespace-pre-line">{entry.body}</div>
                    </div>
                  </li>
                );
              })}
              {history.isSuccess && history.data.length === 0 && (
                <li className="text-sm text-muted-foreground">{t('Nothing yet.')}</li>
              )}
            </ol>
          </>
        )}

        <ErrorText>
          {error ?? (leads.isError ? t('The leads of this company could not be loaded.') : null)}
        </ErrorText>
      </CardContent>
    </Card>
  );
}
