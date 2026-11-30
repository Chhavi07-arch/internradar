import { useEffect, useId, useMemo, useState } from 'react';
import type { ClipboardEvent, KeyboardEvent } from 'react';
import { PlusIcon, XIcon } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { getJson } from '@/lib/api';
import type { Suggestion, Suggestions } from '@/lib/api';
import { cn } from '@/lib/utils';

export const MAX_ENTRIES = 10;
export const MAX_ENTRY_LENGTH = 80;

export type TagField = 'roles' | 'locations';

/** Old and new names of the same city count as one location. */
const LOCATION_ALIASES: Record<string, string> = {
  bangalore: 'bengaluru',
  gurgaon: 'gurugram',
  bombay: 'mumbai',
  madras: 'chennai',
  calcutta: 'kolkata',
  poona: 'pune',
};

const REMOTE_ENTRY = /^(remote|remote only|fully remote|wfh|work from home|anywhere)$/i;

/** Remote is a checkbox, not a place; the server rejects it as a location. */
export function isRemoteEntry(field: TagField, value: string) {
  return field === 'locations' && REMOTE_ENTRY.test(value.trim().replace(/\s+/g, ' '));
}

function entryKey(field: TagField, value: string) {
  const key = value.trim().toLowerCase().replace(/\s+/g, ' ');
  return field === 'locations' ? (LOCATION_ALIASES[key] ?? key) : key;
}

/** The existing entry a new value would duplicate (case-insensitive, location-alias aware). */
export function findDuplicate(field: TagField, values: string[], entry: string) {
  const key = entryKey(field, entry);
  return values.find((value) => entryKey(field, value) === key) ?? null;
}

/** Adds entries that are new, trimmed, non-empty and (for locations) not "remote". */
export function addEntries(values: string[], entries: string[], field: TagField = 'roles') {
  const next = [...values];
  for (const raw of entries) {
    const entry = raw.trim();
    if (entry && !isRemoteEntry(field, entry) && !findDuplicate(field, next, entry)) next.push(entry);
  }
  return next;
}

type Notice = { kind: 'duplicate'; existing: string } | { kind: 'remote' } | null;

type Props = {
  id: string;
  field: TagField;
  values: string[];
  onChange: (values: string[]) => void;
  draft: string;
  onDraftChange: (draft: string) => void;
  placeholder?: string;
  describedBy?: string;
  invalid?: boolean;
  disabled?: boolean;
  /** Locations only: turns on the remote checkbox when the student types "remote". */
  onIncludeRemote?: () => void;
  remoteIncluded?: boolean;
};

/**
 * Tag entry with an ARIA 1.2 combobox: suggestions come from /api/suggestions (debounced and
 * abortable), ArrowUp/Down move through them, Enter adds the highlighted one or the typed text.
 */
export function TagInput({
  id,
  field,
  values,
  onChange,
  draft,
  onDraftChange,
  placeholder,
  describedBy,
  invalid,
  disabled,
  onIncludeRemote,
  remoteIncluded,
}: Props) {
  const [focused, setFocused] = useState(false);
  const [open, setOpen] = useState(false);
  const [results, setResults] = useState<{ field: TagField; query: string; suggestions: Suggestion[] } | null>(null);
  const [active, setActive] = useState<string | null>(null);
  const [notice, setNotice] = useState<Notice>(null);
  const statusId = useId();
  const listboxId = useId();
  const noticeId = useId();
  const full = values.length >= MAX_ENTRIES;
  const query = draft.trim();
  const typingRemote = isRemoteEntry(field, query);

  // Only the current query can supply keyboard targets. Keep the active option by value,
  // not index, so adding/removing an entry cannot silently move the highlight to another item.
  const options = useMemo(
    () => results?.field === field && results.query === query
      ? results.suggestions.filter((option) => !findDuplicate(field, values, option.value)).slice(0, 8)
      : [],
    [results, values, field, query],
  );
  const expanded = open && focused && !disabled && !full && !typingRemote && options.length > 0;
  const activeOption = expanded && active !== null ? options.findIndex((option) => option.value === active) : -1;
  const activeId = activeOption >= 0 ? `${listboxId}-${activeOption}` : undefined;

  useEffect(() => {
    if (activeId) document.getElementById(activeId)?.scrollIntoView({ block: 'nearest' });
  }, [activeId, active]);

  useEffect(() => {
    if (!focused || disabled || full || typingRemote) return;
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      const params = new URLSearchParams({ field, q: query });
      getJson<Suggestions>(`/api/suggestions?${params}`, controller.signal).then(
        (data) => {
          if (controller.signal.aborted) return;
          setResults({ field, query, suggestions: Array.isArray(data.suggestions) ? data.suggestions : [] });
        },
        () => {
          // Suggestions are a convenience; typing still works without them.
          if (!controller.signal.aborted) setResults(null);
        },
      );
    }, 150);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [field, query, focused, disabled, full, typingRemote]);

  /** Returns true when the entry was added. */
  function add(raw: string, { quiet = false } = {}) {
    const entry = raw.trim().slice(0, MAX_ENTRY_LENGTH);
    if (!entry) return false;
    if (isRemoteEntry(field, entry)) {
      if (!quiet) setNotice({ kind: 'remote' });
      return false;
    }
    const existing = findDuplicate(field, values, entry);
    if (existing) {
      if (!quiet) setNotice({ kind: 'duplicate', existing });
      return false;
    }
    if (full) return false;
    onChange([...values, entry]);
    onDraftChange('');
    setNotice(null);
    setActive(null);
    return true;
  }

  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.nativeEvent.isComposing) return;
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      if (!focused || disabled || full || typingRemote || options.length === 0) return;
      event.preventDefault();
      setOpen(true);
      const step = event.key === 'ArrowDown' ? 1 : -1;
      const from = activeOption < 0 ? (step === 1 ? -1 : options.length) : activeOption;
      setActive(options[(from + step + options.length) % options.length].value);
    } else if (event.key === 'Enter') {
      event.preventDefault();
      if (activeOption >= 0) add(options[activeOption].value);
      else add(draft);
    } else if (event.key === 'Escape') {
      if (expanded) {
        event.preventDefault();
        setOpen(false);
        setActive(null);
      }
    } else if (event.key === 'Backspace' && draft === '' && values.length > 0) {
      event.preventDefault();
      onChange(values.slice(0, -1));
      setNotice(null);
    }
  }

  function onPaste(event: ClipboardEvent<HTMLInputElement>) {
    const text = event.clipboardData.getData('text');
    if (!text.includes('\n')) return;
    event.preventDefault();
    onChange(addEntries(values, (draft + text).split(/\r?\n/), field));
    onDraftChange('');
    setNotice(null);
    setActive(null);
  }

  const noticeVisible = typingRemote || notice !== null;

  return (
    <div className="grid gap-1.5">
      <div className="flex items-start gap-2">
        <div className="relative min-w-0 flex-1">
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
                    onClick={() => {
                      onChange(values.filter((_, i) => i !== index));
                      setNotice(null);
                    }}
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
              role="combobox"
              aria-autocomplete="list"
              aria-expanded={expanded}
              aria-controls={listboxId}
              aria-activedescendant={activeId}
              autoComplete="off"
              value={draft}
              disabled={disabled || full}
              maxLength={MAX_ENTRY_LENGTH}
              onChange={(event) => {
                if (event.target.value.trim() !== query) setResults(null);
                onDraftChange(event.target.value);
                setNotice(null);
                setActive(null);
                setOpen(true);
              }}
              onKeyDown={onKeyDown}
              onPaste={onPaste}
              onFocus={() => {
                setFocused(true);
                setOpen(true);
              }}
              onBlur={() => {
                setFocused(false);
                setOpen(false);
                setActive(null);
                // Keep anything typed but not confirmed, as before; duplicates and "remote" stay as a draft.
                add(draft, { quiet: true });
              }}
              placeholder={full ? 'Limit reached' : values.length === 0 ? placeholder : 'Add another…'}
              aria-describedby={[describedBy, noticeVisible ? noticeId : null, statusId].filter(Boolean).join(' ')}
              aria-invalid={invalid || undefined}
              className="h-7 min-w-[8rem] flex-1 bg-transparent px-1 text-base outline-none placeholder:text-muted-foreground md:text-sm"
              enterKeyHint="done"
            />
          </div>
          <ul
            id={listboxId}
            role="listbox"
            aria-label={field === 'roles' ? 'Role suggestions' : 'Location suggestions'}
            hidden={!expanded}
            className="absolute inset-x-0 top-full z-30 mt-1 max-h-64 overflow-y-auto rounded-lg border bg-popover p-1 shadow-lg"
          >
            {options.map((option, index) => (
              <li
                key={option.value}
                id={`${listboxId}-${index}`}
                role="option"
                aria-selected={index === activeOption}
                // Keep focus in the input so the click doesn't trigger the blur commit first.
                onMouseDown={(event) => event.preventDefault()}
                onMouseEnter={() => setActive(option.value)}
                onClick={() => add(option.value)}
                className={cn(
                  'flex cursor-pointer items-center justify-between gap-3 rounded-md px-2.5 py-2 text-sm text-foreground',
                  index === activeOption && 'bg-cobalt-soft text-cobalt-soft-foreground',
                )}
              >
                <span className="truncate">{option.value}</span>
                {option.origin === 'catalogue' && option.count != null && option.count > 0 && (
                  <span className="shrink-0 text-xs text-muted-foreground tabular-nums">
                    in {option.count} {option.count === 1 ? 'listing' : 'listings'}
                  </span>
                )}
              </li>
            ))}
          </ul>
        </div>
        <Button
          type="button"
          variant="outline"
          className="h-10 shrink-0 px-3"
          disabled={disabled || full || query === ''}
          // Keep focus in the input so blur doesn't commit the draft before this click handles it.
          onMouseDown={(event) => event.preventDefault()}
          onClick={() => {
            add(draft);
            document.getElementById(id)?.focus();
          }}
          aria-label={field === 'roles' ? 'Add role' : 'Add location'}
        >
          <PlusIcon data-icon="inline-start" aria-hidden /> Add
        </Button>
      </div>
      <div id={noticeId} aria-live="polite" className="empty:hidden">
        {typingRemote || notice?.kind === 'remote' ? (
          <p className="flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-warning-soft-foreground">
            {remoteIncluded
              ? 'The remote preference is already on. You don’t need to add “remote” as a location.'
              : 'Remote isn’t a location here. Use “Include remote listings” below instead.'}
            {!remoteIncluded && onIncludeRemote && (
              <button
                type="button"
                onMouseDown={(event) => event.preventDefault()}
                onClick={() => {
                  onIncludeRemote();
                  onDraftChange('');
                  setNotice(null);
                }}
                className="font-medium text-cobalt-text underline underline-offset-2"
              >
                Include remote
              </button>
            )}
          </p>
        ) : notice?.kind === 'duplicate' ? (
          <p className="text-xs text-warning-soft-foreground">
            Already added{notice.existing.toLowerCase() !== query.toLowerCase() ? ` as “${notice.existing}”` : ''}.
          </p>
        ) : null}
      </div>
      <span id={statusId} className="sr-only" aria-live="polite">
        {values.length} of {MAX_ENTRIES} added
      </span>
    </div>
  );
}
