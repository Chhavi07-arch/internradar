import { lazy, Suspense, useEffect, useLayoutEffect, useRef, useState } from 'react';

import { ErrorState, LoadingSkeleton } from '@/components/states';
import { Skeleton } from '@/components/ui/skeleton';
import { mutate, profileFailure, requestFailure, useResource } from '@/lib/api';
import type { Preferences, Profile, Session } from '@/lib/api';
import { navigate, resumeHref, ROUTE_TITLES, useRoute } from '@/lib/router';
import { DiscoverPage } from './discover/DiscoverPage';
import { Onboarding } from './Onboarding';
import { ProfilePage } from './profile/ProfilePage';
import type { Busy } from './ProfileEditor';
import { SavedPage } from './saved/SavedPage';
import { AppShell } from './shell/AppShell';
import { useOptionalWorkspace, WorkspaceProvider } from './workspace-data';

// Intelligence and deadline pages load on first visit to keep the signed-in chunk small.
const DeadlinesPage = lazy(() => import('./deadlines/DeadlinesPage'));
const FundingPage = lazy(() => import('./funding/FundingPage'));
const StudioPage = lazy(() => import('./resume/StudioPage'));
const SourcesPage = lazy(() => import('./sources/SourcesPage'));

function PageLoading() {
  return (
    <div className="mx-auto grid w-full max-w-[960px] content-start gap-6 px-4 py-6 sm:px-6 lg:px-10 lg:py-8">
      <Skeleton className="h-10 w-72" />
      <LoadingSkeleton label="Loading page" rows={3} />
    </div>
  );
}

type Props = { session: Session; signingOut: boolean; onSignOut: () => void };

function ProfileLoading() {
  return (
    <div className="mx-auto grid w-full max-w-[960px] gap-6 px-4 py-8 sm:px-6 lg:px-10" role="status" aria-label="Loading your profile">
      <Skeleton className="h-10 w-72" />
      <Skeleton className="h-4 w-96 max-w-full" />
      <Skeleton className="h-28 w-full rounded-lg" />
      <Skeleton className="h-64 w-full rounded-lg" />
    </div>
  );
}

/** Shell whose Saved count reads the shared workspace data once it exists. */
function Shell({ children, showNav, ...props }: Props & { showNav: boolean; children: React.ReactNode }) {
  const workspace = useOptionalWorkspace();
  return (
    <AppShell {...props} showNav={showNav} savedCount={workspace?.savedCount ?? null} deadlineCount={workspace?.deadlineCount ?? null}>
      {children}
    </AppShell>
  );
}

export default function SignedIn(props: Props) {
  const { session } = props;
  const route = useRoute();
  const { state, retry, setState } = useResource<Profile>('/api/profile');
  const [busy, setBusy] = useState<Busy>(null);
  const [profileError, setProfileError] = useState('');

  const positions = useRef<Partial<Record<typeof route, { top: number; focus?: HTMLElement }>>>({});
  useLayoutEffect(() => {
    const remember = (event: Event) => {
      const target = event.target;
      if (target instanceof HTMLElement && target.closest('a[href^="#/resume?"]')) {
        positions.current[route] = { top: window.scrollY, focus: target.closest('a') ?? undefined };
      }
    };
    document.addEventListener('click', remember, true);
    const previous = positions.current[route];
    if (previous) {
      previous.focus?.focus({ preventScroll: true });
      window.scrollTo({ top: previous.top, behavior: 'instant' });
    } else window.scrollTo({ top: 0, behavior: 'instant' });
    return () => document.removeEventListener('click', remember, true);
  }, [route]);

  useEffect(() => {
    document.title = `${ROUTE_TITLES[route]} · InternRadar`;
  }, [route]);

  async function updateProfile(preferences?: Preferences) {
    setBusy(preferences ? 'save' : 'skip');
    setProfileError('');
    try {
      const response = preferences ? await mutate('/api/profile', 'PUT', preferences) : await mutate('/api/profile/skip', 'POST');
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

  async function finishOnboarding(preferences?: Preferences) {
    if (await updateProfile(preferences)) navigate('discover');
  }

  if (state.status !== 'ready') {
    return (
      <Shell {...props} showNav={false}>
        {state.status === 'loading' ? (
          <ProfileLoading />
        ) : (
          <div className="mx-auto max-w-[960px] px-4 py-8 sm:px-6 lg:px-10">
            <ErrorState message={requestFailure('Could not load your profile.', state.error)} onRetry={retry} />
          </div>
        )}
      </Shell>
    );
  }

  const profile = state.data;
  if (profile.status === 'pending') {
    return (
      <Shell {...props} showNav={false}>
        <Onboarding
          session={session}
          profile={profile}
          busy={busy}
          error={profileError}
          onSave={(preferences) => void finishOnboarding(preferences)}
          onSkip={() => void finishOnboarding()}
        />
      </Shell>
    );
  }

  return (
    <WorkspaceProvider profile={profile}>
      <Shell {...props} showNav>
        <div hidden={route !== 'discover'}><DiscoverPage session={session} profile={profile} /></div>
        <div hidden={route !== 'browse'}>{(route === 'browse' || positions.current.browse) && <SavedPage browse />}</div>
        <div hidden={route !== 'saved'}>{(route === 'saved' || positions.current.saved) && <SavedPage />}</div>
        {route === 'resume' ? (
          <Suspense fallback={<PageLoading />}><StudioPage /></Suspense>
        ) : route === 'deadlines' || route === 'funding' || route === 'sources' ? (
          <Suspense fallback={<PageLoading />}>
            {route === 'deadlines' ? <DeadlinesPage /> : route === 'funding' ? <FundingPage /> : <SourcesPage />}
          </Suspense>
        ) : route === 'profile' ? (
          <>
          {new URLSearchParams(window.location.hash.split('?')[1]).get('returnJob') && <a className="mx-4 mt-4 inline-block text-cobalt-text underline" href={resumeHref(new URLSearchParams(window.location.hash.split('?')[1]).get('returnJob')!)}>Return to the selected job in Studio</a>}
          <ProfilePage
            session={session}
            profile={profile}
            busy={busy}
            error={profileError}
            onSave={updateProfile}
            onClearError={() => setProfileError('')}
          />
          </>
        ) : null}
      </Shell>
    </WorkspaceProvider>
  );
}
