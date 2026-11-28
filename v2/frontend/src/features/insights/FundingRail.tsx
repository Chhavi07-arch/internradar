import { ArrowRightIcon } from 'lucide-react';

import { Skeleton } from '@/components/ui/skeleton';
import { hiringSummary, newestFirst, useFunding } from '@/lib/funding';
import { href } from '@/lib/router';
import { cn } from '@/lib/utils';

export function FundingRail() {
  const { state } = useFunding();
  if (state.status === 'loading') {
    return (
      <div className="grid gap-2" aria-hidden>
        <Skeleton className="h-3 w-3/4" />
        <Skeleton className="h-3 w-1/2" />
        <Skeleton className="h-3 w-2/3" />
      </div>
    );
  }
  if (state.status === 'error') return <p className="text-sm text-muted-foreground">The funding radar couldn’t be loaded right now.</p>;

  const recent = newestFirst(state.data.events).slice(0, 3);
  return (
    <div className="grid gap-3">
      {recent.length === 0 ? (
        <p className="text-sm text-muted-foreground">No funding rounds reported yet.</p>
      ) : (
        <ul className="grid gap-3">
          {recent.map((event) => (
            <li key={event.id} className="grid gap-0.5 leading-tight">
              <p className="flex items-baseline justify-between gap-3">
                <span className="truncate text-sm text-foreground">{event.company}</span>
                {event.amountText && <span className="shrink-0 text-xs text-muted-foreground tabular-nums">{event.amountText}</span>}
              </p>
              <p className="truncate text-xs">
                {event.round && <span className="text-muted-foreground">{event.round} · </span>}
                <span className={cn(event.hiring.status === 'internships' ? 'font-medium text-cobalt-text' : 'text-muted-foreground')}>
                  {hiringSummary(event.hiring)}
                </span>
              </p>
            </li>
          ))}
        </ul>
      )}
      <p className="text-xs text-pretty text-subtle">Funding is a signal, not proof of hiring.</p>
      <a href={href('funding')} className="inline-flex w-fit items-center gap-1.5 rounded text-sm font-medium text-cobalt-text underline-offset-4 hover:underline">
        Open Funding Radar <ArrowRightIcon className="size-3.5" aria-hidden />
      </a>
    </div>
  );
}
