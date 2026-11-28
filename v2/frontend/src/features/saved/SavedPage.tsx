import { useDeferredValue, useMemo, useState } from 'react';
import { ArrowRightIcon, BookmarkIcon, SearchIcon, XIcon } from 'lucide-react';

import { EmptyState, ErrorState, LoadingSkeleton } from '@/components/states';
import { PageHeader } from '@/components/PageHeader';
import { Button } from '@/components/ui/button';
import { requestFailure } from '@/lib/api';
import { matchesQuery, plural } from '@/lib/format';
import { href } from '@/lib/router';
import { useWorkspace } from '../workspace-data';
import { ToggleChip } from '../discover/FilterBar';
import { OpportunityCard, OpportunityList } from '../discover/OpportunityCard';
import { SearchBar } from '../discover/SearchBar';

export function SavedPage() {
  const { saves, retrySaves, pendingIds, toggleSave } = useWorkspace();
  const [query, setQuery] = useState('');
  const [internshipsOnly, setInternshipsOnly] = useState(false);
  const deferred = useDeferredValue(query.trim().toLowerCase());
  const items = useMemo(() => (saves.status === 'ready' ? saves.data.items : []), [saves]);
  const visible = useMemo(
    () => items.filter((item) => (!internshipsOnly || item.internship) && matchesQuery(item, deferred)),
    [items, internshipsOnly, deferred],
  );
  const closed = items.filter((item) => !item.active).length;
  const filtering = query.trim() !== '' || internshipsOnly;
  const clear = () => {
    setQuery('');
    setInternshipsOnly(false);
  };

  return (
    <div className="mx-auto grid w-full max-w-[960px] content-start gap-6 px-4 py-6 sm:px-6 lg:px-10 lg:py-8">
      <PageHeader
        eyebrow="Shortlist"
        title="Saved"
        description="Listings you’ve kept for later, newest first. Closed postings stay here so you know what happened to them."
        aside={
          saves.status === 'ready' && (
            <p className="text-sm text-muted-foreground tabular-nums">
              <span className="text-2xl font-medium text-foreground">{items.length}</span> saved
              {closed > 0 && <span> · {closed} closed</span>}
            </p>
          )
        }
      />

      {saves.status === 'loading' && <LoadingSkeleton label="Loading saved listings" rows={3} />}
      {saves.status === 'error' && <ErrorState message={requestFailure('Could not load your saved listings.', saves.error)} onRetry={retrySaves} />}

      {saves.status === 'ready' && items.length === 0 && (
        <EmptyState
          icon={<BookmarkIcon />}
          title="Nothing saved yet"
          action={
            <a href={href('discover')} className="inline-flex h-8 items-center gap-1.5 rounded-md bg-cobalt px-3 text-sm font-medium text-white transition-colors hover:bg-cobalt-hi">
              Go to Discover <ArrowRightIcon className="size-3.5" aria-hidden />
            </a>
          }
        >
          Use Save on any listing in Discover to keep it here.
        </EmptyState>
      )}

      {saves.status === 'ready' && items.length > 0 && (
        <>
          <div className="flex flex-col gap-2 sm:flex-row">
            <SearchBar value={query} onChange={setQuery} label="Search saved listings" placeholder="Search title or company" className="flex-1" />
            <ToggleChip pressed={internshipsOnly} onChange={setInternshipsOnly}>Internships only</ToggleChip>
          </div>
          <div className="flex min-h-8 items-center justify-between gap-3">
            <p className="text-sm text-muted-foreground tabular-nums" aria-live="polite">
              {filtering ? `Showing ${visible.length} of ${items.length}` : plural(items.length, 'saved listing')}
            </p>
            {filtering && (
              <Button variant="ghost" size="sm" onClick={clear}>
                <XIcon data-icon="inline-start" aria-hidden /> Clear filters
              </Button>
            )}
          </div>
          {visible.length === 0 ? (
            <EmptyState
              icon={<SearchIcon />}
              title="Nothing matches these filters"
              action={
                <Button variant="outline" size="sm" onClick={clear}>
                  <XIcon data-icon="inline-start" aria-hidden /> Clear filters
                </Button>
              }
            />
          ) : (
            <OpportunityList label="Saved listings">
              {visible.map((item) => (
                <li key={item.id}>
                  <OpportunityCard
                    item={{ ...item, saved: true }}
                    variant="saved"
                    saving={pendingIds.has(item.id)}
                    onToggleSave={(entry) => void toggleSave(entry, { announceRemoval: true })}
                  />
                </li>
              ))}
            </OpportunityList>
          )}
        </>
      )}
    </div>
  );
}
