import type { Preferences, Profile, Session } from '@/lib/api';
import { firstName } from '@/lib/format';
import { ProfileEditor } from './ProfileEditor';
import type { Busy } from './ProfileEditor';

type Props = {
  session: Session;
  profile: Profile;
  busy: Busy;
  error: string;
  onSave: (preferences: Preferences) => void;
  onSkip: () => void;
};

export function Onboarding({ session, profile, busy, error, onSave, onSkip }: Props) {
  const name = firstName(session);
  return (
    <div className="mx-auto grid w-full max-w-[720px] content-start gap-8 px-4 py-10 sm:px-6 lg:py-16" data-testid="onboarding">
      <header className="grid gap-3">
        <p className="eyebrow flex items-center gap-2">
          <span className="h-px w-6 bg-cobalt-hi" aria-hidden />
          Set up your profile
        </p>
        <h1 className="font-display text-[40px] leading-[1.05] text-balance text-foreground sm:text-5xl">
          {name ? `Welcome, ${name}.` : 'Welcome.'} What are you looking for?
        </h1>
        <p className="max-w-xl text-[15px] text-pretty text-muted-foreground">
          Tell InternRadar the roles you want and where you’d like to work. Listings are ranked against your roles and filtered to
          your locations. Only target roles are required, and you can change everything later.
        </p>
      </header>
      <div className="rounded-lg border bg-card p-4 sm:p-6">
        <ProfileEditor profile={profile} busy={busy} error={error} onSave={onSave} onSkip={onSkip} />
      </div>
    </div>
  );
}
