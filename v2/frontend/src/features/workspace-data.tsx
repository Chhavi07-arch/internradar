import { createContext, useCallback, useContext, useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import { toast } from 'sonner';

import { mutate, requestFailure, useResource } from '@/lib/api';
import type { Item, LoadState, Recommendations, Saves } from '@/lib/api';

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

type ToggleOptions = { announceRemoval?: boolean };

type Workspace = {
  recommendations: LoadState<Recommendations>;
  retryRecommendations: () => void;
  saves: LoadState<Saves>;
  retrySaves: () => void;
  pendingIds: ReadonlySet<string>;
  toggleSave: (item: Item, options?: ToggleOptions) => Promise<void>;
  savedCount: number | null;
};

const WorkspaceContext = createContext<Workspace | null>(null);

/** One fetch of recommendations and saves shared by Discover, Saved, metrics and the sidebar count. */
export function WorkspaceProvider({ children }: { children: ReactNode }) {
  const recommendations = useResource<Recommendations>('/api/recommendations');
  const saves = useResource<Saves>('/api/saves');
  const [pendingIds, setPendingIds] = useState<ReadonlySet<string>>(() => new Set());
  const setRecommendations = recommendations.setState;
  const setSaves = saves.setState;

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
    },
    [setRecommendations, setSaves],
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
    [pendingIds, saves.state, setPending, applySaved],
  );

  const value = useMemo<Workspace>(
    () => ({
      recommendations: recommendations.state,
      retryRecommendations: recommendations.retry,
      saves: saves.state,
      retrySaves: saves.retry,
      pendingIds,
      toggleSave,
      savedCount: saves.state.status === 'ready' ? saves.state.data.items.length : null,
    }),
    [recommendations.state, recommendations.retry, saves.state, saves.retry, pendingIds, toggleSave],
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
