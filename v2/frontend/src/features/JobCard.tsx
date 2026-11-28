import { BookmarkCheckIcon, BookmarkIcon, Building2Icon, ClockIcon, ExternalLinkIcon, MapPinIcon } from 'lucide-react';

import { Badge } from '@/components/ui/badge';
import { Button, buttonVariants } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';
import type { Item } from '@/lib/api';
import { cn } from '@/lib/utils';

const relativeFormat = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' });
const UNITS: [Intl.RelativeTimeFormatUnit, number][] = [
  ['year', 365 * 24 * 3600],
  ['month', 30 * 24 * 3600],
  ['week', 7 * 24 * 3600],
  ['day', 24 * 3600],
  ['hour', 3600],
  ['minute', 60],
];

export function relativeTime(iso: string | null, now = Date.now()) {
  if (!iso) return null;
  const time = Date.parse(iso);
  if (Number.isNaN(time)) return null;
  const seconds = Math.round((time - now) / 1000);
  for (const [unit, size] of UNITS) {
    if (Math.abs(seconds) >= size) return relativeFormat.format(Math.round(seconds / size), unit);
  }
  return 'just now';
}

export function isSafeUrl(url: string) {
  return typeof url === 'string' && url.startsWith('https://');
}

type Props = {
  item: Item;
  saving: boolean;
  onToggleSave: (item: Item) => void;
  showClosed?: boolean;
};

export function JobCard({ item, saving, onToggleSave, showClosed }: Props) {
  const posted = relativeTime(item.postedAt);
  const seen = posted ? null : relativeTime(item.firstSeenAt);
  const closed = showClosed && !item.active;
  const fullDate = item.postedAt ?? item.firstSeenAt;

  return (
    <Card className={cn('gap-3 p-4 sm:p-5', closed && 'opacity-80')}>
      <article className="grid gap-3" aria-labelledby={`job-${item.id}`}>
        <div className="flex items-start gap-3">
          <div className="grid min-w-0 flex-1 gap-1">
            <h3 id={`job-${item.id}`} className="text-base leading-snug font-semibold break-words">
              {item.title}
            </h3>
            <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm text-muted-foreground">
              <span className="inline-flex min-w-0 items-center gap-1.5">
                <Building2Icon className="size-3.5 shrink-0" aria-hidden />
                <span className="break-words">{item.company}</span>
              </span>
              {item.location && (
                <span className="inline-flex min-w-0 items-center gap-1.5">
                  <MapPinIcon className="size-3.5 shrink-0" aria-hidden />
                  <span className="break-words">{item.location}</span>
                </span>
              )}
              {(posted || seen) && (
                <span className="inline-flex items-center gap-1.5">
                  <ClockIcon className="size-3.5 shrink-0" aria-hidden />
                  <time dateTime={fullDate}>{posted ? `Posted ${posted}` : `First seen ${seen}`}</time>
                </span>
              )}
            </div>
          </div>
          <Button
            variant={item.saved ? 'secondary' : 'ghost'}
            size="sm"
            className="shrink-0"
            aria-pressed={item.saved}
            aria-label={item.saved ? `Remove ${item.title} from saved` : `Save ${item.title}`}
            disabled={saving}
            onClick={() => onToggleSave(item)}
          >
            {item.saved ? <BookmarkCheckIcon className="text-brand" /> : <BookmarkIcon />}
            <span className="hidden sm:inline">{item.saved ? 'Saved' : 'Save'}</span>
          </Button>
        </div>

        {(closed || item.internship || item.reasons.length > 0) && (
          <ul className="flex flex-wrap gap-1.5" aria-label="Highlights">
            {closed && (
              <li><Badge variant="destructive">Closed</Badge></li>
            )}
            {item.internship && (
              <li><Badge className="bg-brand-soft text-brand-soft-foreground">Internship</Badge></li>
            )}
            {item.reasons.map((reason) => (
              <li key={reason}>
                <Badge variant="outline" className="h-auto max-w-full whitespace-normal text-muted-foreground">{reason}</Badge>
              </li>
            ))}
          </ul>
        )}

        <div className="flex flex-wrap items-center justify-between gap-2 border-t pt-3">
          <p className="text-xs text-muted-foreground">Eligibility not specified — check the posting for requirements.</p>
          {isSafeUrl(item.url) && !closed && (
            <a
              href={item.url}
              target="_blank"
              rel="noopener noreferrer"
              className={cn(buttonVariants({ variant: 'outline', size: 'sm' }))}
            >
              Apply on company site
              <ExternalLinkIcon data-icon="inline-end" aria-hidden />
              <span className="sr-only">(opens in a new tab)</span>
            </a>
          )}
        </div>
      </article>
    </Card>
  );
}

export function JobCardSkeleton() {
  return (
    <Card className="gap-3 p-4 sm:p-5" aria-hidden>
      <div className="flex items-start justify-between gap-3">
        <div className="grid flex-1 gap-2">
          <Skeleton className="h-5 w-3/4" />
          <Skeleton className="h-4 w-1/2" />
        </div>
        <Skeleton className="size-7" />
      </div>
      <div className="flex gap-1.5">
        <Skeleton className="h-5 w-20 rounded-full" />
        <Skeleton className="h-5 w-28 rounded-full" />
      </div>
      <div className="flex items-center justify-between border-t pt-3">
        <Skeleton className="h-3 w-40" />
        <Skeleton className="h-7 w-36" />
      </div>
    </Card>
  );
}
