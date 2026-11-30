import { useDeferredValue, useMemo, useState } from 'react';
import { ArrowUpRightIcon, DatabaseIcon, SearchIcon, XIcon } from 'lucide-react';

import { EmptyState, ErrorState, LoadingSkeleton } from '@/components/states';
import { PageHeader, SectionHeading } from '@/components/PageHeader';
import { Button } from '@/components/ui/button';
import { requestFailure, useResource } from '@/lib/api';
import type { Platform, PlatformCategory, SourceHealth, SourceStatus, Sources } from '@/lib/api';
import { isSafeUrl, plural, relativeTime, sourceLabel } from '@/lib/format';
import { cn } from '@/lib/utils';
import { SelectField } from '../discover/FilterBar';
import { MetricStrip } from '../discover/MetricStrip';
import { SearchBar } from '../discover/SearchBar';

type Tab = 'all' | PlatformCategory;

const TABS: { id: Tab; label: string }[] = [
  { id: 'all', label: 'All' },
  { id: 'company_careers', label: 'Company careers boards' },
  { id: 'ats_provider', label: 'ATS providers' },
  { id: 'job_platform', label: 'Job platforms' },
  { id: 'startup_platform', label: 'Startup platforms' },
  { id: 'funding_intelligence', label: 'Funding intelligence' },
];

const HEALTH: Record<SourceHealth, { label: string; dot: string; text: string }> = {
  healthy: { label: 'Healthy', dot: 'bg-success', text: 'text-success' },
  degraded: { label: 'Degraded', dot: 'bg-warning', text: 'text-warning-soft-foreground' },
  failing: { label: 'Failing', dot: 'bg-destructive', text: 'text-destructive' },
  pending: { label: 'Pending first run', dot: 'bg-foreground/30', text: 'text-muted-foreground' },
  disabled: { label: 'Disabled', dot: 'bg-foreground/20', text: 'text-muted-foreground' },
};

const PLATFORM_STATUS: Record<Platform['status'], { label: string; className: string }> = {
  active: { label: 'Active', className: 'bg-cobalt-soft text-cobalt-soft-foreground' },
  planned: { label: 'Planned', className: 'border text-foreground' },
  unsupported: { label: 'Not integrated', className: 'bg-secondary text-muted-foreground' },
};

const ORIGIN_LABEL: Record<SourceStatus['origin'], string> = {
  funding_radar: 'Funding radar',
  watchlist: 'Watchlist',
  system: 'Built-in',
};

/** Which connected sources belong to a tab: by source category, or by the platform kinds in it. */
function sourceInTab(source: SourceStatus, tab: Tab, kindsByTab: Map<Tab, Set<string>>) {
  if (tab === 'all') return true;
  if (tab === 'company_careers') return source.category === 'company_board';
  if (tab === 'funding_intelligence') return source.category === 'funding_feed' || source.category === 'funding_verifier';
  return kindsByTab.get(tab)?.has(source.kind.toLowerCase()) ?? false;
}

function HealthLabel({ health }: { health: SourceHealth }) {
  const style = HEALTH[health] ?? HEALTH.pending;
  return (
    <span className={cn('inline-flex items-center gap-1.5 text-xs font-medium whitespace-nowrap', style.text)}>
      <span className={cn('size-2 rounded-full', style.dot)} aria-hidden />
      {style.label}
    </span>
  );
}

function Stat({ label, value }: { label: string; value: number }) {
  return (
    <div className="grid gap-0.5">
      <dt className="text-[11px] text-muted-foreground">{label}</dt>
      <dd className="text-sm font-medium text-foreground tabular-nums">{value}</dd>
    </div>
  );
}

function SourceRow({ source }: { source: SourceStatus }) {
  const lastSuccess = relativeTime(source.lastSuccessAt);
  const lastAttempt = relativeTime(source.lastAttemptAt);
  const board = source.boardUrl && isSafeUrl(source.boardUrl) ? source.boardUrl : source.websiteUrl && isSafeUrl(source.websiteUrl) ? source.websiteUrl : null;
  const feed = source.category !== 'company_board';
  const showError = source.lastError && source.health !== 'healthy';
  return (
    <article className={cn('grid gap-3 p-4 sm:p-5', !source.enabled && 'opacity-70')}>
      <div className="flex flex-col gap-2 sm:flex-row sm:items-start sm:justify-between sm:gap-4">
        <div className="grid min-w-0 gap-1">
          <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
            <h3 className="text-[15px] leading-snug font-semibold break-words text-foreground">{source.name}</h3>
            <span className="inline-flex h-5 items-center rounded border px-1.5 text-[11px] font-medium text-muted-foreground">{sourceLabel(source.kind)}</span>
            {source.origin === 'funding_radar' && (
              <span className="inline-flex h-5 items-center rounded bg-cobalt-soft px-1.5 text-[11px] font-medium text-cobalt-soft-foreground">
                {ORIGIN_LABEL.funding_radar}
              </span>
            )}
          </div>
          <p className="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-[13px] text-muted-foreground">
            {source.company && source.company !== source.name && (
              <>
                <span className="text-foreground/85">{source.company}</span>
                <span aria-hidden className="text-subtle">·</span>
              </>
            )}
            <span>{lastSuccess ? `Last success ${lastSuccess}` : source.lastSuccessfulWindow ? 'Previous success time unavailable' : 'No successful run yet'}</span>
            {lastAttempt && lastAttempt !== lastSuccess && (
              <>
                <span aria-hidden className="text-subtle">·</span>
                <span>Last attempt {lastAttempt}</span>
              </>
            )}
          </p>
        </div>
        <HealthLabel health={source.health} />
      </div>

      {showError && (
        <p className="line-clamp-2 rounded border bg-surface px-2.5 py-1.5 font-mono text-xs break-all text-muted-foreground" title={source.lastError ?? undefined}>
          {source.lastError}
        </p>
      )}

      <div className="flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
        <dl className="flex flex-wrap gap-x-6 gap-y-2">
          {feed ? (
            <Stat label="Funding mentions" value={source.fundingMentions} />
          ) : (
            <>
              <Stat label="Active listings" value={source.activeListings} />
              <Stat label="Internships" value={source.internshipListings} />
            </>
          )}
        </dl>
        {board && (
          <a href={board} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 text-sm font-medium text-cobalt-text underline-offset-4 hover:underline">
            {feed ? 'Open feed' : 'Open board'}
            <ArrowUpRightIcon className="size-3.5" aria-hidden />
            <span className="sr-only">for {source.name} (opens in a new tab)</span>
          </a>
        )}
      </div>
    </article>
  );
}

function PlatformRow({ platform }: { platform: Platform }) {
  const status = PLATFORM_STATUS[platform.status] ?? PLATFORM_STATUS.unsupported;
  return (
    <article className="grid gap-2 p-4 sm:grid-cols-[minmax(0,1fr)_auto] sm:gap-6 sm:p-5">
      <div className="grid min-w-0 gap-1">
        <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
          <h3 className="text-[15px] font-semibold text-foreground">
            {isSafeUrl(platform.websiteUrl) ? (
              <a href={platform.websiteUrl} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 underline-offset-4 hover:underline">
                {platform.name}
                <ArrowUpRightIcon className="size-3.5 text-subtle" aria-hidden />
                <span className="sr-only"> website (opens in a new tab)</span>
              </a>
            ) : (
              platform.name
            )}
          </h3>
          <span className={cn('inline-flex h-5 items-center rounded px-1.5 text-[11px] font-medium', status.className)}>{status.label}</span>
        </div>
        {platform.integration && <p className="text-xs text-muted-foreground">Integration: {platform.integration}</p>}
        {platform.note && <p className="text-sm text-pretty text-muted-foreground">{platform.note}</p>}
        {platform.status !== 'active' && isSafeUrl(platform.websiteUrl) && (
          <a href={platform.websiteUrl} target="_blank" rel="noopener noreferrer" className="w-fit text-sm text-cobalt-text underline-offset-4 hover:underline">Open provider site for manual search</a>
        )}
      </div>
      <p className="text-sm text-muted-foreground tabular-nums sm:text-right">
        <span className="font-medium text-foreground">{platform.connectedSources}</span> with a successful fetch
      </p>
    </article>
  );
}

export default function SourcesPage() {
  const { state, retry } = useResource<Sources>('/api/sources');
  const [tab, setTab] = useState<Tab>('all');
  const [query, setQuery] = useState('');
  const [health, setHealth] = useState<'' | SourceHealth>('');
  const deferred = useDeferredValue(query.trim().toLowerCase());
  const data = state.status === 'ready' ? state.data : null;
  const sources = useMemo(() => data?.sources ?? [], [data]);
  const platforms = useMemo(() => data?.platforms ?? [], [data]);

  const kindsByTab = useMemo(() => {
    const map = new Map<Tab, Set<string>>();
    for (const platform of platforms) {
      if (!platform.sourceKind) continue;
      const set = map.get(platform.category) ?? new Set<string>();
      set.add(platform.sourceKind.toLowerCase());
      map.set(platform.category, set);
    }
    return map;
  }, [platforms]);

  const summary = useMemo(
    () => ({
      active: sources.filter((source) => source.enabled).length,
      healthy: sources.filter((source) => source.health === 'healthy').length,
      failing: sources.filter((source) => source.health === 'failing').length,
      listings: sources.reduce((total, source) => total + (source.activeListings || 0), 0),
    }),
    [sources],
  );

  const words = deferred.split(/\s+/).filter(Boolean);
  const matches = (text: string) => words.every((word) => text.toLowerCase().includes(word));

  const visibleSources = sources.filter(
    (source) =>
      sourceInTab(source, tab, kindsByTab) &&
      (!health || source.health === health) &&
      matches(`${source.name} ${source.company ?? ''} ${source.kind} ${sourceLabel(source.kind)}`),
  );
  const visiblePlatforms = platforms.filter(
    (platform) => (tab === 'all' || platform.category === tab) && matches(`${platform.name} ${platform.integration} ${platform.note}`),
  );

  const filtering = query.trim() !== '' || health !== '';
  const clear = () => {
    setQuery('');
    setHealth('');
  };
  const loading = state.status === 'loading';

  return (
    <div className="mx-auto grid w-full max-w-[960px] content-start gap-6 px-4 py-6 sm:px-6 lg:px-10 lg:py-8">
      <PageHeader
        eyebrow="Intelligence"
        title="Sources"
        description="Where InternRadar looks for listings and funding news, and how each source is doing right now."
      />

      <MetricStrip
        metrics={[
          { label: 'Enabled sources', value: data ? summary.active : null, hint: data ? `of ${plural(sources.length, 'source')}` : 'Enabled', loading },
          { label: 'Healthy', value: data ? summary.healthy : null, hint: 'Fetch health, not job freshness', accent: true, loading },
          { label: 'Failing', value: data ? summary.failing : null, hint: 'Need attention', loading },
          { label: 'Active board sightings', value: data ? summary.listings : null, hint: data?.uniqueOpenListings == null ? 'Sum across boards; not unique jobs' : `${data.uniqueOpenListings.toLocaleString()} unique open linkable jobs`, loading },
        ]}
      />

      {loading && <LoadingSkeleton label="Loading sources" rows={3} />}
      {state.status === 'error' && <ErrorState message={requestFailure('Could not load sources.', state.error)} onRetry={retry} />}

      {data && (
        <>
          <div className="grid gap-2">
            <div role="group" aria-label="Category" className="flex flex-wrap gap-1.5">
              {TABS.map((entry) => (
                <button
                  key={entry.id}
                  type="button"
                  aria-pressed={tab === entry.id}
                  onClick={() => setTab(entry.id)}
                  className={cn(
                    'inline-flex h-8 items-center rounded-md border px-3 text-sm whitespace-nowrap transition-colors duration-150',
                    tab === entry.id ? 'border-cobalt bg-cobalt text-white' : 'bg-surface text-muted-foreground hover:border-foreground/20 hover:text-foreground',
                  )}
                >
                  {entry.label}
                </button>
              ))}
            </div>
            <div className="flex flex-col gap-2 sm:flex-row">
              <SearchBar value={query} onChange={setQuery} label="Search sources and platforms" placeholder="Search sources and platforms" className="flex-1" />
              <SelectField
                label="Health"
                value={health}
                onChange={(value) => setHealth(value as '' | SourceHealth)}
                className="w-full sm:w-48"
                options={[{ value: '', label: 'Any health' }, ...(Object.keys(HEALTH) as SourceHealth[]).map((value) => ({ value, label: HEALTH[value].label }))]}
              />
            </div>
            {filtering && (
              <div>
                <Button variant="ghost" size="sm" onClick={clear}>
                  <XIcon data-icon="inline-start" aria-hidden /> Clear filters
                </Button>
              </div>
            )}
          </div>

          <section aria-labelledby="connected-heading" className="grid gap-4">
            <SectionHeading id="connected-heading" title="Configured sources">
              {filtering || tab !== 'all' ? `Showing ${visibleSources.length} of ${sources.length}` : plural(sources.length, 'source')}
            </SectionHeading>
            {sources.length === 0 ? (
              <EmptyState icon={<DatabaseIcon />} title="No sources connected yet">
                Sources appear here once the research worker has registered them.
              </EmptyState>
            ) : visibleSources.length === 0 ? (
              <EmptyState icon={<SearchIcon />} title="No sources match">
                Try another category, health status or search.
              </EmptyState>
            ) : (
              <ul aria-label="Configured sources" className="divide-y overflow-hidden rounded-lg border bg-card">
                {visibleSources.map((source) => (
                  <li key={source.id}>
                    <SourceRow source={source} />
                  </li>
                ))}
              </ul>
            )}
          </section>

          {!health && (
            <section aria-labelledby="platforms-heading" className="grid gap-4">
              <SectionHeading id="platforms-heading" title="Platforms">
                Job boards, ATS providers and data sources, and whether InternRadar reads from them.
              </SectionHeading>
              {visiblePlatforms.length === 0 ? (
                <p className="text-sm text-muted-foreground">No platforms in this view.</p>
              ) : (
                <ul aria-label="Platforms" className="divide-y overflow-hidden rounded-lg border bg-card">
                  {visiblePlatforms.map((platform) => (
                    <li key={platform.slug}>
                      <PlatformRow platform={platform} />
                    </li>
                  ))}
                </ul>
              )}
            </section>
          )}
        </>
      )}
    </div>
  );
}
