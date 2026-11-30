import { useDeferredValue, useMemo, useState } from 'react';
import { ArrowRightIcon, ArrowUpRightIcon, BookmarkCheckIcon, BookmarkIcon, CalendarClockIcon, InfoIcon, MapPinIcon, SearchIcon, XIcon } from 'lucide-react';

import { EmptyState, ErrorState, LoadingSkeleton } from '@/components/states';
import { PageHeader, SectionHeading } from '@/components/PageHeader';
import { Button, buttonVariants } from '@/components/ui/button';
import { requestFailure } from '@/lib/api';
import type { DeadlineGroup, DeadlineItem, LoadState, Saves } from '@/lib/api';
import { deadlineDate, hasDeadlinePassed, isSafeUrl, plural, sourceLabels, timestamp } from '@/lib/format';
import { href } from '@/lib/router';
import { cn } from '@/lib/utils';
import { useWorkspace } from '../workspace-data';
import { CompanyMonogram } from '../discover/OpportunityCard';
import { MetricStrip } from '../discover/MetricStrip';
import { DaysBadge } from './DaysBadge';
import { SearchBar } from '../discover/SearchBar';

type Sort = 'deadline' | 'company';

const GROUPS: { id: DeadlineGroup; title: string; dot: string }[] = [
  { id: 'today', title: 'Closing today', dot: 'bg-destructive' },
  { id: 'within_3', title: 'Within 3 days', dot: 'bg-warning' },
  { id: 'within_7', title: 'Within 7 days', dot: 'bg-warning/50' },
  { id: 'within_14', title: 'Within 14 days', dot: 'bg-cobalt-hi' },
  { id: 'later', title: 'Later', dot: 'bg-foreground/25' },
  { id: 'expired', title: 'Recently expired', dot: 'bg-foreground/15' },
];

/** Few enough dated listings that the missing-deadline note deserves prominence. */
const FEW = 5;

function DeadlineRow({ item, saving, onToggleSave }: { item: DeadlineItem; saving: boolean; onToggleSave: (item: DeadlineItem) => void }) {
  const expired = item.group === 'expired' || hasDeadlinePassed(item);
  const canApply = item.active && !expired;
  const date = deadlineDate(item.closesOn ?? item.closesAt);
  const sources = sourceLabels(item);
  const titleId = `deadline-title-${item.id}`;
  return (
    <article aria-labelledby={titleId} className={cn('grid grid-cols-[40px_minmax(0,1fr)] gap-x-4 gap-y-3 p-4 transition-colors duration-150 hover:bg-foreground/[0.02] sm:p-5', !canApply && 'opacity-70')}>
      <CompanyMonogram company={item.company} />
      <div className="grid min-w-0 gap-3">
        <div className="flex flex-col gap-2 sm:flex-row sm:items-start sm:justify-between sm:gap-4">
          <div className="grid min-w-0 gap-1">
            <h3 id={titleId} className="text-[15px] leading-snug font-semibold text-pretty break-words text-foreground">
              {item.title}
            </h3>
            <p className="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-[13px] text-muted-foreground">
              <span className="font-medium break-words text-foreground/85">{item.company}</span>
              {item.location && (
                <>
                  <span aria-hidden className="text-subtle">·</span>
                  <span className="inline-flex min-w-0 items-center gap-1 break-words">
                    <MapPinIcon className="size-3 shrink-0 text-subtle" aria-hidden />
                    {item.location}
                  </span>
                </>
              )}
              {sources.length > 0 && (
                <>
                  <span aria-hidden className="text-subtle">·</span>
                  <span>via {sources.join(', ')}</span>
                </>
              )}
            </p>
          </div>
          <div className="flex shrink-0 items-center gap-2 sm:flex-col sm:items-end sm:gap-1.5">
            {!item.active && <span className="text-xs text-muted-foreground">Listing inactive</span>}
            {expired && item.group !== 'expired' ? (
              <span className="text-xs text-muted-foreground">Deadline passed</span>
            ) : <DaysBadge item={item} />}
            {date && (
              <time dateTime={item.closesAt ?? undefined} className="text-xs text-muted-foreground tabular-nums">
                {expired ? 'Closed' : 'Closes'} {date}
              </time>
            )}
          </div>
        </div>
        <div className="flex flex-wrap items-center justify-end gap-2">
          <Button
            variant="ghost"
            size="sm"
            aria-pressed={item.saved}
            aria-label={item.saved ? `Remove ${item.title} from saved` : `Save ${item.title}`}
            disabled={saving}
            onClick={() => onToggleSave(item)}
            className={cn('h-8 px-2.5', item.saved && 'text-cobalt-text hover:text-cobalt-text')}
          >
            {item.saved ? <BookmarkCheckIcon aria-hidden className="fill-current/20" /> : <BookmarkIcon aria-hidden />}
            {item.saved ? 'Saved' : 'Save'}
          </Button>
          {isSafeUrl(item.url) && canApply && (
            <a href={item.url} target="_blank" rel="noopener noreferrer" className={cn(buttonVariants({ variant: 'outline', size: 'sm' }), 'h-8 px-3')}>
              Apply
              <ArrowUpRightIcon data-icon="inline-end" aria-hidden />
              <span className="sr-only">to {item.title} at {item.company} (opens in a new tab)</span>
            </a>
          )}
          {isSafeUrl(item.url) && !canApply && (
            <a href={item.url} target="_blank" rel="noopener noreferrer" className={cn(buttonVariants({ variant: 'ghost', size: 'sm' }), 'h-8 px-3 text-muted-foreground')}>
              View posting
              <ArrowUpRightIcon data-icon="inline-end" aria-hidden />
              <span className="sr-only">for {item.title} at {item.company} (opens in a new tab)</span>
            </a>
          )}
        </div>
      </div>
    </article>
  );
}

function SortToggle({ value, onChange }: { value: Sort; onChange: (value: Sort) => void }) {
  const options: { value: Sort; label: string }[] = [
    { value: 'deadline', label: 'Earliest first' },
    { value: 'company', label: 'Company' },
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

function MissingNote({ count, prominent }: { count: number; prominent: boolean }) {
  if (count === 0) return null;
  const text = (
    <>
      {plural(count, 'listing')} in this deadline view {count === 1 ? 'has' : 'have'} no deadline in the source data. That doesn’t mean applications are still open; check the original posting.
    </>
  );
  if (!prominent) {
    return (
      <p className="flex items-start gap-1.5 text-xs text-muted-foreground">
        <InfoIcon className="mt-px size-3.5 shrink-0" aria-hidden />
        <span>{text}</span>
      </p>
    );
  }
  return (
    <div role="note" className="flex items-start gap-3 rounded-lg border border-cobalt-hi/40 bg-cobalt-soft p-4 text-sm text-foreground">
      <InfoIcon className="mt-0.5 size-4 shrink-0 text-cobalt-text" aria-hidden />
      <p>{text}</p>
    </div>
  );
}

function ManualChecks({ saves, onRetry }: { saves: LoadState<Saves>; onRetry: () => void }) {
  const items = saves.status === 'ready' ? saves.data.items.filter((item) => !item.closesAt) : [];
  return (
    <section aria-labelledby="manual-checks-heading" className="grid gap-4 border-t pt-6">
      <SectionHeading id="manual-checks-heading" title="Check manually">
        Saved listings without a deadline in our source data. Check the original posting for its application status and closing date.
      </SectionHeading>
      {saves.status === 'loading' && <LoadingSkeleton label="Loading saved listings without a deadline" rows={2} />}
      {saves.status === 'error' && <ErrorState message={requestFailure('Could not load saved listings to check.', saves.error)} onRetry={onRetry} />}
      {saves.status === 'ready' && items.length === 0 && (
        <p className="text-sm text-muted-foreground">No saved listings need a manual deadline check.</p>
      )}
      {items.length > 0 && (
        <ul aria-label="Saved listings with no deadline" className="divide-y overflow-hidden rounded-lg border bg-card">
          {items.map((item) => (
            <li key={item.id} className="flex flex-wrap items-center gap-3 p-4">
              <CompanyMonogram company={item.company} />
              <div className="grid min-w-0 flex-1 gap-1">
                <p className="text-sm font-semibold break-words text-foreground">{item.title}</p>
                <p className="text-xs break-words text-muted-foreground">
                  {item.company} · {item.active ? 'Deadline unknown' : 'Listing inactive · Deadline unknown'}
                </p>
              </div>
              {isSafeUrl(item.url) && (
                <a href={item.url} target="_blank" rel="noopener noreferrer" className={buttonVariants({ variant: 'ghost', size: 'sm' })}>
                  View posting <ArrowUpRightIcon data-icon="inline-end" aria-hidden />
                  <span className="sr-only">for {item.title} at {item.company} (opens in a new tab)</span>
                </a>
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

export default function DeadlinesPage() {
  const { deadlines, retryDeadlines, saves, retrySaves, pendingIds, toggleSave } = useWorkspace();
  const [query, setQuery] = useState('');
  const [sort, setSort] = useState<Sort>('deadline');
  const deferred = useDeferredValue(query.trim().toLowerCase());
  const data = deadlines.status === 'ready' ? deadlines.data : null;
  const items = useMemo(() => data?.items ?? [], [data]);

  const grouped = useMemo(() => {
    const words = deferred.split(/\s+/).filter(Boolean);
    const filtered = items.filter((item) => {
      const haystack = `${item.title} ${item.company}`.toLowerCase();
      return words.every((word) => haystack.includes(word));
    });
    const byDeadline = (a: DeadlineItem, b: DeadlineItem) => timestamp(a.closesAt) - timestamp(b.closesAt);
    const sorted = [...filtered].sort(sort === 'company' ? (a, b) => a.company.localeCompare(b.company) || byDeadline(a, b) : byDeadline);
    return { count: filtered.length, groups: GROUPS.map((group) => ({ ...group, items: sorted.filter((item) => item.group === group.id) })) };
  }, [items, deferred, sort]);

  const filtering = deferred !== '';
  const loading = deadlines.status === 'loading';

  return (
    <div className="mx-auto grid w-full max-w-[960px] content-start gap-6 px-4 py-6 sm:px-6 lg:px-10 lg:py-8">
      <PageHeader
        eyebrow="My workspace"
        title="Deadlines"
        description="Published deadlines from listings that match your profile preferences and from your saves, not the full catalogue. Dates are shown in India time."
      />

      <MetricStrip
        metrics={[
          { label: 'Upcoming', value: data?.upcomingCount ?? null, hint: 'Published date still ahead', accent: true, loading },
          { label: 'Recently expired', value: data?.expiredCount ?? null, hint: 'Deadline has passed', loading },
          { label: 'Deadline unknown', value: data?.unknownCount ?? null, hint: 'Check the posting', loading },
          {
            label: 'Within 7 days',
            value: data ? items.filter((item) => item.group === 'today' || item.group === 'within_3' || item.group === 'within_7').length : null,
            hint: 'Includes today',
            loading,
          },
        ]}
      />

      {loading && <LoadingSkeleton label="Loading deadlines" rows={3} />}
      {deadlines.status === 'error' && <ErrorState message={requestFailure('Could not load deadlines.', deadlines.error)} onRetry={retryDeadlines} />}

      {data && items.length === 0 && (
        <>
          <EmptyState
            icon={<CalendarClockIcon />}
            title="No published deadlines yet"
            action={
              <a href={href('discover')} className="inline-flex h-8 items-center gap-1.5 rounded-md bg-cobalt px-3 text-sm font-medium text-white transition-colors hover:bg-cobalt-hi">
                Go to Discover <ArrowRightIcon className="size-3.5" aria-hidden />
              </a>
            }
          >
            No published dates are available in this deadline view. You can still check saved listings without a known deadline below.
          </EmptyState>
          <MissingNote count={data.unknownCount} prominent />
        </>
      )}

      {data && items.length > 0 && (
        <>
          <MissingNote count={data.unknownCount} prominent={data.upcomingCount < FEW} />

          <div className="flex flex-col gap-2 sm:flex-row">
            <SearchBar value={query} onChange={setQuery} label="Search listings with published deadlines by title or company" placeholder="Search listings with deadlines" className="flex-1" />
            <SortToggle value={sort} onChange={setSort} />
          </div>
          <div className="flex min-h-8 items-center justify-between gap-3">
            <p className="text-sm text-muted-foreground tabular-nums" aria-live="polite">
              {filtering ? `Showing ${grouped.count} of ${plural(items.length, 'listing with a deadline', 'listings with a deadline')}` : plural(items.length, 'listing with a deadline', 'listings with a deadline')}
            </p>
            {filtering && (
              <Button variant="ghost" size="sm" onClick={() => setQuery('')}>
                <XIcon data-icon="inline-start" aria-hidden /> Clear search
              </Button>
            )}
          </div>

          {grouped.count === 0 ? (
            <EmptyState
              icon={<SearchIcon />}
              title="Nothing matches this search"
              action={
                <Button variant="outline" size="sm" onClick={() => setQuery('')}>
                  <XIcon data-icon="inline-start" aria-hidden /> Clear search
                </Button>
              }
            />
          ) : (
            <div className="grid gap-8">
              {grouped.groups
                .filter((group) => group.items.length > 0)
                .map((group) => (
                  <section
                    key={group.id}
                    aria-labelledby={`group-${group.id}`}
                    className={cn('grid gap-3', group.id === 'expired' && 'mt-2 border-t border-dashed pt-8')}
                  >
                    <h2 id={`group-${group.id}`} className="flex items-center gap-2 text-[11px] font-medium tracking-[0.08em] text-muted-foreground uppercase">
                      <span className={cn('size-2 rounded-full', group.dot)} aria-hidden />
                      {group.title}
                      <span className="text-subtle tabular-nums">({group.items.length})</span>
                    </h2>
                    <ul aria-label={group.title} className="divide-y overflow-hidden rounded-lg border bg-card">
                      {group.items.map((item) => (
                        <li key={item.id}>
                          <DeadlineRow
                            item={item}
                            saving={pendingIds.has(item.id)}
                            onToggleSave={(entry) => void toggleSave(entry, { announceRemoval: true })}
                          />
                        </li>
                      ))}
                    </ul>
                  </section>
                ))}
            </div>
          )}
        </>
      )}
      <ManualChecks saves={saves} onRetry={retrySaves} />
    </div>
  );
}
