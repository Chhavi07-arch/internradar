import { BookmarkIcon } from 'lucide-react';

import type { Item, LoadState, Saves } from '@/lib/api';
import { requestFailure } from '@/lib/api';
import { EmptyState, LoadError, LoadingList } from './Feed';
import { JobCard } from './JobCard';

type Props = {
  state: LoadState<Saves>;
  onRetry: () => void;
  pendingIds: ReadonlySet<string>;
  onToggleSave: (item: Item) => void;
};

export function SavedList({ state, onRetry, pendingIds, onToggleSave }: Props) {
  if (state.status === 'loading') return <LoadingList label="Loading saved listings" />;
  if (state.status === 'error') {
    return <LoadError message={requestFailure('Could not load your saved listings.', state.error)} onRetry={onRetry} />;
  }
  const items = state.data.items;
  if (items.length === 0) {
    return (
      <EmptyState icon={<BookmarkIcon />} title="Nothing saved yet">
        Use the Save button on a recommendation to keep it here for later.
      </EmptyState>
    );
  }
  const closed = items.filter((item) => !item.active).length;
  return (
    <div className="grid gap-4">
      <p className="text-sm text-muted-foreground">
        {items.length} saved listing{items.length === 1 ? '' : 's'}
        {closed > 0 && ` · ${closed} closed`}
      </p>
      <ul className="grid gap-3">
        {items.map((item) => (
          <li key={item.id}>
            <JobCard item={{ ...item, saved: true }} saving={pendingIds.has(item.id)} onToggleSave={onToggleSave} showClosed />
          </li>
        ))}
      </ul>
    </div>
  );
}
