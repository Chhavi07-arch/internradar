import { useState } from 'react';
import { BookmarkCheckIcon, BookmarkIcon, ArrowUpRightIcon, InfoIcon, MapPinIcon } from 'lucide-react';

import { Button, buttonVariants } from '@/components/ui/button';
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip';
import { useResource } from '@/lib/api';
import type { Item } from '@/lib/api';
import { displayReasons, hasDeadlinePassed, isRemote, isSafeUrl, monogram, relativeTime, sourceLabels } from '@/lib/format';
import { cn } from '@/lib/utils';
import { MatchIndicator } from './MatchIndicator';
import { ResumeTailor } from './ResumeTailor';

function Tag({ children, tone = 'neutral' }: { children: React.ReactNode; tone?: 'neutral' | 'cobalt' | 'outline' | 'closed' }) {
  return (
    <span
      className={cn(
        'inline-flex h-6 max-w-full items-center rounded px-2 text-xs font-medium',
        tone === 'cobalt' && 'bg-cobalt-soft text-cobalt-soft-foreground',
        tone === 'neutral' && 'bg-secondary text-muted-foreground',
        tone === 'outline' && 'border text-foreground',
        tone === 'closed' && 'border border-destructive/40 text-destructive',
      )}
    >
      <span className="truncate">{children}</span>
    </span>
  );
}

export function CompanyMonogram({ company, className }: { company: string; className?: string }) {
  return (
    <span
      className={cn(
        'inline-flex size-10 shrink-0 items-center justify-center rounded-md border bg-secondary text-[13px] font-semibold tracking-wide text-muted-foreground',
        className,
      )}
      aria-hidden
    >
      {monogram(company)}
    </span>
  );
}

export function EligibilityNote() {
  return (
    <span className="inline-flex items-center gap-1 text-xs text-muted-foreground">
      Eligibility unknown
      <Tooltip>
        <TooltipTrigger
          className="inline-flex size-5 items-center justify-center rounded text-subtle transition-colors hover:text-foreground"
          aria-label="About eligibility"
        >
          <InfoIcon className="size-3.5" aria-hidden />
        </TooltipTrigger>
        <TooltipContent>Check the posting for eligibility and any location or work authorization requirements.</TooltipContent>
      </Tooltip>
    </span>
  );
}

type Props = {
  item: Item;
  saving: boolean;
  onToggleSave: (item: Item) => void;
  variant?: 'discover' | 'saved';
  showRelevance?: boolean;
  preferredLocations?: string[];
};

type Observation = { kind: string; board: string | null; sourceId: string; url: string | null; lastObservedAt: string; observedActive: boolean; compensation?: string[] };

type PostingSections = Record<'overview' | 'responsibilities' | 'requiredQualifications' | 'preferredQualifications' | 'eligibility', string[]>;

function PostingDetails({ item }: { item: Item }) {
  const { state, retry } = useResource<PostingSections>(`/api/listings/${encodeURIComponent(item.id)}/details`);
  const [tailoring, setTailoring] = useState(false);
  if (state.status === 'loading') return <p role="status">Loading job details…</p>;
  if (state.status === 'error') return <p>Could not load job details. <button type="button" onClick={retry} className="underline">Retry</button></p>;
  const sections = [
    ['overview', 'Role overview'], ['responsibilities', 'Responsibilities'],
    ['requiredQualifications', 'Required qualifications'], ['preferredQualifications', 'Preferred qualifications'],
    ['eligibility', 'Eligibility criteria'],
  ] as const;
  return (
    <div className="grid gap-3">
      {sections.map(([key, title]) => (
        <section key={key} className="grid gap-1">
          <h4 className="font-semibold text-foreground">{title}</h4>
          {state.data[key]?.length ? <ul className="grid gap-1">{state.data[key].map((text, i) => <li key={i}>{text}</li>)}</ul>
            : <p>Not captured. Check the original posting.</p>}
        </section>
      ))}
      <Button type="button" variant="outline" aria-expanded={tailoring} onClick={() => setTailoring(!tailoring)}>Tailor résumé</Button>
      {tailoring && <ResumeTailor item={item} requirements={[...state.data.requiredQualifications, ...state.data.eligibility]} />}
    </div>
  );
}

function ListingEvidence({ item }: { item: Item }) {
  const { state, retry } = useResource<Observation[]>(`/api/listings/${encodeURIComponent(item.id)}/evidence`);
  return (
    <div className="grid gap-2 border-t pt-3 text-xs text-muted-foreground">
      <PostingDetails item={item} />
      <h4 className="font-semibold text-foreground">Compensation and sources</h4>
      {state.status === 'ready' && !state.data.some(entry => entry.compensation?.length) && <p>Compensation not listed in captured sources.</p>}
      {item.reasons.length > 0 && <p>Ranking signals: {item.reasons.join(' · ')}</p>}
      {state.status === 'loading' && <p role="status">Loading source observations…</p>}
      {state.status === 'error' && <p>Could not load source observations. <button type="button" onClick={retry} className="underline">Retry</button></p>}
      {state.status === 'ready' && (state.data.length === 0 ? <p>No source observation recorded.</p> : (
        <ul className="grid gap-2" aria-label="Source observations">
          {state.data.map((entry) => (
            <li key={`${entry.kind}:${entry.board}:${entry.sourceId}`} className="break-words">
              <span>{entry.kind}{entry.board ? ` / ${entry.board}` : ''} · ID {entry.sourceId}</span>
              <span> · Last observed <time dateTime={entry.lastObservedAt}>{new Date(entry.lastObservedAt).toLocaleString()}</time></span>
              {entry.compensation?.map(pay => <p key={pay}>{pay}</p>)}
              {!entry.observedActive && <span> · No longer observed</span>}
              {entry.url && isSafeUrl(entry.url) && <a className="ml-2 underline" href={entry.url} target="_blank" rel="noopener noreferrer">Original posting</a>}
            </li>
          ))}
        </ul>
      ))}
    </div>
  );
}

export function OpportunityCard({ item, saving, onToggleSave, variant = 'discover', showRelevance = false, preferredLocations }: Props) {
  const [details, setDetails] = useState(false);
  const posted = relativeTime(item.postedAt);
  const seen = posted ? null : relativeTime(item.firstSeenAt);
  const closed = !item.active || hasDeadlinePassed(item);
  const remote = item.remoteRegion === 'india_compatible' ? 'Remote · India-compatible'
    : item.remoteRegion === 'restricted_elsewhere' ? 'Remote · other region listed'
      : item.remoteRegion === 'region_not_stated' ? 'Remote · region not stated'
        : !item.remoteRegion && isRemote(item) ? 'Mentions remote' : null;
  const reasons = variant === 'discover' ? displayReasons(item, preferredLocations) : [];
  const titleId = `opp-title-${item.id}`;
  const sources = sourceLabels(item);

  return (
    <article
      id={`opp-${item.id}`}
      tabIndex={-1}
      aria-labelledby={titleId}
      data-testid="opportunity"
      className={cn(
        'grid scroll-mt-24 grid-cols-[40px_minmax(0,1fr)] gap-x-4 gap-y-3 p-4 transition-colors duration-150 outline-none hover:bg-foreground/[0.02] focus-visible:bg-cobalt-soft sm:p-5',
        closed && 'opacity-75',
      )}
    >
      <CompanyMonogram company={item.company} />
      <div className="grid min-w-0 gap-3">
        <div className="flex items-start justify-between gap-4">
          <div className="grid min-w-0 gap-1">
            <h3 id={titleId} className="text-[15px] leading-snug font-semibold text-pretty break-words text-foreground">
              <button type="button" className="text-left hover:underline" aria-expanded={details}
                aria-controls={`${titleId}-details`} onClick={() => setDetails(!details)}>{item.title}</button>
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
              {(posted || seen) && (
                <>
                  <span aria-hidden className="text-subtle">·</span>
                  <time dateTime={item.postedAt ?? item.firstSeenAt}>{posted ? `Posted ${posted}` : `First seen ${seen}`}</time>
                </>
              )}
              {sources.length > 0 && (
                <>
                  <span aria-hidden className="text-subtle">·</span>
                  <span>via {sources.join(', ')}</span>
                </>
              )}
              {item.compensation && <span className="font-medium text-foreground">{item.compensation}</span>}
            </p>
          </div>
          {showRelevance && <MatchIndicator score={item.score} className="hidden shrink-0 sm:grid" />}
        </div>

        {(closed || item.internship || remote || reasons.length > 0) && (
          <ul className="flex flex-wrap gap-1.5" aria-label="Highlights">
            {closed && <li><Tag tone="closed">Closed</Tag></li>}
            {item.internship && <li><Tag tone="outline">Internship</Tag></li>}
            {remote && <li><Tag tone="outline">{remote}</Tag></li>}
            {reasons.map((reason) => (
              <li key={reason.label}>
                <Tag tone={reason.kind === 'match' ? 'cobalt' : 'neutral'}>{reason.label}</Tag>
              </li>
            ))}
          </ul>
        )}

        {showRelevance && <MatchIndicator score={item.score} className="w-full max-w-48 sm:hidden" />}

        <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
          <EligibilityNote />
          <div className="flex items-center gap-2">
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
              {variant === 'saved' ? 'Remove' : item.saved ? 'Saved' : 'Save'}
            </Button>
            {isSafeUrl(item.url) && (
              <a
                href={item.url}
                target="_blank"
                rel="noopener noreferrer"
                className={cn(buttonVariants({ variant: closed ? 'ghost' : 'outline', size: 'sm' }), 'h-8 px-3')}
              >
                {closed ? 'View posting' : 'Apply'}
                <ArrowUpRightIcon data-icon="inline-end" aria-hidden />
                <span className="sr-only">{closed ? 'for' : 'to'} {item.title} at {item.company} (opens in a new tab)</span>
              </a>
            )}
          </div>
        </div>
        <div id={`${titleId}-details`} hidden={!details}>{details && <ListingEvidence item={item} />}</div>
      </div>
    </article>
  );
}

export function OpportunityList({ children, label }: { children: React.ReactNode; label: string }) {
  return (
    <ul aria-label={label} className="divide-y overflow-hidden rounded-lg border bg-card">
      {children}
    </ul>
  );
}
