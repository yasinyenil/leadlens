import { useQuery } from '@tanstack/react-query';
import { PlusIcon } from 'lucide-react';
import { useState } from 'react';
import { api, call } from '@/api/client';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { t } from '@/i18n';
import { Chips } from '@/shared/ui/chip-input';
import { Field } from '@/shared/ui/field';
import { MultiSelect } from '@/shared/ui/multi-select';
import { MAX_TYPES, TYPE_MAX_LENGTH, typeOptions, withTypedType } from './campaign-types';

/** Every type a campaign has, for the pickers and the list's filter. Reloaded with the campaigns. */
export function useCampaignTypes() {
  return useQuery({
    queryKey: ['campaigns', 'types'],
    queryFn: () => call(api.GET('/api/v1/campaigns/types')),
  });
}

interface Props {
  values: string[];
  onChange: (values: string[]) => void;
}

/**
 * The types of one campaign (S3-24): the existing ones are ticked in a menu, and one that does not exist yet is typed
 * next to it. A typed name that exists already is ticked instead of becoming a second type.
 */
export function TypePicker({ values, onChange }: Props) {
  const known = useCampaignTypes().data ?? [];
  const [text, setText] = useState('');
  const [full, setFull] = useState(false);

  const add = () => {
    const next = withTypedType(values, known, text);
    setFull(next === null);
    if (next) {
      onChange(next);
      setText('');
    }
  };

  return (
    <fieldset className="grid gap-2">
      <legend className="mb-2 text-sm font-medium">{t('Types')}</legend>
      <Chips values={values} onRemove={(name) => onChange(values.filter((v) => v !== name))} />
      <div className="grid gap-4 sm:grid-cols-2">
        {known.length > 0 && (
          <div className="grid content-start gap-1.5">
            <Label>{t('Existing types')}</Label>
            <MultiSelect
              className="w-full justify-start"
              label={t('Existing types')}
              placeholder={t('Pick types')}
              values={values}
              onChange={(next) => {
                setFull(next.length > MAX_TYPES);
                if (next.length <= MAX_TYPES) {
                  onChange(next);
                }
              }}
              options={typeOptions(known, values).map((name) => ({ value: name, label: name }))}
            />
          </div>
        )}
        <Field
          label={t('New type')}
          hint={t('Only if it is not in the list yet. Press Enter to add it.')}
          error={full ? t('A campaign has at most {max} types.', { max: MAX_TYPES }) : null}
        >
          {(id) => (
            <div className="flex gap-2">
              <Input
                id={id}
                maxLength={TYPE_MAX_LENGTH}
                placeholder={t('Wind energy, Bavaria…')}
                value={text}
                onChange={(event) => setText(event.target.value)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter') {
                    // never submits the form around it
                    event.preventDefault();
                    add();
                  }
                }}
              />
              <Button
                type="button"
                variant="outline"
                size="icon"
                aria-label={t('Add the type')}
                onClick={add}
              >
                <PlusIcon />
              </Button>
            </div>
          )}
        </Field>
      </div>
      <p className="text-xs text-muted-foreground">
        {t('Types sort the campaign list: what a campaign is about, where, for whom.')}
      </p>
    </fieldset>
  );
}
