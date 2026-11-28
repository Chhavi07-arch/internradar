import type { Item } from '@/lib/api';
import { relativeTime, timestamp } from '@/lib/format';
import { CompanyMonogram } from '../discover/OpportunityCard';

export function newestDiscovered(items: Item[], count = 4) {
  return [...items].sort((a, b) => timestamp(b.firstSeenAt) - timestamp(a.firstSeenAt)).slice(0, count);
}

export function RecentlyDiscovered({ items, onSelect }: { items: Item[]; onSelect: (item: Item) => void }) {
  const recent = newestDiscovered(items);
  if (recent.length === 0) return <p className="text-sm text-muted-foreground">Nothing discovered yet.</p>;
  return (
    <ul className="-mx-2 grid">
      {recent.map((item) => (
        <li key={item.id}>
          <button
            type="button"
            onClick={() => onSelect(item)}
            className="flex w-full items-center gap-3 rounded-md px-2 py-2 text-left transition-colors duration-150 hover:bg-secondary"
          >
            <CompanyMonogram company={item.company} className="size-8 text-[11px]" />
            <span className="grid min-w-0 flex-1 leading-tight">
              <span className="truncate text-sm text-foreground">{item.title}</span>
              <span className="truncate text-xs text-muted-foreground">
                {item.company} · First seen {relativeTime(item.firstSeenAt) ?? 'recently'}
              </span>
            </span>
          </button>
        </li>
      ))}
    </ul>
  );
}
