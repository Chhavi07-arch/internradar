import { useDeferredValue, useMemo, useState } from 'react';
import { ArrowUpRightIcon, BriefcaseIcon, GraduationCapIcon, InfoIcon, SearchIcon, TrendingUpIcon, XIcon } from 'lucide-react';

import { EmptyState, ErrorState, LoadingSkeleton } from '@/components/states';
import { PageHeader } from '@/components/PageHeader';
import { Button } from '@/components/ui/button';
import { requestFailure } from '@/lib/api';
import type { FundingEvent, HiringStatus } from '@/lib/api';
import { absoluteDate, compactUsd, isSafeUrl, plural, relativeTime, sourceLabel, timestamp } from '@/lib/format';
import { HIRING_LABELS, useFunding } from '@/lib/funding';
import { cn } from '@/lib/utils';
import { SelectField } from '../discover/FilterBar';
import { MetricStrip } from '../discover/MetricStrip';
import { CompanyMonogram } from '../discover/OpportunityCard';
import { SearchBar } from '../discover/SearchBar';

type Sort = 'newest' | 'amount';
type Filters = { query: string; round: string; sector: string; hiring: '' | HiringStatus; sort: Sort };
const NO_FILTERS: Filters = { query: '', round: '', sector: '', hiring: '', sort: 'newest' };

const MAX_ROLES = 5;

function ExternalLink({ url, children, className }: { url: string; children: React.ReactNode; className?: string }) {
  if (!isSafeUrl(url)) return <span className={className}>{children}</span>;
  return (
    <a href={url} target="_blank" rel="noopener noreferrer" className={cn('underline-offset-4 hover:underline', className)}>
      {children}
      <span className="sr-only"> (opens in a new tab)</span>
    </a>
  );
}

function RoleLinks({ roles }: { roles: FundingEvent['hiring']['roles'] }) {
  const shown = roles.slice(0, MAX_ROLES);
  if (shown.length === 0) return null;
  return (
    <ul className="grid gap-1">
      {shown.map((role) => (
        <li key={role.id} className="flex min-w-0 items-baseline gap-2 text-sm">
          <ArrowUpRightIcon className="size-3.5 shrink-0 translate-y-0.5 text-subtle" aria-hidden />
          <span className="min-w-0">
            <ExternalLink url={role.url} className="text-foreground">{role.title}</ExternalLink>
            {(role.location || role.internship) && (
              <span className="text-xs text-muted-foreground">
                {role.location ? ` · ${role.location}` : ''}
                {role.internship ? ' · Internship' : ''}
              </span>
            )}
          </span>
        </li>
      ))}
    </ul>
  );
}

/** Four tiers, from weakest to strongest evidence of hiring. Funding alone is never shown as hiring. */
function HiringBlock({ event }: { event: FundingEvent }) {
  const { hiring } = event;
  const checked = relativeTime(hiring.checkedAt);
  const careers = hiring.careersUrl && isSafeUrl(hiring.careersUrl) ? hiring.careersUrl : null;
  const board = hiring.boardKind ? sourceLabel(hiring.boardKind) : null;
  const more = Math.max(0, hiring.roles.length - MAX_ROLES);

  const tier =
    hiring.status === 'internships'
      ? 'border-cobalt-hi/50 bg-cobalt-soft'
      : hiring.status === 'open_roles'
        ? 'bg-surface'
        : 'border-dashed bg-transparent';

  return (
    <div className={cn('grid gap-2.5 rounded-md border p-3.5', tier)}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-[10px] font-medium tracking-[0.12em] text-subtle uppercase">Hiring</p>
        {checked && <p className="text-xs text-muted-foreground">Check recorded {checked}</p>}
      </div>
      {(['funded', 'check_failed', 'no_board_found'] as const).some(status => status === hiring.status) && (
        <p className="text-sm text-muted-foreground">{HIRING_LABELS[hiring.status]} · No confirmed hiring evidence.</p>
      )}
      {hiring.status === 'board_verified' && (
        <p className="text-sm text-foreground">Careers board verified, no matching open roles yet.</p>
      )}
      {hiring.status === 'open_roles' && (
        <p className="flex items-center gap-2 text-sm font-medium text-foreground">
          <BriefcaseIcon className="size-4 text-subtle" aria-hidden />
          {plural(hiring.openRoles, 'open role')} verified
        </p>
      )}
      {hiring.status === 'internships' && (
        <p className="flex items-center gap-2 text-sm font-medium text-cobalt-text">
          <GraduationCapIcon className="size-4" aria-hidden />
          {plural(hiring.internships, 'internship')} verified
          {hiring.openRoles > hiring.internships && (
            <span className="font-normal text-muted-foreground">of {plural(hiring.openRoles, 'open role')}</span>
          )}
        </p>
      )}
      {(hiring.status === 'open_roles' || hiring.status === 'internships') && <RoleLinks roles={hiring.roles} />}
      {(careers || more > 0) && hiring.status !== 'funded' && (
        <p className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-muted-foreground">
          {more > 0 && <span>+{more} more on the board</span>}
          {careers && (
            <a href={careers} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 font-medium text-cobalt-text underline-offset-4 hover:underline">
              {board ? `Careers board on ${board}` : 'Careers board'}
              <ArrowUpRightIcon className="size-3" aria-hidden />
              <span className="sr-only">for {event.company} (opens in a new tab)</span>
            </a>
          )}
        </p>
      )}
    </div>
  );
}

function FundingCard({ event }: { event: FundingEvent }) {
  const announced = relativeTime(event.publishedAt);
  const absolute = absoluteDate(event.publishedAt);
  const titleId = `funding-${event.id}`;
  return (
    <article aria-labelledby={titleId} className="grid grid-cols-[40px_minmax(0,1fr)] gap-x-4 gap-y-3 p-4 sm:p-5">
      <CompanyMonogram company={event.company} />
      <div className="grid min-w-0 gap-3">
        <div className="grid gap-1.5">
          <div className="flex flex-wrap items-center gap-x-2.5 gap-y-1">
            <h3 id={titleId} className="text-[15px] leading-snug font-semibold break-words text-foreground">{event.company}</h3>
            {event.round && (
              <span className="inline-flex h-6 items-center rounded border px-2 text-xs font-medium text-foreground">{event.round}</span>
            )}
            {event.amountText && <span className="text-sm font-medium text-foreground tabular-nums">{event.amountText}</span>}
            {event.amountUsd != null && event.amountUsd > 0 && (
              <span className="text-xs text-muted-foreground tabular-nums" title="Approximate conversion to US dollars">
                ≈ {compactUsd(event.amountUsd)} <span className="sr-only">US dollars, </span>approx.
              </span>
            )}
          </div>
          <p className="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-[13px] text-muted-foreground">
            {event.leadInvestors && (
              <>
                <span>Led by <span className="text-foreground/85">{event.leadInvestors}</span></span>
                <span aria-hidden className="text-subtle">·</span>
              </>
            )}
            <time dateTime={event.publishedAt}>
              Announced {announced ?? 'recently'}
              {absolute && <span className="text-subtle"> ({absolute})</span>}
            </time>
          </p>
        </div>

        <p className="text-sm text-pretty text-foreground/90">
          <ExternalLink url={event.articleUrl}>{event.headline}</ExternalLink>
        </p>

        {event.sectors.length > 0 && (
          <ul className="flex flex-wrap gap-1.5" aria-label="Sectors">
            {event.sectors.map((sector) => (
              <li key={sector} className="inline-flex h-6 items-center rounded bg-secondary px-2 text-xs font-medium text-muted-foreground">
                {sector}
              </li>
            ))}
          </ul>
        )}

        {event.mentions.length > 0 && (
          <p className="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-xs text-muted-foreground">
            <span>Reported by</span>
            {event.mentions.map((mention, index) => (
              <span key={`${mention.feed}-${mention.url}`}>
                <ExternalLink url={mention.url} className="text-foreground/85">
                  {mention.feed}
                </ExternalLink>
                {index < event.mentions.length - 1 && <span aria-hidden>,</span>}
              </span>
            ))}
          </p>
        )}

        <HiringBlock event={event} />
      </div>
    </article>
  );
}

export default function FundingPage() {
  const { state, retry } = useFunding();
  const [filters, setFilters] = useState<Filters>(NO_FILTERS);
  const deferred = useDeferredValue(filters.query.trim().toLowerCase());
  const events = useMemo(() => (state.status === 'ready' ? state.data.events : []), [state]);

  const rounds = useMemo(() => [...new Set(events.map((event) => event.round).filter((round): round is string => !!round))].sort(), [events]);
  const sectors = useMemo(() => [...new Set(events.flatMap((event) => event.sectors))].sort((a, b) => a.localeCompare(b)), [events]);

  const stats = useMemo(() => {
    const companies = new Set(events.map((event) => event.company.toLowerCase()));
    const withInternships = new Set(events.filter((event) => event.hiring.status === 'internships').map((event) => event.company.toLowerCase()));
    const withRoles = new Set(
      events.filter((event) => event.hiring.status === 'open_roles' || event.hiring.status === 'internships').map((event) => event.company.toLowerCase()),
    );
    return { companies: companies.size, withInternships: withInternships.size, withRoles: withRoles.size };
  }, [events]);

  const round = rounds.includes(filters.round) ? filters.round : '';
  const sector = sectors.includes(filters.sector) ? filters.sector : '';

  const visible = useMemo(() => {
    const list = events.filter(
      (event) =>
        (!deferred || event.company.toLowerCase().includes(deferred)) &&
        (!round || event.round === round) &&
        (!sector || event.sectors.includes(sector)) &&
        (!filters.hiring || event.hiring.status === filters.hiring),
    );
    const newest = (a: FundingEvent, b: FundingEvent) => timestamp(b.publishedAt) - timestamp(a.publishedAt);
    return [...list].sort(
      filters.sort === 'amount' ? (a, b) => (b.amountUsd ?? -1) - (a.amountUsd ?? -1) || newest(a, b) : newest,
    );
  }, [events, deferred, round, sector, filters.hiring, filters.sort]);

  const filtering = filters.query.trim() !== '' || round !== '' || sector !== '' || filters.hiring !== '';
  const set = <K extends keyof Filters>(key: K, value: Filters[K]) => setFilters((current) => ({ ...current, [key]: value }));
  const clear = () => setFilters((current) => ({ ...NO_FILTERS, sort: current.sort }));
  const loading = state.status === 'loading';

  return (
    <div className="mx-auto grid w-full max-w-[960px] content-start gap-6 px-4 py-6 sm:px-6 lg:px-10 lg:py-8">
      <PageHeader
        eyebrow="Intelligence"
        title="Funding Radar"
        description="Recent funding reports and careers evidence where available. Funding is a signal, not proof of hiring."
      />

      <MetricStrip
        metrics={[
          { label: 'Funded companies', value: state.status === 'ready' ? stats.companies : null, hint: 'In recent funding news', loading },
          { label: 'With internships', value: state.status === 'ready' ? stats.withInternships : null, hint: 'Verified on their board', accent: true, loading },
          { label: 'With open roles', value: state.status === 'ready' ? stats.withRoles : null, hint: 'Verified on their board', loading },
          { label: 'Funding events', value: state.status === 'ready' ? events.length : null, hint: 'Announcements tracked', loading },
        ]}
      />

      <div role="note" className="flex items-start gap-3 rounded-lg border bg-surface p-4 text-sm text-muted-foreground">
        <InfoIcon className="mt-0.5 size-4 shrink-0 text-subtle" aria-hidden />
        <p>
          A funding round doesn’t mean a company is hiring interns. InternRadar only says roles are verified after finding them on the
          company’s own careers board; everything else is a lead worth monitoring.
        </p>
      </div>

      {loading && <LoadingSkeleton label="Loading funding radar" rows={3} />}
      {state.status === 'error' && <ErrorState message={requestFailure('Could not load the funding radar.', state.error)} onRetry={retry} />}

      {state.status === 'ready' && events.length === 0 && (
        <EmptyState icon={<TrendingUpIcon />} title="No funding events yet">
          The funding feeds haven’t reported any rounds yet. Check back once they’ve been collected.
        </EmptyState>
      )}

      {state.status === 'ready' && events.length > 0 && (
        <>
          <div className="grid gap-2">
            <div className="flex flex-col gap-2 md:flex-row">
              <SearchBar value={filters.query} onChange={(value) => set('query', value)} label="Search by company" placeholder="Search company" className="flex-1" />
              <div role="group" aria-label="Sort by" className="inline-flex h-9 shrink-0 items-center rounded-md border bg-surface p-0.5">
                {(['newest', 'amount'] as const).map((value) => (
                  <button
                    key={value}
                    type="button"
                    aria-pressed={filters.sort === value}
                    onClick={() => set('sort', value)}
                    className={cn(
                      'h-full rounded-[5px] px-3 text-sm whitespace-nowrap transition-colors duration-150',
                      filters.sort === value ? 'bg-cobalt text-white' : 'text-muted-foreground hover:text-foreground',
                    )}
                  >
                    {value === 'newest' ? 'Newest' : 'Largest amount'}
                  </button>
                ))}
              </div>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              {rounds.length > 0 && (
                <SelectField
                  label="Round"
                  value={round}
                  onChange={(value) => set('round', value)}
                  className="w-full sm:w-44"
                  options={[{ value: '', label: 'All rounds' }, ...rounds.map((value) => ({ value, label: value }))]}
                />
              )}
              {sectors.length > 0 && (
                <SelectField
                  label="Sector"
                  value={sector}
                  onChange={(value) => set('sector', value)}
                  className="w-full sm:w-48"
                  options={[{ value: '', label: 'All sectors' }, ...sectors.map((value) => ({ value, label: value }))]}
                />
              )}
              <SelectField
                label="Hiring status"
                value={filters.hiring}
                onChange={(value) => set('hiring', value as Filters['hiring'])}
                className="w-full sm:w-56"
                options={[
                  { value: '', label: 'Any hiring status' },
                  ...(['internships', 'open_roles', 'board_verified', 'no_board_found', 'check_failed', 'funded'] as const).map((value) => ({ value, label: HIRING_LABELS[value] })),
                ]}
              />
            </div>
          </div>

          <div className="flex min-h-8 items-center justify-between gap-3">
            <p className="text-sm text-muted-foreground tabular-nums" aria-live="polite">
              {filtering ? `Showing ${visible.length} of ${events.length}` : plural(events.length, 'funding event')}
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
            <ul aria-label="Funding events" className="divide-y overflow-hidden rounded-lg border bg-card">
              {visible.map((event) => (
                <li key={event.id}>
                  <FundingCard event={event} />
                </li>
              ))}
            </ul>
          )}
        </>
      )}
    </div>
  );
}
