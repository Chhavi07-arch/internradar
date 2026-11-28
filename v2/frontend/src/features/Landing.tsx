import { useEffect } from 'react';
import { MoonIcon, ShieldCheckIcon, SunIcon } from 'lucide-react';

import { BrandMark } from '@/components/BrandMark';
import { Button, buttonVariants } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';
import type { LoadState, Session } from '@/lib/api';
import { setThemePreference, useResolvedTheme } from '@/lib/theme';
import { cn } from '@/lib/utils';

function GoogleMark() {
  return (
    <svg viewBox="0 0 24 24" aria-hidden className="size-4">
      <path fill="#4285F4" d="M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92a5.06 5.06 0 0 1-2.2 3.32v2.77h3.57c2.08-1.92 3.27-4.74 3.27-8.1z" />
      <path fill="#34A853" d="M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84A11 11 0 0 0 12 23z" />
      <path fill="#FBBC05" d="M5.84 14.1A6.6 6.6 0 0 1 5.5 12c0-.73.13-1.44.34-2.1V7.07H2.18A11 11 0 0 0 1 12c0 1.78.43 3.45 1.18 4.93l3.66-2.84z" />
      <path fill="#EA4335" d="M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15A10.96 10.96 0 0 0 12 1 11 11 0 0 0 2.18 7.07l3.66 2.84C6.71 7.31 9.14 5.38 12 5.38z" />
    </svg>
  );
}

function ThemeToggle() {
  const resolved = useResolvedTheme();
  const next = resolved === 'dark' ? 'light' : 'dark';
  return (
    <Button variant="ghost" size="icon" aria-label={`Switch to ${next} theme`} onClick={() => setThemePreference(next)}>
      {resolved === 'dark' ? <SunIcon aria-hidden /> : <MoonIcon aria-hidden />}
    </Button>
  );
}

/** Decorative radar: concentric cobalt hairlines and a sweep. Carries no data. */
function RadarMotif() {
  const rings = [44, 88, 132, 176, 220];
  return (
    <div className="feature-gradient relative aspect-square w-full overflow-hidden rounded-xl border" aria-hidden>
      <svg viewBox="0 0 480 480" className="absolute inset-0 size-full text-cobalt-hi" fill="none">
        <defs>
          <linearGradient id="sweep" x1="240" y1="240" x2="420" y2="90" gradientUnits="userSpaceOnUse">
            <stop offset="0" stopColor="currentColor" stopOpacity="0.35" />
            <stop offset="1" stopColor="currentColor" stopOpacity="0" />
          </linearGradient>
        </defs>
        {rings.map((r) => (
          <circle key={r} cx="240" cy="240" r={r} stroke="currentColor" strokeOpacity={0.55 - r / 600} strokeWidth="1" />
        ))}
        <path d="M240 20V460M20 240H460" stroke="currentColor" strokeOpacity="0.25" strokeWidth="1" />
        <path d="M84 84L396 396M396 84L84 396" stroke="currentColor" strokeOpacity="0.1" strokeWidth="1" strokeDasharray="2 6" />
        <path d="M240 240 L410 128 A204 204 0 0 0 360 76 Z" fill="url(#sweep)" />
        <path d="M240 240 L410 128" stroke="currentColor" strokeOpacity="0.8" strokeWidth="1.25" />
        <circle cx="240" cy="240" r="3.5" fill="currentColor" />
      </svg>
      <div className="absolute inset-x-0 bottom-0 flex items-center justify-between border-t px-5 py-3 text-[10px] font-medium tracking-[0.14em] text-muted-foreground uppercase">
        <span>Roles</span>
        <span>Locations</span>
        <span>Reasons</span>
      </div>
    </div>
  );
}

const STEPS = [
  { title: 'Tell it what you want', text: 'Add the roles you’re aiming for and the places you’d work, including remote.' },
  { title: 'See listings ranked', text: 'Openings from current sources are filtered to your locations and ranked against your roles, each with its reasons.' },
  { title: 'Keep a shortlist', text: 'Save postings for later and see when one closes.' },
];

type Props = { state: LoadState<Session>; loginError: boolean; onRetry: () => void };

export function Landing({ state, loginError, onRetry }: Props) {
  const session = state.status === 'ready' ? state.data : null;
  useEffect(() => {
    document.title = 'InternRadar';
  }, []);
  return (
    <div className="flex min-h-dvh flex-col">
      <header className="mx-auto flex h-16 w-full max-w-6xl items-center justify-between px-4 sm:px-6">
        <BrandMark />
        <ThemeToggle />
      </header>

      <main className="mx-auto w-full max-w-6xl flex-1 px-4 sm:px-6">
        <section aria-labelledby="hero-heading" className="grid items-center gap-12 py-10 sm:py-16 lg:grid-cols-[minmax(0,1.1fr)_minmax(0,0.9fr)] lg:gap-16 lg:py-20">
          <div className="grid gap-8">
            <div className="grid gap-5">
              <p className="eyebrow flex items-center gap-2">
                <span className="h-px w-6 bg-cobalt-hi" aria-hidden />
                Internship discovery for students
              </p>
              <h1 id="hero-heading" className="font-display text-[44px] leading-[1.02] text-balance text-foreground sm:text-6xl lg:text-[68px]">
                Every internship worth your attention, <em className="text-cobalt-text">in one place.</em>
              </h1>
              <p className="max-w-lg text-base text-pretty text-muted-foreground sm:text-[17px]">
                InternRadar gathers openings from job boards, filters them to where you want to work and ranks them against the roles
                you’re after, so you spend less time searching.
              </p>
            </div>

            <div className="grid max-w-sm gap-3">
              {loginError && (
                <div role="alert" className="rounded-md border border-destructive/40 bg-destructive/[0.08] px-3 py-2 text-sm text-destructive">
                  Google sign-in didn’t complete. Please try again.
                </div>
              )}
              {state.status === 'loading' && (
                <div role="status" aria-label="Checking your sign-in status">
                  <Skeleton className="h-11 w-full rounded-md" />
                </div>
              )}
              {state.status === 'error' && (
                <div role="alert" className="grid gap-2 rounded-md border border-destructive/40 bg-destructive/[0.08] px-3 py-3 text-sm text-destructive">
                  <p>Could not check your sign-in status.</p>
                  <div>
                    <Button variant="outline" size="sm" onClick={onRetry}>Try again</Button>
                  </div>
                </div>
              )}
              {session &&
                (session.loginAvailable ? (
                  <a href="/oauth2/authorization/google" className={cn(buttonVariants({ size: 'lg' }), 'h-11 gap-3 px-4 text-[15px]')} data-testid="google-signin">
                    <span className="flex size-6 items-center justify-center rounded-full bg-white">
                      <GoogleMark />
                    </span>
                    Continue with Google
                  </a>
                ) : (
                  <div className="grid gap-2">
                    <Button size="lg" className="h-11 text-[15px]" disabled aria-describedby="signin-unavailable">
                      Continue with Google
                    </Button>
                    <p id="signin-unavailable" className="text-sm text-muted-foreground">
                      Google sign-in is currently unavailable on this server. Please check back later.
                    </p>
                  </div>
                ))}
              <p className="flex items-start gap-1.5 text-xs text-muted-foreground">
                <ShieldCheckIcon className="mt-px size-3.5 shrink-0" aria-hidden />
                <span>Sign-in only uses your name and email address. InternRadar never reads your Gmail.</span>
              </p>
            </div>
          </div>

          <div className="mx-auto w-full max-w-md lg:max-w-none">
            <RadarMotif />
          </div>
        </section>

        <section aria-labelledby="how-heading" className="border-t py-12 sm:py-16">
          <h2 id="how-heading" className="eyebrow mb-8">How it works</h2>
          <ol className="grid gap-8 sm:grid-cols-3 sm:gap-0 sm:divide-x">
            {STEPS.map((step, index) => (
              <li key={step.title} className="grid content-start gap-2 sm:px-6 sm:first:pl-0 sm:last:pr-0">
                <span className="text-xs text-cobalt-text tabular-nums">0{index + 1}</span>
                <p className="font-display text-2xl text-foreground">{step.title}</p>
                <p className="text-sm text-pretty text-muted-foreground">{step.text}</p>
              </li>
            ))}
          </ol>
        </section>
      </main>

      <footer className="mx-auto w-full max-w-6xl border-t px-4 py-6 text-xs text-muted-foreground sm:px-6">
        InternRadar · Every listing links to its original posting.
      </footer>
    </div>
  );
}
