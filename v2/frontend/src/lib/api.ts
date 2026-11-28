import { useCallback, useEffect, useState } from 'react';

export type Session = {
  authenticated: boolean;
  loginAvailable: boolean;
  name?: string | null;
  email?: string | null;
};

export type Preferences = {
  roles: string[];
  locations: string[];
  remote: boolean;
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
};

export type Recommendations = { personalized: boolean; catalogueSize: number; items: Item[] };
export type Saves = { items: Item[] };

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
  if (error.status === 400) return `${action} Check your roles, locations, and graduation year.`;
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
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    getJson<T>(path, controller.signal).then(
      (data) => {
        if (!controller.signal.aborted) setState({ status: 'ready', data });
      },
      (error: unknown) => {
        if (!controller.signal.aborted) setState({ status: 'error', error });
      },
    );
    return () => controller.abort();
  }, [path, attempt]);

  const retry = useCallback(() => {
    setState({ status: 'loading' });
    setAttempt((value) => value + 1);
  }, []);
  return { state, retry, setState };
}
