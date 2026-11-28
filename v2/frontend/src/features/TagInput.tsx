import { useId, useState } from 'react';
import type { ClipboardEvent, KeyboardEvent } from 'react';
import { XIcon } from 'lucide-react';

import { cn } from '@/lib/utils';

export const MAX_ENTRIES = 10;
export const MAX_ENTRY_LENGTH = 80;

type Props = {
  id: string;
  values: string[];
  onChange: (values: string[]) => void;
  draft: string;
  onDraftChange: (draft: string) => void;
  placeholder?: string;
  describedBy?: string;
  invalid?: boolean;
  disabled?: boolean;
};

/** Adds entries that are new (case-insensitive), trimmed and non-empty. */
export function addEntries(values: string[], entries: string[]) {
  const next = [...values];
  for (const raw of entries) {
    const entry = raw.trim();
    if (entry && !next.some((value) => value.toLowerCase() === entry.toLowerCase())) next.push(entry);
  }
  return next;
}

export function TagInput({ id, values, onChange, draft, onDraftChange, placeholder, describedBy, invalid, disabled }: Props) {
  const [focused, setFocused] = useState(false);
  const statusId = useId();
  const full = values.length >= MAX_ENTRIES;

  function commit() {
    if (!draft.trim()) return;
    onChange(addEntries(values, [draft]));
    onDraftChange('');
  }

  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Enter') {
      event.preventDefault();
      commit();
    } else if (event.key === 'Backspace' && draft === '' && values.length > 0) {
      event.preventDefault();
      onChange(values.slice(0, -1));
    }
  }

  function onPaste(event: ClipboardEvent<HTMLInputElement>) {
    const text = event.clipboardData.getData('text');
    if (!text.includes('\n')) return;
    event.preventDefault();
    onChange(addEntries(values, (draft + text).split(/\r?\n/)));
    onDraftChange('');
  }

  return (
    <div
      className={cn(
        'flex min-h-10 w-full flex-wrap items-center gap-1.5 rounded-lg border border-input bg-transparent px-2 py-1.5 transition-colors dark:bg-input/30',
        focused && 'border-ring ring-3 ring-ring/50',
        invalid && 'border-destructive ring-3 ring-destructive/20',
        disabled && 'pointer-events-none opacity-50',
      )}
      onClick={(event) => {
        if (event.target === event.currentTarget) document.getElementById(id)?.focus();
      }}
    >
      <ul className="contents" aria-label="Added entries">
        {values.map((value, index) => (
          <li
            key={value}
            className="inline-flex max-w-full items-center gap-1 rounded-md bg-brand-soft py-0.5 pr-0.5 pl-2 text-sm text-brand-soft-foreground"
          >
            <span className="truncate">{value}</span>
            <button
              type="button"
              disabled={disabled}
              onClick={() => onChange(values.filter((_, i) => i !== index))}
              className="inline-flex size-5 items-center justify-center rounded-sm hover:bg-foreground/10 focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none"
              aria-label={`Remove ${value}`}
            >
              <XIcon className="size-3.5" />
            </button>
          </li>
        ))}
      </ul>
      <input
        id={id}
        value={draft}
        disabled={disabled || full}
        maxLength={MAX_ENTRY_LENGTH}
        onChange={(event) => onDraftChange(event.target.value)}
        onKeyDown={onKeyDown}
        onPaste={onPaste}
        onFocus={() => setFocused(true)}
        onBlur={() => {
          setFocused(false);
          commit();
        }}
        placeholder={full ? 'Limit reached' : values.length === 0 ? placeholder : 'Add another…'}
        aria-describedby={[describedBy, statusId].filter(Boolean).join(' ')}
        aria-invalid={invalid || undefined}
        className="h-7 min-w-[8rem] flex-1 bg-transparent px-1 text-base outline-none placeholder:text-muted-foreground md:text-sm"
        enterKeyHint="done"
      />
      <span id={statusId} className="sr-only" aria-live="polite">
        {values.length} of {MAX_ENTRIES} added
      </span>
    </div>
  );
}
