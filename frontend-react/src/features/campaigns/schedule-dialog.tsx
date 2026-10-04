import { useState } from 'react';
import { type Schemas, api, call, errorDetail } from '@/api/client';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { t } from '@/i18n';
import { ErrorText } from '@/shared/ui/feedback';
import { Field, SelectField } from '@/shared/ui/field';
import { CUSTOM, presetOf, scheduleOptions } from './schedule';

type CampaignView = Schemas['CampaignView'];

interface Props {
  campaign: CampaignView;
  onSaved: (updated: CampaignView) => void;
  onClose: () => void;
}

/**
 * Changes when a campaign runs by itself (S2-08). Answers with the updated campaign; the backend checks the cron,
 * so its message is shown as it is.
 */
export function ScheduleDialog({ campaign, onSaved, onClose }: Props) {
  const [preset, setPreset] = useState(presetOf(campaign.scheduleCron));
  const [cron, setCron] = useState(campaign.scheduleCron ?? '');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const save = async () => {
    // '' clears the schedule: PATCH treats a missing field as "unchanged", so manual-only is sent explicitly
    const scheduleCron = preset === CUSTOM ? cron.trim() : preset;
    setSaving(true);
    setError(null);
    try {
      onSaved(
        await call(
          api.PATCH('/api/v1/campaigns/{id}', {
            params: { path: { id: campaign.id! } },
            body: { scheduleCron },
          }),
        ),
      );
    } catch (e) {
      setError(errorDetail(e, t('The schedule could not be saved.')));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent showCloseButton={false} aria-describedby={undefined}>
        <DialogHeader>
          <DialogTitle>{t('Schedule of {name}', { name: campaign.name })}</DialogTitle>
        </DialogHeader>
        <div className="grid gap-4">
          <SelectField
            label={t('Runs')}
            value={preset}
            onChange={setPreset}
            options={scheduleOptions()}
          />
          {preset === CUSTOM && (
            <Field
              label={t('Cron expression')}
              hint={t('minute hour day month weekday, German time; at most once an hour')}
            >
              {(id) => (
                <Input
                  id={id}
                  placeholder="0 2 * * *"
                  value={cron}
                  onChange={(event) => setCron(event.target.value)}
                />
              )}
            </Field>
          )}
          <ErrorText>{error}</ErrorText>
        </div>
        <DialogFooter>
          <Button variant="ghost" onClick={onClose}>
            {t('Cancel')}
          </Button>
          <Button disabled={saving} onClick={() => void save()}>
            {t('Save')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
