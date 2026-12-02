import { useSyncExternalStore } from 'react';

/** Hash routes keep the Spring server serving only "/" while back/forward still work. */
export type Route = 'discover' | 'browse' | 'saved' | 'deadlines' | 'funding' | 'sources' | 'profile' | 'resume';

const ROUTES: readonly Route[] = ['discover', 'browse', 'saved', 'deadlines', 'funding', 'sources', 'profile', 'resume'];

export const ROUTE_TITLES: Record<Route, string> = {
  discover: 'Discover',
  browse: 'Browse all',
  saved: 'Saved',
  deadlines: 'Deadlines',
  funding: 'Funding Radar',
  sources: 'Sources',
  profile: 'Profile',
  resume: 'Résumé Studio',
};

function parse(hash: string): Route {
  const name = hash.replace(/^#\/?/, '').split(/[/?]/)[0];
  return (ROUTES as readonly string[]).includes(name) ? (name as Route) : 'discover';
}

function subscribe(listener: () => void) {
  window.addEventListener('hashchange', listener);
  return () => window.removeEventListener('hashchange', listener);
}

export function useRoute(): Route {
  return useSyncExternalStore(subscribe, () => parse(window.location.hash), () => 'discover');
}

export function href(route: Route) {
  return `#/${route}`;
}

export function navigate(route: Route) {
  if (parse(window.location.hash) !== route || !window.location.hash) window.location.hash = href(route);
}

/** Only an opaque catalogue identifier belongs in navigation. */
export function resumeHref(listingId: string) {
  return `${href('resume')}?${new URLSearchParams({ job: listingId })}`;
}

function selectedJob() {
  if (parse(window.location.hash) !== 'resume') return '';
  return new URLSearchParams(window.location.hash.split('?')[1]).get('job') ?? '';
}

export function useResumeJob() {
  return useSyncExternalStore(subscribe, selectedJob, () => '');
}
