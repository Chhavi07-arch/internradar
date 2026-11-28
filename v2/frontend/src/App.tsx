import { lazy, Suspense, useState } from 'react';
import { toast } from 'sonner';

import { Toaster } from '@/components/ui/sonner';
import { Skeleton } from '@/components/ui/skeleton';
import { mutate, useResource } from '@/lib/api';
import type { Session } from '@/lib/api';
import { Landing } from '@/features/Landing';

const SignedIn = lazy(() => import('@/features/SignedIn'));

/** Mirrors the shell layout while the signed-in chunk downloads. */
function ShellFallback() {
  return (
    <div className="min-h-dvh lg:grid lg:grid-cols-[240px_minmax(0,1fr)]" role="status" aria-label="Loading InternRadar">
      <div className="hidden h-dvh border-r bg-surface lg:block" />
      <div className="mx-auto grid w-full max-w-[960px] content-start gap-6 px-4 py-8 sm:px-6 lg:px-10">
        <Skeleton className="h-10 w-72" />
        <Skeleton className="h-24 w-full rounded-lg" />
        <Skeleton className="h-64 w-full rounded-lg" />
      </div>
    </div>
  );
}

export function App() {
  const { state, retry, setState } = useResource<Session>('/api/session');
  const [loginError, setLoginError] = useState(() => new URLSearchParams(window.location.search).get('loginError') === '1');
  const [signingOut, setSigningOut] = useState(false);
  const session = state.status === 'ready' ? state.data : null;

  async function signOut() {
    if (!session || signingOut) return;
    setSigningOut(true);
    try {
      const response = await mutate('/logout', 'POST');
      if (response.status !== 204) throw new Error('Unexpected sign-out response');
      setLoginError(false);
      setState({ status: 'ready', data: { authenticated: false, loginAvailable: session.loginAvailable } });
    } catch {
      toast.error('Could not sign out. Please try again.');
    } finally {
      setSigningOut(false);
    }
  }

  return (
    <>
      {session?.authenticated ? (
        <Suspense fallback={<ShellFallback />}>
          <SignedIn session={session} signingOut={signingOut} onSignOut={() => void signOut()} />
        </Suspense>
      ) : (
        <Landing state={state} loginError={loginError} onRetry={retry} />
      )}
      <Toaster position="bottom-right" richColors={false} />
    </>
  );
}
