import { BookmarkIcon, ShieldCheckIcon, SparklesIcon, TargetIcon } from 'lucide-react';

import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button, buttonVariants } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';
import type { LoadState, Session } from '@/lib/api';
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

const FEATURES = [
  { icon: TargetIcon, title: 'Matched to you', text: 'Tell us the roles and places you want; listings are ranked against them.' },
  { icon: SparklesIcon, title: 'Clear reasons', text: 'Every recommendation says why it showed up.' },
  { icon: BookmarkIcon, title: 'Save for later', text: 'Keep a shortlist and see when a posting closes.' },
];

type Props = {
  state: LoadState<Session>;
  loginError: boolean;
  onRetry: () => void;
};

export function Landing({ state, loginError, onRetry }: Props) {
  const session = state.status === 'ready' ? state.data : null;
  return (
    <section aria-labelledby="hero-heading" className="mx-auto grid max-w-2xl gap-8 py-10 text-center sm:py-16">
      <div className="grid gap-4">
        <p className="mx-auto w-fit rounded-full border bg-card px-3 py-1 text-xs font-medium text-muted-foreground">Internship discovery for students</p>
        <h1 id="hero-heading" className="text-4xl leading-[1.1] font-semibold tracking-tight text-balance sm:text-5xl">
          Find internships that fit where you’re headed
        </h1>
        <p className="mx-auto max-w-lg text-base text-pretty text-muted-foreground sm:text-lg">
          InternRadar gathers internship openings and ranks them against your goals, so you spend less time searching.
        </p>
      </div>

      <div className="mx-auto grid w-full max-w-sm gap-3">
        {loginError && (
          <Alert variant="destructive" className="text-left">
            <AlertDescription>Google sign-in didn’t complete. Please try again.</AlertDescription>
          </Alert>
        )}
        {state.status === 'loading' && (
          <div role="status" aria-label="Checking your sign-in status">
            <Skeleton className="h-11 w-full rounded-lg" />
          </div>
        )}
        {state.status === 'error' && (
          <Alert variant="destructive" className="text-left">
            <AlertDescription className="grid gap-2">
              <p>Could not check your sign-in status.</p>
              <div>
                <Button variant="outline" size="sm" onClick={onRetry}>Try again</Button>
              </div>
            </AlertDescription>
          </Alert>
        )}
        {session && (session.loginAvailable ? (
          <a href="/oauth2/authorization/google" className={cn(buttonVariants({ size: 'lg' }), 'h-11 gap-2.5 text-base')}>
            <span className="flex size-6 items-center justify-center rounded-full bg-white"><GoogleMark /></span>
            Continue with Google
          </a>
        ) : (
          <div className="grid gap-2">
            <Button size="lg" className="h-11 text-base" disabled aria-describedby="signin-unavailable">
              Continue with Google
            </Button>
            <p id="signin-unavailable" className="text-sm text-muted-foreground">
              Google sign-in is currently unavailable on this server. Please check back later.
            </p>
          </div>
        ))}
        <p className="flex items-start justify-center gap-1.5 text-xs text-muted-foreground">
          <ShieldCheckIcon className="mt-px size-3.5 shrink-0" aria-hidden />
          <span>Sign-in only uses your name and email address. InternRadar never reads your Gmail.</span>
        </p>
      </div>

      <ul className="grid gap-3 pt-4 text-left sm:grid-cols-3">
        {FEATURES.map(({ icon: Icon, title, text }) => (
          <li key={title} className="grid gap-1.5 rounded-xl border bg-card p-4">
            <Icon className="size-4 text-brand" aria-hidden />
            <p className="text-sm font-medium">{title}</p>
            <p className="text-sm text-muted-foreground">{text}</p>
          </li>
        ))}
      </ul>
    </section>
  );
}
