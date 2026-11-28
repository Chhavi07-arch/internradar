import { SearchIcon, XIcon } from 'lucide-react';

import { cn } from '@/lib/utils';

type Props = { value: string; onChange: (value: string) => void; label: string; placeholder: string; className?: string };

export function SearchBar({ value, onChange, label, placeholder, className }: Props) {
  return (
    <div className={cn('relative min-w-0', className)}>
      <SearchIcon className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-subtle" aria-hidden />
      <input
        type="search"
        value={value}
        onChange={(event) => onChange(event.target.value)}
        placeholder={placeholder}
        aria-label={label}
        className="h-9 w-full rounded-md border border-input bg-surface pr-9 pl-9 text-sm text-foreground transition-colors duration-150 outline-none placeholder:text-subtle hover:border-foreground/20 focus-visible:border-cobalt-hi focus-visible:ring-3 focus-visible:ring-cobalt-hi/30 focus-visible:outline-none [&::-webkit-search-cancel-button]:hidden"
      />
      {value && (
        <button
          type="button"
          onClick={() => onChange('')}
          className="absolute top-1/2 right-1.5 inline-flex size-6 -translate-y-1/2 items-center justify-center rounded text-subtle hover:text-foreground"
          aria-label="Clear search"
        >
          <XIcon className="size-3.5" aria-hidden />
        </button>
      )}
    </div>
  );
}
