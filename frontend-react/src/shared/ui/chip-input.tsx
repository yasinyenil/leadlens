import { PlusIcon, XIcon } from 'lucide-react';
import { type ReactNode, useState } from 'react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { t } from '@/i18n';
import { Field } from './field';

/** A list of terms as removable chips. */
export function Chips({
  values,
  onRemove,
}: {
  values: readonly string[];
  onRemove: (value: string) => void;
}) {
  if (values.length === 0) {
    return null;
  }
  return (
    <ul className="flex flex-wrap gap-1.5">
      {values.map((value) => (
        <li key={value}>
          <Badge variant="secondary" className="gap-1 pr-1">
            {value}
            <button
              type="button"
              aria-label={t('Remove {value}', { value })}
              className="rounded-full p-0.5 hover:bg-foreground/10"
              onClick={() => onRemove(value)}
            >
              <XIcon className="size-3" aria-hidden="true" />
            </button>
          </Badge>
        </li>
      ))}
    </ul>
  );
}

interface ChipInputProps {
  label: string;
  values: readonly string[];
  /** Return false to refuse the term; the text then stays in the box so it can be corrected. */
  onAdd: (value: string) => boolean;
  onRemove: (value: string) => void;
  placeholder?: string;
  hint?: ReactNode;
  error?: ReactNode;
  /** The accessible name of the plus button; without it there is no button and Enter is the only way. */
  addLabel?: string;
}

/**
 * Terms typed one at a time: Enter adds what is in the box to the chips above it, ≈ mat-chip-grid with an input.
 */
export function ChipInput({
  label,
  values,
  onAdd,
  onRemove,
  placeholder,
  hint,
  error,
  addLabel,
}: ChipInputProps) {
  const [text, setText] = useState('');

  const add = () => {
    const value = text.trim();
    if (!value || onAdd(value)) {
      setText('');
    }
  };

  return (
    <div className="grid gap-2">
      <Chips values={values} onRemove={onRemove} />
      <Field label={label} hint={hint} error={error}>
        {(id) => (
          <div className="flex gap-2">
            <Input
              id={id}
              value={text}
              placeholder={placeholder}
              onChange={(event) => setText(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  // never submits the form around it
                  event.preventDefault();
                  add();
                }
              }}
            />
            {addLabel && (
              <Button
                type="button"
                variant="outline"
                size="icon"
                aria-label={addLabel}
                onClick={add}
              >
                <PlusIcon />
              </Button>
            )}
          </div>
        )}
      </Field>
    </div>
  );
}
