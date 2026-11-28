import { lazy, Suspense, useState } from 'react';
import { toast } from 'sonner';

import { Toaster } from '@/components/ui/sonner';
import { mutate, useResource } from '@/lib/api';
import type { Session } from '@/lib/api';
import { AppBar } from '@/features/AppBar';
import { Landing } from '@/features/Landing';
import { Skeleton } from '@/components/ui/skeleton';

const SignedIn = lazy(() => import('@/features/SignedIn'));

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
      <div className="flex min-h-dvh flex-col">
        <AppBar session={session} signingOut={signingOut} onSignOut={() => void signOut()} />
        <main className="mx-auto w-full max-w-4xl flex-1 px-4 py-6 sm:px-6 sm:py-10">
          {session?.authenticated ? (
            <Suspense fallback={<Skeleton className="h-48 w-full rounded-xl" />}>
              <SignedIn session={session} />
            </Suspense>
          ) : (
            <Landing state={state} loginError={loginError} onRetry={retry} />
          )}
        </main>
      </div>
      <Toaster position="bottom-center" richColors={false} />
    </>
  );
}
