import { ChevronDownIcon } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  DropdownMenu,
  DropdownMenuCheckboxItem,
  DropdownMenuContent,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import type { Option } from './field';

interface MultiSelectProps {
  /** The accessible name of the trigger. */
  label: string;
  values: readonly string[];
  onChange: (values: string[]) => void;
  options: readonly Option[];
  placeholder?: string;
  className?: string;
}

/**
 * Several of a list. Radix's Select picks one, so this is a menu of checkbox items that stays open while ticking,
 * ≈ `<mat-select multiple>`.
 */
export function MultiSelect({
  label,
  values,
  onChange,
  options,
  placeholder,
  className,
}: MultiSelectProps) {
  const chosen = options.filter((option) => values.includes(option.value));
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="outline" aria-label={label} className={className}>
          <span className="truncate">
            {chosen.length > 0 ? chosen.map((option) => option.label).join(', ') : placeholder}
          </span>
          <ChevronDownIcon className="ml-auto text-muted-foreground" />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start" className="max-h-72 min-w-56">
        {options.map((option) => (
          <DropdownMenuCheckboxItem
            key={option.value}
            checked={values.includes(option.value)}
            title={option.title}
            onSelect={(event) => event.preventDefault()}
            onCheckedChange={(checked) =>
              onChange(
                checked
                  ? [...values, option.value]
                  : values.filter((value) => value !== option.value),
              )
            }
          >
            {option.label}
          </DropdownMenuCheckboxItem>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
