import { lazy, Suspense } from 'react';
import { MoonIcon, RadarIcon, SunIcon } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';
import type { Session } from '@/lib/api';
import { setThemePreference, useResolvedTheme } from '@/lib/theme';

const UserMenu = lazy(() => import('./UserMenu'));

function Logo() {
  return (
    <span className="flex items-center gap-2 font-semibold tracking-tight">
      <span className="flex size-8 items-center justify-center rounded-lg bg-primary text-primary-foreground">
        <RadarIcon className="size-4.5" aria-hidden />
      </span>
      <span className="text-base">InternRadar</span>
    </span>
  );
}

function ThemeToggle() {
  const resolved = useResolvedTheme();
  const next = resolved === 'dark' ? 'light' : 'dark';
  return (
    <Button variant="ghost" size="icon" aria-label={`Switch to ${next} theme`} onClick={() => setThemePreference(next)}>
      {resolved === 'dark' ? <SunIcon /> : <MoonIcon />}
    </Button>
  );
}

type Props = {
  session: Session | null;
  signingOut: boolean;
  onSignOut: () => void;
};

export function AppBar({ session, signingOut, onSignOut }: Props) {
  return (
    <header className="sticky top-0 z-40 border-b bg-background/85 backdrop-blur supports-[backdrop-filter]:bg-background/70">
      <div className="mx-auto flex h-14 w-full max-w-4xl items-center justify-between gap-3 px-4 sm:px-6">
        <Logo />
        {session?.authenticated ? (
          <Suspense fallback={<Skeleton className="size-9 rounded-full" />}>
            <UserMenu session={session} signingOut={signingOut} onSignOut={onSignOut} />
          </Suspense>
        ) : (
          <ThemeToggle />
        )}
      </div>
    </header>
  );
}
