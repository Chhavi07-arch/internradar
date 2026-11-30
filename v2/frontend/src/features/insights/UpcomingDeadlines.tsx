import { ArrowRightIcon } from 'lucide-react';

import { Skeleton } from '@/components/ui/skeleton';
import type { Deadlines, LoadState } from '@/lib/api';
import { deadlineDate, hasDeadlinePassed } from '@/lib/format';
import { href } from '@/lib/router';
import { CompanyMonogram } from '../discover/OpportunityCard';
import { DaysBadge } from '../deadlines/DaysBadge';

function AllLink({ label }: { label: string }) {
  return (
    <a href={href('deadlines')} className="inline-flex w-fit items-center gap-1.5 rounded text-sm font-medium text-cobalt-text underline-offset-4 hover:underline">
      {label} <ArrowRightIcon className="size-3.5" aria-hidden />
    </a>
  );
}

export function UpcomingDeadlines({ state }: { state: LoadState<Deadlines> }) {
  if (state.status === 'loading') {
    return (
      <div className="grid gap-2" aria-hidden>
        <Skeleton className="h-3 w-3/4" />
        <Skeleton className="h-3 w-1/2" />
      </div>
    );
  }
  if (state.status === 'error') return <p className="text-sm text-muted-foreground">Deadlines couldn’t be loaded right now.</p>;

  const upcoming = state.data.items.filter((item) => item.group !== 'expired' && !hasDeadlinePassed(item) && item.active).slice(0, 3);
  if (upcoming.length === 0) {
    return (
      <div className="grid gap-3">
        <p className="text-sm text-pretty text-muted-foreground">No upcoming published deadlines for active listings in your deadline view. Check original postings for dates we don’t have.</p>
        <AllLink label="Open Deadlines" />
      </div>
    );
  }
  return (
    <div className="grid gap-3">
      <ul className="-mx-2 grid">
        {upcoming.map((item) => (
          <li key={item.id} className="flex items-center gap-3 rounded-md px-2 py-2">
            <CompanyMonogram company={item.company} className="size-8 text-[11px]" />
            <span className="grid min-w-0 flex-1 leading-tight">
              <span className="truncate text-sm text-foreground">{item.title}</span>
              <span className="truncate text-xs text-muted-foreground">
                {item.company}
                {item.closesAt && <> · {deadlineDate(item.closesOn ?? item.closesAt)}</>}
              </span>
            </span>
            <DaysBadge item={item} className="h-5 px-1.5 text-[11px]" />
          </li>
        ))}
      </ul>
      <AllLink label={'Open Deadlines'} />
    </div>
  );
}
