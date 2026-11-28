import { useDeferredValue, useMemo, useState } from 'react';
import { InboxIcon, InfoIcon, RefreshCwIcon, SearchIcon, SparklesIcon, XIcon } from 'lucide-react';

import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import type { Item, LoadState, Recommendations } from '@/lib/api';
import { requestFailure } from '@/lib/api';
import { JobCard, JobCardSkeleton } from './JobCard';

export const THIN_FEED = 5;

export function matches(item: Item, query: string) {
  if (!query) return true;
  const haystack = [item.title, item.company, item.location ?? '', ...item.reasons].join(' ').toLowerCase();
  return query.split(/\s+/).every((word) => haystack.includes(word));
}

export function LoadingList({ label }: { label: string }) {
  return (
    <div className="grid gap-3" role="status" aria-label={label}>
      <JobCardSkeleton />
      <JobCardSkeleton />
      <JobCardSkeleton />
    </div>
  );
}

export function LoadError({ message, onRetry }: { message: string; onRetry: () => void }) {
  return (
    <Alert variant="destructive">
      <AlertTitle>Something went wrong</AlertTitle>
      <AlertDescription className="grid gap-3">
        <p>{message}</p>
        <div>
          <Button variant="outline" size="sm" onClick={onRetry}>
            <RefreshCwIcon data-icon="inline-start" /> Retry
          </Button>
        </div>
      </AlertDescription>
    </Alert>
  );
}

export function EmptyState({ icon, title, children }: { icon: React.ReactNode; title: string; children?: React.ReactNode }) {
  return (
    <div className="grid justify-items-center gap-2 rounded-xl border border-dashed px-6 py-12 text-center">
      <div className="mb-1 flex size-10 items-center justify-center rounded-full bg-muted text-muted-foreground [&_svg]:size-5">{icon}</div>
      <p className="font-medium">{title}</p>
      {children && <div className="max-w-sm text-sm text-muted-foreground">{children}</div>}
    </div>
  );
}

type Props = {
  state: LoadState<Recommendations>;
  onRetry: () => void;
  pendingIds: ReadonlySet<string>;
  onToggleSave: (item: Item) => void;
  onEditProfile: () => void;
};

export function Feed({ state, onRetry, pendingIds, onToggleSave, onEditProfile }: Props) {
  const [query, setQuery] = useState('');
  const [internshipsOnly, setInternshipsOnly] = useState(false);
  const deferredQuery = useDeferredValue(query.trim().toLowerCase());
  const items = state.status === 'ready' ? state.data.items : null;
  const visible = useMemo(
    () => items?.filter((item) => (!internshipsOnly || item.internship) && matches(item, deferredQuery)) ?? [],
    [items, internshipsOnly, deferredQuery],
  );

  if (state.status === 'loading') return <LoadingList label="Loading recommendations" />;
  if (state.status === 'error') {
    return <LoadError message={requestFailure('Could not load recommendations.', state.error)} onRetry={onRetry} />;
  }

  const { personalized, catalogueSize } = state.data;
  const all = state.data.items;

  if (catalogueSize === 0) {
    return (
      <EmptyState icon={<InboxIcon />} title="No listings yet">
        The research worker hasn’t imported any jobs. Check back once listings have been collected.
      </EmptyState>
    );
  }

  const filtering = query.trim() !== '' || internshipsOnly;

  return (
    <div className="grid gap-4">
      {!personalized && (
        <Alert role="status" className="border-brand/30 bg-brand-soft text-brand-soft-foreground">
          <SparklesIcon />
          <AlertTitle>Get recommendations tailored to you</AlertTitle>
          <AlertDescription className="grid gap-2 text-brand-soft-foreground/90">
            <p>These listings aren’t personalized yet. Add your target roles and locations to rank them for you.</p>
            <div>
              <Button size="sm" onClick={onEditProfile}>Complete your profile</Button>
            </div>
          </AlertDescription>
        </Alert>
      )}
      {personalized && all.length > 0 && all.length < THIN_FEED && (
        <Alert role="status" className="bg-warning-soft text-warning-soft-foreground">
          <InfoIcon />
          <AlertDescription className="text-warning-soft-foreground">
            Coverage is still limited — only {all.length} of {catalogueSize} listing{catalogueSize === 1 ? '' : 's'} match your profile right now.
            Broadening your roles or locations may surface more.
          </AlertDescription>
        </Alert>
      )}

      {all.length > 0 && (
        <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
          <div className="relative flex-1">
            <SearchIcon className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden />
            <Input
              type="search"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Search title, company, location"
              aria-label="Search recommendations"
              className="h-10 pl-9"
            />
          </div>
          <Label className="flex h-10 cursor-pointer items-center gap-2 px-1 font-normal whitespace-nowrap">
            <Checkbox checked={internshipsOnly} onCheckedChange={(checked) => setInternshipsOnly(checked === true)} />
            Internships only
          </Label>
        </div>
      )}

      {all.length > 0 && (
        <p className="text-sm text-muted-foreground" aria-live="polite">
          {filtering
            ? `Showing ${visible.length} of ${all.length} recommendation${all.length === 1 ? '' : 's'}`
            : `${all.length} recommendation${all.length === 1 ? '' : 's'} from ${catalogueSize} listing${catalogueSize === 1 ? '' : 's'}`}
        </p>
      )}

      {all.length === 0 ? (
        <EmptyState icon={<SearchIcon />} title="No matches yet">
          None of the {catalogueSize} listing{catalogueSize === 1 ? '' : 's'} match your profile.{' '}
          <button type="button" className="font-medium text-foreground underline underline-offset-4" onClick={onEditProfile}>
            Adjust your preferences
          </button>{' '}
          to widen the search.
        </EmptyState>
      ) : visible.length === 0 ? (
        <EmptyState icon={<SearchIcon />} title="Nothing matches these filters">
          <Button variant="outline" size="sm" className="mt-2" onClick={() => { setQuery(''); setInternshipsOnly(false); }}>
            <XIcon data-icon="inline-start" /> Clear filters
          </Button>
        </EmptyState>
      ) : (
        <ul className="grid gap-3">
          {visible.map((item) => (
            <li key={item.id}>
              <JobCard item={item} saving={pendingIds.has(item.id)} onToggleSave={onToggleSave} />
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
