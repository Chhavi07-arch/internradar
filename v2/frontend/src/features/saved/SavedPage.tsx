import { useEffect, useState } from 'react';
import { EmptyState, ErrorState, LoadingSkeleton } from '@/components/states';
import { PageHeader } from '@/components/PageHeader';
import { Button } from '@/components/ui/button';
import { requestFailure, useResource } from '@/lib/api';
import type { Item } from '@/lib/api';
import { useWorkspace } from '../workspace-data';
import { SelectField, ToggleChip } from '../discover/FilterBar';
import { OpportunityCard, OpportunityList } from '../discover/OpportunityCard';
import { SearchBar } from '../discover/SearchBar';

export function SavedPage({ browse = false }: { browse?: boolean }) {
  const { saves, pendingIds, toggleSave } = useWorkspace();
  const [query, setQuery] = useState('');
  const [location, setLocation] = useState('');
  const [source, setSource] = useState('');
  const [internships, setInternships] = useState(browse);
  const [page, setPage] = useState(0);
  const params = new URLSearchParams({ q: query, location, source, internships: String(internships), page: String(page) });
  const { state, retry, refresh, refreshOnReturn, stale } = useResource<{ items: Item[]; hasMore: boolean }>(`${browse ? '/api/browse' : '/api/saves/page'}?${params}`);
  const [changed, setChanged] = useState(false);
  useEffect(() => {
    if (pendingIds.size > 0) setChanged(true);
    else if (changed) { setChanged(false); refresh(); }
  }, [pendingIds, changed, refresh]);
  useEffect(() => {
    const onReturn = () => { if (document.visibilityState === 'visible' && !pendingIds.size) refreshOnReturn(); };
    document.addEventListener('visibilitychange', onReturn);
    return () => document.removeEventListener('visibilitychange', onReturn);
  }, [pendingIds, refreshOnReturn]);
  const items = state.status === 'ready' ? state.data.items : [];
  const savedIds = new Set(saves.status === 'ready' ? saves.data.items.map((item) => item.id) : []);
  return (
    <div className="mx-auto grid w-full max-w-[960px] content-start gap-6 px-4 py-6 sm:px-6 lg:px-10 lg:py-8">
      <PageHeader eyebrow={browse ? 'Discover' : 'My workspace'} title={browse ? 'Browse all' : 'Saved'}
        description={browse ? 'Search the stored public catalogue. This view is not limited by your profile.' : 'Search your private shortlist, newest saves first. Closed postings remain visible.'} />
      <div className="flex flex-wrap gap-2">
        <SearchBar value={query} onChange={(value) => { setPage(0); setQuery(value.slice(0, 120)); }} label="Search by title or company" placeholder="Search title or company" className="min-w-40 flex-1" />
        {browse && <input aria-label="Location contains" placeholder="Location contains" value={location} maxLength={80} onChange={(event) => { setPage(0); setLocation(event.target.value); }} className="h-9 min-w-0 rounded-md border bg-surface px-3 text-sm" />}
        {browse && <SelectField label="Source" value={source} onChange={(value) => { setPage(0); setSource(value); }} options={[{ value: '', label: 'All sources' }, ...['Greenhouse', 'Lever', 'Ashby'].map((label) => ({ label, value: label.toLowerCase() }))]} />}
        <ToggleChip pressed={internships} onChange={(value) => { setPage(0); setInternships(value); }}>Internships only</ToggleChip>
      </div>
      {stale && state.status === 'ready' && <p role="status" className="text-sm text-muted-foreground">Could not refresh. Showing previously loaded listings. <button type="button" className="underline" onClick={refresh}>Retry refresh</button></p>}
      {state.status === 'loading' && <LoadingSkeleton label="Loading listings" rows={3} />}
      {state.status === 'error' && <ErrorState message={requestFailure('Could not load this page.', state.error)} onRetry={retry} />}
      {state.status === 'ready' && items.length === 0 && <EmptyState title="No listings on this page" />}
      {items.length > 0 && <OpportunityList label={browse ? 'Catalogue listings' : 'Saved listings'}>
        {items.map((item) => <li key={item.id}><OpportunityCard item={pendingIds.has(item.id) && saves.status === 'ready' ? { ...item, saved: savedIds.has(item.id) } : item}
          variant={browse ? 'discover' : 'saved'} saving={pendingIds.has(item.id)} onToggleSave={(entry) => void toggleSave(entry, { announceRemoval: !browse })} /></li>)}
      </OpportunityList>}
      <div className="flex items-center gap-3" aria-label="Pagination">
        <Button variant="outline" disabled={page === 0} onClick={() => setPage(Math.max(0, page - 1))}>Previous</Button>
        <span className="text-sm text-muted-foreground">Page {page + 1}</span>
        <Button variant="outline" disabled={state.status !== 'ready' || !state.data.hasMore} onClick={() => setPage(page + 1)}>Next</Button>
      </div>
    </div>
  );
}
