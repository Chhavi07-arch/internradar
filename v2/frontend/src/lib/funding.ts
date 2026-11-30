import { useCallback, useEffect, useSyncExternalStore } from 'react';

import { getJson } from './api';
import type { Funding, FundingEvent, HiringStatus, LoadState } from './api';

/**
 * Funding events are fetched once per visit and shared by the Discover rail widget and the
 * Funding Radar page, so opening one after the other doesn't fetch twice. Retry refetches.
 */
let state: LoadState<Funding> | null = null;
let inFlight = false;
const listeners = new Set<() => void>();

function set(next: LoadState<Funding>) {
  state = next;
  listeners.forEach((listener) => listener());
}

function load() {
  if (inFlight) return;
  inFlight = true;
  set({ status: 'loading' });
  getJson<Funding>('/api/funding').then(
    (data) => set({ status: 'ready', data: { events: data.events ?? [] } }),
    (error: unknown) => set({ status: 'error', error }),
  ).finally(() => {
    inFlight = false;
  });
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

const LOADING: LoadState<Funding> = { status: 'loading' };

export function useFunding() {
  const current = useSyncExternalStore(subscribe, () => state ?? LOADING, () => LOADING);
  useEffect(() => {
    if (state === null) load();
  }, []);
  const retry = useCallback(() => load(), []);
  return { state: current, retry };
}

export const HIRING_LABELS: Record<HiringStatus, string> = {
  internships: 'Internships verified',
  open_roles: 'Open roles verified',
  board_verified: 'Careers board verified',
  funded: 'Not verified',
  check_failed: 'Check incomplete',
  no_board_found: 'No board found',
};

/** Short tier label for compact places like the Discover rail. */
export function hiringSummary(hiring: FundingEvent['hiring']) {
  if (hiring.status === 'internships') return `${hiring.internships} ${hiring.internships === 1 ? 'internship' : 'internships'} verified`;
  if (hiring.status === 'open_roles') return `${hiring.openRoles} open ${hiring.openRoles === 1 ? 'role' : 'roles'} verified`;
  if (hiring.status === 'board_verified') return 'Careers board verified';
  return HIRING_LABELS[hiring.status];
}

export function newestFirst(events: FundingEvent[]) {
  return [...events].sort((a, b) => (Date.parse(b.publishedAt) || 0) - (Date.parse(a.publishedAt) || 0));
}
