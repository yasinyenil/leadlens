import { cn } from 'cn';
import { type ReactNode, useId } from 'react';
import { Label } from '@/components/ui/label';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select';

interface FieldProps {
  label: string;
  hint?: ReactNode;
  error?: ReactNode;
  className?: string;
  /** Receives the id the label points at, to put on the control. */
  children: (id: string) => ReactNode;
}

/**
 * A labelled control with an optional hint or error below it, ≈ Angular Material's mat-form-field. The label is a
 * real `<label for>`, so tests and screen readers find the control by its name.
 */
export function Field({ label, hint, error, className, children }: FieldProps) {
  const id = useId();
  return (
    // one column that may shrink below its content: a long value is cut off inside the control, not drawn over
    // the next field
    <div className={cn('grid min-w-0 grid-cols-[minmax(0,1fr)] content-start gap-1.5', className)}>
      <Label htmlFor={id}>{label}</Label>
      {children(id)}
      {error ? (
        <p className="text-xs text-destructive">{error}</p>
      ) : hint ? (
        <p className="text-xs text-muted-foreground">{hint}</p>
      ) : null}
    </div>
  );
}

export interface Option {
  value: string;
  label: string;
  /** Shown as the option's tooltip. */
  title?: string;
}

/** Radix refuses an option whose value is the empty string, which is exactly what "Any" is; this stands in for it. */
const NONE = '__none__';

interface SelectFieldProps {
  label: string;
  value: string;
  onChange: (value: string) => void;
  options: readonly Option[];
  hint?: ReactNode;
  error?: ReactNode;
  disabled?: boolean;
  className?: string;
  placeholder?: string;
}

/** A labelled single-choice dropdown. `''` is a valid option value here ("Any", "not known"). */
export function SelectField({
  label,
  value,
  onChange,
  options,
  hint,
  error,
  disabled,
  className,
  placeholder,
}: SelectFieldProps) {
  const known = options.some((option) => option.value === value);
  return (
    <Field label={label} hint={hint} error={error} className={className}>
      {(id) => (
        <Select
          value={known ? value || NONE : ''}
          onValueChange={(next) => onChange(next === NONE ? '' : next)}
          disabled={disabled}
        >
          <SelectTrigger
            id={id}
            // the whole label on hover, since a long one is cut off with an ellipsis
            title={options.find((option) => option.value === value)?.label}
            className="w-full min-w-0 *:data-[slot=select-value]:block *:data-[slot=select-value]:min-w-0 *:data-[slot=select-value]:truncate"
          >
            <SelectValue placeholder={placeholder} />
          </SelectTrigger>
          <SelectContent position="popper">
            {options.map((option) => (
              <SelectItem key={option.value} value={option.value || NONE} title={option.title}>
                {option.label}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      )}
    </Field>
  );
}
