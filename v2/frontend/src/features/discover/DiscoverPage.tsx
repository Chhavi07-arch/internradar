import { useDeferredValue, useEffect, useMemo, useState } from 'react';
import { ArrowRightIcon, InboxIcon, InfoIcon, SearchIcon, XIcon } from 'lucide-react';

import { EmptyState, ErrorState, LoadingSkeleton } from '@/components/states';
import { SectionHeading } from '@/components/PageHeader';
import { Button } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';
import type { Item, Profile, Session } from '@/lib/api';
import { requestFailure } from '@/lib/api';
import { isRemote, matchesQuery, plural, referenceTime } from '@/lib/format';
import { prefersReducedMotion, useMediaQuery } from '@/lib/media';
import { href } from '@/lib/router';
import { useWorkspace } from '../workspace-data';
import { CareerFocus } from '../insights/CareerFocus';
import { EligibilityPanel } from '../insights/EligibilityPanel';
import { FundingRail } from '../insights/FundingRail';
import { ProfileSummary } from '../insights/ProfileSummary';
import { RadarComposition } from '../insights/RadarComposition';
import { RailSection } from '../insights/RailSection';
import { RecentlyDiscovered } from '../insights/RecentlyDiscovered';
import { UpcomingDeadlines } from '../insights/UpcomingDeadlines';
import { SelectField, SortControl, ToggleChip } from './FilterBar';
import type { SortOrder } from './FilterBar';
import { MetricStrip } from './MetricStrip';
import type { Metric } from './MetricStrip';
import { OpportunityCard, OpportunityList } from './OpportunityCard';
import { SearchBar } from './SearchBar';
import { Welcome } from './Welcome';

export const THIN_FEED = 5;

type Filters = { query: string; internshipsOnly: boolean; remoteOnly: boolean; company: string; sort: SortOrder };
const NO_FILTERS: Filters = { query: '', internshipsOnly: false, remoteOnly: false, company: '', sort: 'best' };

function Banner({ tone, children }: { tone: 'cobalt' | 'warning'; children: React.ReactNode }) {
  return (
    <div
      role="status"
      className={
        tone === 'cobalt'
          ? 'flex flex-col gap-3 rounded-lg border border-cobalt-hi/40 bg-cobalt-soft p-4 sm:flex-row sm:items-center sm:justify-between'
          : 'flex items-start gap-3 rounded-lg border border-warning/30 bg-warning-soft p-4 text-sm text-warning-soft-foreground'
      }
    >
      {children}
    </div>
  );
}

export function DiscoverPage({ session, profile }: { session: Session; profile: Profile }) {
  const { recommendations, retryRecommendations, recommendationsStale, saves, pendingIds, toggleSave, deadlines } = useWorkspace();
  const [filters, setFilters] = useState<Filters>(NO_FILTERS);
  const [focusId, setFocusId] = useState<string | null>(null);
  const wide = useMediaQuery('(min-width: 1280px)');
  const query = useDeferredValue(filters.query.trim().toLowerCase());
  const data = recommendations.status === 'ready' ? recommendations.data : null;
  const items = useMemo(() => data?.items ?? [], [data]);

  const companies = useMemo(() => {
    const counts = new Map<string, number>();
    for (const item of items) counts.set(item.company, (counts.get(item.company) ?? 0) + 1);
    return [...counts.entries()].sort((a, b) => a[0].localeCompare(b[0]));
  }, [items]);

  // A company filter that no longer exists after a refresh shouldn't hide everything.
  const company = companies.some(([name]) => name === filters.company) ? filters.company : '';

  const visible = useMemo(() => {
    const list = items.filter(
      (item) =>
        (!filters.internshipsOnly || item.internship) &&
        (!filters.remoteOnly || isRemote(item)) &&
        (!company || item.company === company) &&
        matchesQuery(item, query),
    );
    return filters.sort === 'newest' ? [...list].sort((a, b) => referenceTime(b) - referenceTime(a)) : list;
  }, [items, filters, company, query]);

  const filtering = query !== '' || filters.internshipsOnly || filters.remoteOnly || company !== '';
  const set = <K extends keyof Filters>(key: K, value: Filters[K]) => setFilters((current) => ({ ...current, [key]: value }));
  const clearFilters = () => setFilters((current) => ({ ...NO_FILTERS, sort: current.sort }));

  useEffect(() => {
    if (!focusId) return;
    const element = document.getElementById(`opp-${focusId}`);
    if (!element) return;
    element.scrollIntoView({ behavior: prefersReducedMotion() ? 'auto' : 'smooth', block: 'center' });
    element.focus({ preventScroll: true });
    setFocusId(null);
  }, [focusId, visible]);

  function reveal(item: Item) {
    if (!visible.some((entry) => entry.id === item.id)) clearFilters();
    setFocusId(item.id);
  }

  const loading = recommendations.status === 'loading';
  const personalized = data?.personalized ?? false;
  const savesCount = saves.status === 'ready' ? saves.data.items.length : null;
  const closedSaves = saves.status === 'ready' ? saves.data.items.filter((item) => !item.active).length : 0;
  const internships = items.filter((item) => item.internship).length;

  const metrics: Metric[] = [
    { label: 'Open listings', value: data?.catalogueSize ?? null, hint: 'In the catalogue', loading },
    {
      label: personalized || !data ? 'Recommendations shown' : 'Recent listings shown',
      value: data ? items.length : null,
      hint: personalized ? 'In your ranked feed' : 'In the Discover feed',
      accent: true,
      loading,
    },
    {
      label: 'Internships in feed',
      value: data ? internships : null,
      hint: data ? `of ${plural(items.length, 'listing')}` : 'Internship titles',
      loading,
    },
    {
      label: 'Saved',
      value: savesCount,
      hint: closedSaves > 0 ? `${closedSaves} closed` : 'On your shortlist',
      loading: saves.status === 'loading',
    },
  ];

  let context: React.ReactNode = 'Loading your radar…';
  if (recommendations.status === 'error') context = 'Your recommendations couldn’t be loaded right now.';
  else if (data && data.catalogueSize === 0) context = 'No listings have been collected yet.';
  else if (data && personalized) context = `Showing ${plural(items.length, 'recommendation')} based on your preferences.`;
  else if (data) context = `Showing ${plural(items.length, 'recent listing')}. Add target roles to get recommendations.`;

  return (
    <div className="mx-auto w-full max-w-[1320px] px-4 py-6 sm:px-6 lg:px-10 lg:py-8 xl:grid xl:grid-cols-[minmax(0,1fr)_320px] xl:gap-10">
      <div className="grid min-w-0 content-start gap-8">
        <Welcome session={session} context={context} />
        <MetricStrip metrics={metrics} />

        <section aria-labelledby="discover-heading" className="grid gap-4">
          <SectionHeading id="discover-heading" title={personalized ? 'Ranked for you' : 'Latest listings'}>
            {personalized ? 'A ranked selection based on your roles and preferences.' : 'A selection of recent listings from current sources.'}
          </SectionHeading>

          {recommendationsStale && !loading && <p role="status" className="text-sm text-muted-foreground">Could not refresh. Showing previously loaded recommendations. <button type="button" className="underline" onClick={retryRecommendations}>Retry refresh</button></p>}
          {loading && <LoadingSkeleton label="Loading recommendations" rows={4} />}
          {recommendations.status === 'error' && (
            <ErrorState message={requestFailure('Could not load recommendations.', recommendations.error)} onRetry={retryRecommendations} />
          )}

          {data && data.catalogueSize === 0 && (
            <EmptyState icon={<InboxIcon />} title="No listings yet">
              The research worker hasn’t imported any jobs. Check back once listings have been collected.
            </EmptyState>
          )}

          {data && data.catalogueSize > 0 && (
            <>
              {!personalized && (
                <Banner tone="cobalt">
                  <div className="grid gap-0.5">
                    <p className="text-sm font-medium text-foreground">These listings aren’t personalized yet</p>
                    <p className="text-sm text-muted-foreground">Add target roles to get personalized recommendations.</p>
                  </div>
                  <a href={href('profile')} className="inline-flex h-8 shrink-0 items-center gap-1.5 self-start rounded-md bg-cobalt px-3 text-sm font-medium text-white transition-colors hover:bg-cobalt-hi sm:self-auto">
                    Complete your profile <ArrowRightIcon className="size-3.5" aria-hidden />
                  </a>
                </Banner>
              )}
              {personalized && items.length > 0 && items.length < THIN_FEED && (
                <Banner tone="warning">
                  <InfoIcon className="mt-0.5 size-4 shrink-0" aria-hidden />
                  <p>
                    Your feed has only a few recommendations. Broadening your preferences may surface more.{' '}
                    <a href={href('profile')} className="font-medium underline underline-offset-2">Edit preferences</a>
                  </p>
                </Banner>
              )}

              {items.length === 0 ? (
                <EmptyState
                  icon={<SearchIcon />}
                  title="No matches yet"
                  action={<a href={href('profile')} className="text-sm font-medium text-cobalt-text underline-offset-4 hover:underline">Adjust your preferences</a>}
                >
                  No recommendations were found for your preferences in the current feed.
                </EmptyState>
              ) : (
                <>
                  <div className="grid gap-2" data-testid="filter-bar">
                    <div className="flex flex-col gap-2 md:flex-row">
                      <SearchBar
                        value={filters.query}
                        onChange={(value) => set('query', value)}
                        label="Search the feed by title, company or location"
                        placeholder="Search title, company or location"
                        className="flex-1"
                      />
                      <SortControl value={filters.sort} personalized={personalized} onChange={(value) => set('sort', value)} />
                    </div>
                    <div className="flex flex-wrap items-center gap-2">
                      <ToggleChip pressed={filters.internshipsOnly} onChange={(value) => set('internshipsOnly', value)}>Internships only</ToggleChip>
                      <ToggleChip pressed={filters.remoteOnly} onChange={(value) => set('remoteOnly', value)}>Mentions remote</ToggleChip>
                      <SelectField
                        label="Company"
                        value={company}
                        onChange={(value) => set('company', value)}
                        className="w-full sm:w-56"
                        options={[{ value: '', label: 'All companies' }, ...companies.map(([name, count]) => ({ value: name, label: `${name} (${count})` }))]}
                      />
                    </div>
                    <p className="text-xs text-muted-foreground">
                      Search and filters apply only to this feed, not the full catalogue.
                      {filters.remoteOnly && ' The remote filter checks title and location text, not where you can work from.'}
                    </p>
                  </div>

                  <div className="flex min-h-8 items-center justify-between gap-3">
                    <p className="text-sm text-muted-foreground tabular-nums" aria-live="polite">
                      {filtering ? `Showing ${visible.length} of ${plural(items.length, personalized ? 'recommendation' : 'recent listing')}` : `Showing ${plural(items.length, personalized ? 'recommendation' : 'recent listing')}`}
                    </p>
                    {filtering && (
                      <Button variant="ghost" size="sm" onClick={clearFilters}>
                        <XIcon data-icon="inline-start" aria-hidden /> Clear filters
                      </Button>
                    )}
                  </div>

                  {visible.length === 0 ? (
                    <EmptyState
                      icon={<SearchIcon />}
                      title="Nothing in this feed matches these filters"
                      action={
                        <Button variant="outline" size="sm" onClick={clearFilters}>
                          <XIcon data-icon="inline-start" aria-hidden /> Clear filters
                        </Button>
                      }
                    />
                  ) : (
                    <OpportunityList label={personalized ? 'Recommendations' : 'Listings'}>
                      {visible.map((item) => (
                        <li key={item.id}>
                          <OpportunityCard item={item} saving={pendingIds.has(item.id)} onToggleSave={(entry) => void toggleSave(entry)} showRelevance={personalized} preferredLocations={profile.locations} />
                        </li>
                      ))}
                    </OpportunityList>
                  )}
                </>
              )}
            </>
          )}
        </section>
      </div>

      <aside
        aria-label="Profile and feed insights"
        className="mt-10 h-fit overflow-hidden rounded-lg border bg-surface xl:sticky xl:top-8 xl:mt-0 xl:max-h-[calc(100dvh-4rem)] xl:overflow-y-auto"
        data-testid="insights"
      >
        <RailSection title="Profile" collapsible={!wide} defaultOpen>
          <ProfileSummary session={session} profile={profile} />
        </RailSection>
        <RailSection title="Career focus" collapsible={!wide}>
          <CareerFocus profile={profile} />
        </RailSection>
        <RailSection title="Upcoming deadlines" collapsible={!wide}>
          <UpcomingDeadlines state={deadlines} />
        </RailSection>
        <RailSection title="Eligibility" collapsible={!wide}>
          {data ? <EligibilityPanel /> : <RailPlaceholder failed={recommendations.status === 'error'} />}
        </RailSection>
        <RailSection title="Funding radar" collapsible={!wide}>
          <FundingRail />
        </RailSection>
        <RailSection title={personalized ? 'Radar · recommendations' : 'Radar · listings'} collapsible={!wide}>
          {data ? <RadarComposition items={items} /> : <RailPlaceholder failed={recommendations.status === 'error'} />}
        </RailSection>
        <RailSection title="Recently discovered" collapsible={!wide}>
          {data ? <RecentlyDiscovered items={items} onSelect={reveal} /> : <RailPlaceholder failed={recommendations.status === 'error'} />}
        </RailSection>
      </aside>
    </div>
  );
}

function RailPlaceholder({ failed }: { failed: boolean }) {
  if (failed) return <p className="text-sm text-muted-foreground">Unavailable until recommendations load.</p>;
  return (
    <div className="grid gap-2" aria-hidden>
      <Skeleton className="h-3 w-3/4" />
      <Skeleton className="h-3 w-1/2" />
      <Skeleton className="h-3 w-2/3" />
    </div>
  );
}
