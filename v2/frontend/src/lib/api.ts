import { useCallback, useEffect, useRef, useState } from 'react';

export type Session = {
  authenticated: boolean;
  loginAvailable: boolean;
  name?: string | null;
  email?: string | null;
};

export type EmploymentPreference = 'internships' | 'any';

export type Preferences = {
  roles: string[];
  locations: string[];
  remote: boolean;
  employmentPreference?: EmploymentPreference;
  graduationYear: number | null;
};

export type Profile = Preferences & { status: 'pending' | 'completed' | 'skipped' };

export type Item = {
  id: string;
  title: string;
  company: string;
  location: string | null;
  url: string;
  postedAt: string | null;
  firstSeenAt: string;
  internship: boolean;
  score: number;
  reasons: string[];
  eligibility: 'not_specified';
  saved: boolean;
  active: boolean;
  /** Application deadline when the source publishes one; most ATS boards don't. */
  compensation?: string | null;
  closesAt: string | null;
  closesOn?: string | null;
  /** Source kinds the listing was found on, e.g. ["greenhouse", "ashby"]. */
  sources: string[];
  remoteRegion?: 'india_compatible' | 'restricted_elsewhere' | 'region_not_stated' | 'not_remote';
};

export type Recommendations = { personalized: boolean; catalogueSize: number; items: Item[] };
export type Saves = { items: Item[] };

export type DeadlineGroup = 'today' | 'within_3' | 'within_7' | 'within_14' | 'later' | 'expired';
export type DeadlineItem = Item & { group: DeadlineGroup; daysRemaining: number };
export type Deadlines = { upcomingCount: number; unknownCount: number; expiredCount: number; items: DeadlineItem[] };

export type HiringStatus = 'funded' | 'check_failed' | 'no_board_found' | 'board_verified' | 'open_roles' | 'internships';
export type FundingEvent = {
  id: string;
  company: string;
  round: string | null;
  amountText: string | null;
  amountUsd: number | null;
  leadInvestors: string | null;
  sectors: string[];
  publishedAt: string;
  headline: string;
  articleUrl: string;
  mentions: { feed: string; url: string; headline: string; publishedAt: string | null }[];
  hiring: {
    status: HiringStatus;
    boardKind: string | null;
    careersUrl: string | null;
    openRoles: number;
    internships: number;
    checkedAt: string | null;
    roles: { id: string; title: string; location: string | null; url: string; internship: boolean }[];
  };
};
export type Funding = { events: FundingEvent[] };

export type SourceHealth = 'healthy' | 'degraded' | 'failing' | 'pending' | 'disabled';
export type SourceStatus = {
  id: string;
  name: string;
  kind: string;
  category: 'company_board' | 'funding_feed' | 'funding_verifier';
  origin: 'watchlist' | 'funding_radar' | 'system';
  enabled: boolean;
  company: string | null;
  websiteUrl: string | null;
  boardUrl: string | null;
  health: SourceHealth;
  lastSuccessAt: string | null;
  lastState: string | null;
  lastError: string | null;
  lastAttemptAt: string | null;
  lastSuccessfulWindow?: string | null;
  completedAt?: string | null;
  activeListings: number;
  internshipListings: number;
  fundingMentions: number;
};
export type PlatformCategory = 'job_platform' | 'startup_platform' | 'ats_provider' | 'company_careers' | 'funding_intelligence';
export type Platform = {
  slug: string;
  name: string;
  category: PlatformCategory;
  websiteUrl: string;
  integration: string;
  status: 'active' | 'planned' | 'unsupported';
  note: string;
  sourceKind: string | null;
  connectedSources: number;
};
export type Sources = { sources: SourceStatus[]; platforms: Platform[]; uniqueOpenListings?: number };

export type Suggestion = { value: string; origin: 'curated' | 'catalogue'; count: number | null };
export type Suggestions = { suggestions: Suggestion[] };

export type LoadState<T> = { status: 'loading' } | { status: 'error'; error: unknown } | { status: 'ready'; data: T };

export class RequestError extends Error {
  constructor(readonly status: number) {
    super(`Request failed (${status})`);
  }
}

export async function request(path: string, init: RequestInit = {}) {
  const response = await fetch(path, { ...init, credentials: 'same-origin', cache: 'no-store', redirect: 'error' });
  if (!response.ok) throw new RequestError(response.status);
  return response;
}

export async function getJson<T>(path: string, signal?: AbortSignal): Promise<T> {
  return (await request(path, { signal, headers: { Accept: 'application/json' } })).json();
}

/** Fetches a fresh CSRF token, then sends the mutation with the token header the server names. */
export async function mutate(path: string, method: 'PUT' | 'POST' | 'DELETE', body?: unknown) {
  const { headerName, token } = await getJson<{ headerName: string; token: string }>('/api/csrf');
  const headers = new Headers({ Accept: 'application/json', [headerName]: token });
  if (body !== undefined) headers.set('Content-Type', 'application/json');
  return request(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
}

export function profileFailure(error: unknown, saving: boolean) {
  const action = saving ? 'Could not save your profile.' : 'Could not skip setup.';
  if (!(error instanceof RequestError)) return `${action} Check that the local app is running, then try again.`;
  if (error.status === 401) return `${action} Your session has ended. Reload and sign in again.`;
  if (error.status === 403) return `${action} The server rejected the request. Reload the page and try again (403).`;
  if (error.status === 400) return `${action} Check your roles, locations, listing type, and graduation year.`;
  return `${action} The server returned ${error.status}. Please try again.`;
}

/** Status-specific explanation for any other failed request. */
export function requestFailure(action: string, error: unknown, notFound?: string) {
  if (!(error instanceof RequestError)) return `${action} Check that the local app is running, then try again.`;
  if (error.status === 401) return `${action} Your session has ended. Reload and sign in again.`;
  if (error.status === 403) return `${action} The server rejected the request. Reload the page and try again (403).`;
  if (error.status === 404 && notFound) return `${action} ${notFound}`;
  return `${action} The server returned ${error.status}. Please try again.`;
}

export function useResource<T>(path: string) {
  const [state, setState] = useState<LoadState<T>>({ status: 'loading' });
  const [stale, setStale] = useState(false);
  const request = useRef<AbortController | null>(null);
  const lastRefresh = useRef(0);

  const load = useCallback((quiet: boolean, throttle = false) => {
    if (throttle && (request.current || Date.now() - lastRefresh.current < 30_000)) return;
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    lastRefresh.current = Date.now();
    setStale(false);
    if (!quiet) setState({ status: 'loading' });
    getJson<T>(path, controller.signal).then(
      (data) => {
        if (!controller.signal.aborted) setState({ status: 'ready', data });
      },
      (error: unknown) => {
        if (controller.signal.aborted) return;
        if (quiet && !(error instanceof RequestError && [401, 403].includes(error.status))) {
          setStale(true);
          setState((current) => current.status === 'ready' ? current : { status: 'error', error });
        } else setState({ status: 'error', error });
      },
    ).finally(() => {
      if (request.current === controller) request.current = null;
    });
  }, [path]);

  useEffect(() => {
    load(false);
    return () => request.current?.abort();
  }, [load]);

  const retry = useCallback(() => load(false), [load]);
  const refresh = useCallback(() => load(true), [load]);
  const refreshOnReturn = useCallback(() => load(true, true), [load]);
  return { state, retry, refresh, refreshOnReturn, stale, setState };
}
