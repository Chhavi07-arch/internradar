import { useState } from 'react';
import { BookmarkIcon, SparklesIcon, UserIcon } from 'lucide-react';
import { toast } from 'sonner';

import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { mutate, requestFailure, useResource } from '@/lib/api';
import type { Item, LoadState, Preferences, Profile, Recommendations, Saves } from '@/lib/api';
import { Feed } from './Feed';
import { ProfilePanel } from './ProfilePanel';
import type { Busy } from './ProfileEditor';
import { SavedList } from './SavedList';

type Tab = 'for-you' | 'saved' | 'profile';

type Props = {
  profile: Profile;
  busy: Busy;
  profileError: string;
  onSaveProfile: (preferences: Preferences) => Promise<boolean>;
  onClearProfileError: () => void;
};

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

export function Workspace({ profile, busy, profileError, onSaveProfile, onClearProfileError }: Props) {
  const [tab, setTab] = useState<Tab>('for-you');
  const [editing, setEditing] = useState(false);
  const recommendations = useResource<Recommendations>('/api/recommendations');
  const saves = useResource<Saves>('/api/saves');
  const [pendingIds, setPendingIds] = useState<ReadonlySet<string>>(() => new Set());

  const setPending = (id: string, on: boolean) =>
    setPendingIds((current) => {
      const next = new Set(current);
      if (on) next.add(id);
      else next.delete(id);
      return next;
    });

  function applySaved(item: Item, saved: boolean, index?: number) {
    recommendations.setState((state) => withSaved(state, item.id, saved));
    saves.setState((state) => withSaveList(state, item, saved, index));
  }

  async function toggleSave(item: Item) {
    if (pendingIds.has(item.id)) return;
    const saving = !item.saved;
    const previousIndex = saves.state.status === 'ready' ? saves.state.data.items.findIndex((entry) => entry.id === item.id) : -1;
    setPending(item.id, true);
    applySaved(item, saving);
    try {
      await mutate(`/api/saves/${encodeURIComponent(item.id)}`, saving ? 'PUT' : 'DELETE');
    } catch (error) {
      applySaved(item, !saving, previousIndex < 0 ? 0 : previousIndex);
      toast.error(requestFailure(saving ? 'Could not save this listing.' : 'Could not remove this saved listing.', error, 'That listing is no longer available.'));
    } finally {
      setPending(item.id, false);
    }
  }

  async function saveProfile(preferences: Preferences) {
    if (await onSaveProfile(preferences)) {
      setEditing(false);
      recommendations.retry();
      toast.success('Profile saved. Recommendations refreshed.');
    }
  }

  const savedCount = saves.state.status === 'ready' ? saves.state.data.items.length : null;

  return (
    <Tabs value={tab} onValueChange={(value) => setTab(value as Tab)} className="gap-6">
      <TabsList className="h-10! w-full sm:w-fit">
        <TabsTrigger value="for-you" className="px-3">
          <SparklesIcon aria-hidden /> For you
        </TabsTrigger>
        <TabsTrigger value="saved" className="px-3">
          <BookmarkIcon aria-hidden /> Saved
          {savedCount !== null && savedCount > 0 && (
            <span className="rounded-full bg-muted px-1.5 text-xs tabular-nums text-muted-foreground">{savedCount}</span>
          )}
        </TabsTrigger>
        <TabsTrigger value="profile" className="px-3">
          <UserIcon aria-hidden /> Profile
        </TabsTrigger>
      </TabsList>
      <TabsContent value="for-you" keepMounted>
        <Feed
          state={recommendations.state}
          onRetry={recommendations.retry}
          pendingIds={pendingIds}
          onToggleSave={toggleSave}
          onEditProfile={() => {
            setTab('profile');
            setEditing(true);
          }}
        />
      </TabsContent>
      <TabsContent value="saved" keepMounted>
        <SavedList state={saves.state} onRetry={saves.retry} pendingIds={pendingIds} onToggleSave={toggleSave} />
      </TabsContent>
      <TabsContent value="profile">
        <ProfilePanel
          profile={profile}
          editing={editing}
          busy={busy}
          error={profileError}
          onEdit={() => setEditing(true)}
          onCancel={() => {
            setEditing(false);
            onClearProfileError();
          }}
          onSave={(preferences) => void saveProfile(preferences)}
        />
      </TabsContent>
    </Tabs>
  );
}
