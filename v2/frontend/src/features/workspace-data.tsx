import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { toast } from 'sonner';

import { getJson, mutate, requestFailure, useResource } from '@/lib/api';
import type { Deadlines, Item, LoadState, Profile, Recommendations, Saves } from '@/lib/api';

function withSaved(state: LoadState<Recommendations>, id: string, saved: boolean): LoadState<Recommendations> {
  if (state.status !== 'ready') return state;
  return { ...state, data: { ...state.data, items: state.data.items.map((item) => (item.id === id ? { ...item, saved } : item)) } };
}

function withSaveList(state: LoadState<Saves>, item: Item, saved: boolean, index = 0): LoadState<Saves> {
  if (state.status !== 'ready') return state;
  const rest = state.data.items.filter((entry) => entry.id !== item.id);
  if (!saved) return { ...state, data: { items: rest } };
  const next = [...rest];
  next.splice(Math.min(index, next.length), 0, { ...item, saved: true });
  return { ...state, data: { items: next } };
}

function withDeadlineSaved(state: LoadState<Deadlines>, id: string, saved: boolean): LoadState<Deadlines> {
  if (state.status !== 'ready') return state;
  return { ...state, data: { ...state.data, items: state.data.items.map((item) => (item.id === id ? { ...item, saved } : item)) } };
}

/**
 * Deadlines cover matches and saves, so they change when either does. Refreshes keep the
 * current list on screen (no skeleton flash) and are debounced so quick save toggles fetch once.
 */
function useDeadlines(profile: Profile) {
  const [state, setState] = useState<LoadState<Deadlines>>({ status: 'loading' });
  const [version, setVersion] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    const delay = version === 0 ? 0 : 300;
    const timer = window.setTimeout(() => {
      getJson<Deadlines>('/api/deadlines', controller.signal).then(
        (data) => {
          if (!controller.signal.aborted) setState({ status: 'ready', data });
        },
        (error: unknown) => {
          // A failed background refresh keeps the last good list rather than replacing it.
          if (!controller.signal.aborted) setState((current) => (current.status === 'ready' ? current : { status: 'error', error }));
        },
      );
    }, delay);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [version, profile]);

  const refresh = useCallback(() => setVersion((value) => value + 1), []);
  const retry = useCallback(() => {
    setState({ status: 'loading' });
    setVersion((value) => value + 1);
  }, []);
  return { state, setState, refresh, retry };
}

type ToggleOptions = { announceRemoval?: boolean };

type Workspace = {
  recommendations: LoadState<Recommendations>;
  retryRecommendations: () => void;
  recommendationsStale: boolean;
  saves: LoadState<Saves>;
  retrySaves: () => void;
  pendingIds: ReadonlySet<string>;
  toggleSave: (item: Item, options?: ToggleOptions) => Promise<void>;
  savedCount: number | null;
  deadlines: LoadState<Deadlines>;
  retryDeadlines: () => void;
  /** Upcoming (not expired) deadlines in matches and saves; null until loaded. */
  deadlineCount: number | null;
};

const WorkspaceContext = createContext<Workspace | null>(null);

/**
 * One fetch of recommendations, saves and deadlines shared by Discover, Saved, Deadlines,
 * metrics and the sidebar counts. Deadlines refetch when the profile or the saves change.
 */
export function WorkspaceProvider({ profile, children }: { profile: Profile; children: ReactNode }) {
  const recommendations = useResource<Recommendations>('/api/recommendations');
  const saves = useResource<Saves>('/api/saves');
  const deadlines = useDeadlines(profile);
  const setDeadlines = deadlines.setState;
  const refreshDeadlines = deadlines.refresh;
  const [pendingIds, setPendingIds] = useState<ReadonlySet<string>>(() => new Set());
  const setRecommendations = recommendations.setState;
  const setSaves = saves.setState;
  const reloadRecommendations = recommendations.refreshOnReturn;
  const reloadSaves = saves.refreshOnReturn;
  const refreshRecommendations = recommendations.refresh;
  const previousProfile = useRef(profile);
  useEffect(() => {
    if (previousProfile.current !== profile) {
      previousProfile.current = profile;
      refreshRecommendations();
    }
  }, [profile, refreshRecommendations]);
  useEffect(() => {
    let lastReturn = Date.now();
    const refresh = () => {
      if (document.visibilityState !== 'visible' || pendingIds.size !== 0 || Date.now() - lastReturn < 30_000) return;
      lastReturn = Date.now();
      reloadRecommendations();
      reloadSaves();
      refreshDeadlines();
    };
    document.addEventListener('visibilitychange', refresh);
    return () => document.removeEventListener('visibilitychange', refresh);
  }, [pendingIds, reloadRecommendations, reloadSaves, refreshDeadlines]);

  const setPending = useCallback(
    (id: string, on: boolean) =>
      setPendingIds((current) => {
        const next = new Set(current);
        if (on) next.add(id);
        else next.delete(id);
        return next;
      }),
    [],
  );

  const applySaved = useCallback(
    (item: Item, saved: boolean, index?: number) => {
      setRecommendations((state) => withSaved(state, item.id, saved));
      setSaves((state) => withSaveList(state, item, saved, index));
      setDeadlines((state) => withDeadlineSaved(state, item.id, saved));
    },
    [setRecommendations, setSaves, setDeadlines],
  );

  const toggleSave = useCallback(
    async function toggle(item: Item, options: ToggleOptions = {}): Promise<void> {
      if (pendingIds.has(item.id)) return;
      const saving = !item.saved;
      const previousIndex = saves.state.status === 'ready' ? saves.state.data.items.findIndex((entry) => entry.id === item.id) : -1;
      setPending(item.id, true);
      applySaved(item, saving);
      try {
        await mutate(`/api/saves/${encodeURIComponent(item.id)}`, saving ? 'PUT' : 'DELETE');
        refreshDeadlines();
        if (!saving && options.announceRemoval) {
          toast.success('Removed from saved', {
            description: item.title,
            action: { label: 'Undo', onClick: () => void toggle({ ...item, saved: false }) },
          });
        }
      } catch (error) {
        applySaved(item, !saving, previousIndex < 0 ? 0 : previousIndex);
        toast.error(
          requestFailure(saving ? 'Could not save this listing.' : 'Could not remove this saved listing.', error, 'That listing is no longer available.'),
        );
      } finally {
        setPending(item.id, false);
      }
    },
    [pendingIds, saves.state, setPending, applySaved, refreshDeadlines],
  );

  const value = useMemo<Workspace>(
    () => ({
      recommendations: recommendations.state,
      retryRecommendations: recommendations.retry,
      recommendationsStale: recommendations.stale,
      saves: saves.state,
      retrySaves: saves.retry,
      pendingIds,
      toggleSave,
      savedCount: saves.state.status === 'ready' ? saves.state.data.items.length : null,
      deadlines: deadlines.state,
      retryDeadlines: deadlines.retry,
      deadlineCount: deadlines.state.status === 'ready' ? deadlines.state.data.upcomingCount : null,
    }),
    [recommendations.state, recommendations.retry, recommendations.stale, saves.state, saves.retry, pendingIds, toggleSave, deadlines.state, deadlines.retry],
  );

  return <WorkspaceContext.Provider value={value}>{children}</WorkspaceContext.Provider>;
}

export function useWorkspace() {
  const value = useContext(WorkspaceContext);
  if (!value) throw new Error('useWorkspace must be used inside WorkspaceProvider');
  return value;
}

/** The shell also renders during onboarding, before the workspace data exists. */
export function useOptionalWorkspace() {
  return useContext(WorkspaceContext);
}
