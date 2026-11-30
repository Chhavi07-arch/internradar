import { ChevronDownIcon } from 'lucide-react';

import { cn } from '@/lib/utils';

export function ToggleChip({ pressed, onChange, children }: { pressed: boolean; onChange: (pressed: boolean) => void; children: React.ReactNode }) {
  return (
    <button
      type="button"
      aria-pressed={pressed}
      onClick={() => onChange(!pressed)}
      className={cn(
        'inline-flex h-9 items-center gap-1.5 rounded-md border px-3 text-sm whitespace-nowrap transition-colors duration-150',
        pressed ? 'border-cobalt bg-cobalt text-white hover:bg-cobalt-hi' : 'bg-surface text-muted-foreground hover:border-foreground/20 hover:text-foreground',
      )}
    >
      {children}
    </button>
  );
}

export function SelectField({
  label,
  value,
  onChange,
  options,
  className,
}: {
  label: string;
  value: string;
  onChange: (value: string) => void;
  options: { value: string; label: string }[];
  className?: string;
}) {
  return (
    <label className={cn('relative inline-flex min-w-0', className)}>
      <span className="sr-only">{label}</span>
      <select
        value={value}
        onChange={(event) => onChange(event.target.value)}
        className="h-9 w-full min-w-0 scheme-light dark:scheme-dark appearance-none truncate rounded-md border bg-surface pr-8 pl-3 text-sm text-foreground transition-colors duration-150 outline-none hover:border-foreground/20 focus-visible:border-cobalt-hi focus-visible:ring-3 focus-visible:ring-cobalt-hi/30 focus-visible:outline-none"
      >
        {options.map((option) => (
          <option key={option.value} value={option.value} className="bg-popover text-popover-foreground">
            {option.label}
          </option>
        ))}
      </select>
      <ChevronDownIcon className="pointer-events-none absolute top-1/2 right-2.5 size-4 -translate-y-1/2 text-subtle" aria-hidden />
    </label>
  );
}

export type SortOrder = 'best' | 'newest';

export function SortControl({ value, personalized, onChange }: { value: SortOrder; personalized: boolean; onChange: (value: SortOrder) => void }) {
  const options: { value: SortOrder; label: string }[] = [
    { value: 'best', label: personalized ? 'Recommended order' : 'Feed order' },
    { value: 'newest', label: 'Newest' },
  ];
  return (
    <div role="group" aria-label="Sort by" className="inline-flex h-9 shrink-0 items-center rounded-md border bg-surface p-0.5">
      {options.map((option) => (
        <button
          key={option.value}
          type="button"
          aria-pressed={value === option.value}
          onClick={() => onChange(option.value)}
          className={cn(
            'h-full rounded-[5px] px-3 text-sm whitespace-nowrap transition-colors duration-150',
            value === option.value ? 'bg-cobalt text-white' : 'text-muted-foreground hover:text-foreground',
          )}
        >
          {option.label}
        </button>
      ))}
    </div>
  );
}
