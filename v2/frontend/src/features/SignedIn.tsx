import { useState } from 'react';

import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';
import { mutate, profileFailure, requestFailure, useResource } from '@/lib/api';
import type { Preferences, Profile, Session } from '@/lib/api';
import { LoadError } from './Feed';
import { ProfileEditor } from './ProfileEditor';
import type { Busy } from './ProfileEditor';
import { Workspace } from './Workspace';

function greeting(session: Session) {
  const first = session.name?.trim().split(/\s+/)[0];
  return first ? `Welcome, ${first}` : 'Welcome';
}

export default function SignedIn({ session }: { session: Session }) {
  const { state, retry, setState } = useResource<Profile>('/api/profile');
  const [busy, setBusy] = useState<Busy>(null);
  const [profileError, setProfileError] = useState('');

  async function updateProfile(preferences?: Preferences) {
    setBusy(preferences ? 'save' : 'skip');
    setProfileError('');
    try {
      const response = preferences
        ? await mutate('/api/profile', 'PUT', preferences)
        : await mutate('/api/profile/skip', 'POST');
      const data: Profile = await response.json();
      setState({ status: 'ready', data });
      return true;
    } catch (error) {
      setProfileError(profileFailure(error, preferences !== undefined));
      return false;
    } finally {
      setBusy(null);
    }
  }

  if (state.status === 'loading') {
    return (
      <div className="grid gap-4" role="status" aria-label="Loading your profile">
        <Skeleton className="h-8 w-48" />
        <Skeleton className="h-10 w-full max-w-sm" />
        <Skeleton className="h-48 w-full rounded-xl" />
      </div>
    );
  }
  if (state.status === 'error') {
    return <LoadError message={requestFailure('Could not load your profile.', state.error)} onRetry={retry} />;
  }

  const profile = state.data;
  if (profile.status === 'pending') {
    return (
      <div className="mx-auto grid max-w-2xl gap-6 py-2 sm:py-6">
        <div className="grid gap-1">
          <p className="text-sm font-medium text-brand">Set up your profile</p>
          <h1 className="text-2xl font-semibold tracking-tight sm:text-3xl">{greeting(session)}</h1>
          <p className="text-muted-foreground">A few details help InternRadar rank listings for you. You can change them any time.</p>
        </div>
        <Card className="p-4 sm:p-6">
          <CardHeader className="px-0">
            <CardTitle className="text-lg">What are you looking for?</CardTitle>
            <CardDescription>Only target roles are required.</CardDescription>
          </CardHeader>
          <CardContent className="px-0">
            <ProfileEditor
              profile={profile}
              busy={busy}
              error={profileError}
              onSave={(preferences) => void updateProfile(preferences)}
              onSkip={() => void updateProfile()}
            />
          </CardContent>
        </Card>
      </div>
    );
  }

  return (
    <div className="grid gap-6">
      <div className="grid gap-1">
        <h1 className="text-2xl font-semibold tracking-tight">{greeting(session)}</h1>
        <p className="text-sm text-muted-foreground">Internships ranked against your profile.</p>
      </div>
      <Workspace
        profile={profile}
        busy={busy}
        profileError={profileError}
        onSaveProfile={updateProfile}
        onClearProfileError={() => setProfileError('')}
      />
    </div>
  );
}
