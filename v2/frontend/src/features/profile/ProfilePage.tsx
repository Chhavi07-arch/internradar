import { useState } from 'react';
import { ShieldCheckIcon } from 'lucide-react';
import { toast } from 'sonner';

import { PageHeader } from '@/components/PageHeader';
import type { Preferences, Profile, Session } from '@/lib/api';
import { ProfileEditor } from '../ProfileEditor';
import type { Busy } from '../ProfileEditor';
import { useWorkspace } from '../workspace-data';
import { InitialsAvatar } from '../shell/AccountMenu';
import { completeness } from '../insights/ProfileSummary';

type Props = {
  session: Session;
  profile: Profile;
  busy: Busy;
  error: string;
  onSave: (preferences: Preferences) => Promise<boolean>;
  onClearError: () => void;
};

function Section({ id, title, description, children }: { id: string; title: string; description: React.ReactNode; children: React.ReactNode }) {
  return (
    <section aria-labelledby={id} className="grid gap-6 border-b py-8 last:border-b-0 lg:grid-cols-[240px_minmax(0,1fr)] lg:gap-10">
      <div className="grid content-start gap-1.5">
        <h2 id={id} className="font-display text-[26px] leading-tight text-foreground">{title}</h2>
        <div className="text-sm text-pretty text-muted-foreground">{description}</div>
      </div>
      <div className="min-w-0">{children}</div>
    </section>
  );
}

function ReadOnly({ label, value }: { label: string; value: string }) {
  return (
    <div className="grid gap-1 px-4 py-3 sm:grid-cols-[120px_minmax(0,1fr)] sm:gap-4">
      <dt className="text-sm text-muted-foreground">{label}</dt>
      <dd className="text-sm break-words text-foreground">{value}</dd>
    </div>
  );
}

export function ProfilePage({ session, profile, busy, error, onSave, onClearError }: Props) {
  const { retryRecommendations } = useWorkspace();
  const [saved, setSaved] = useState(false);
  const { done, total } = completeness(profile);

  async function save(preferences: Preferences) {
    setSaved(false);
    if (await onSave(preferences)) {
      setSaved(true);
      retryRecommendations();
      toast.success('Profile saved. Recommendations refreshed.');
    }
  }

  return (
    <div className="mx-auto grid w-full max-w-[960px] content-start px-4 py-6 sm:px-6 lg:px-10 lg:py-8">
      <PageHeader
        eyebrow="Account"
        title="Profile"
        description={
          profile.status === 'skipped'
            ? 'Profile setup was skipped. Add your preferences to rank Discover for you.'
            : 'Your preferences decide what Discover shows and how it’s ranked.'
        }
        aside={<p className="text-sm text-muted-foreground tabular-nums">{done} of {total} details set</p>}
      />

      <Section
        id="account-heading"
        title="Account"
        description="From your Google sign-in. Change these in your Google account."
      >
        <div className="grid gap-3">
          <div className="flex items-center gap-3">
            <InitialsAvatar session={session} className="size-11 text-sm" />
            <p className="text-sm font-medium text-foreground">{session.name || 'Student'}</p>
          </div>
          <dl className="divide-y rounded-lg border bg-card">
            <ReadOnly label="Name" value={session.name || 'Not provided'} />
            <ReadOnly label="Email" value={session.email || 'Not provided'} />
          </dl>
          <p className="flex items-start gap-1.5 text-xs text-muted-foreground">
            <ShieldCheckIcon className="mt-px size-3.5 shrink-0" aria-hidden />
            Sign-in uses only your name and email address. InternRadar has no access to your Gmail.
          </p>
        </div>
      </Section>

      <Section
        id="preferences-heading"
        title="Preferences"
        description={
          <>
            Target roles rank your feed. Preferred locations filter it to those places, plus remote listings when you include them.
            Saving refreshes your recommendations.
          </>
        }
      >
        <div className="rounded-lg border bg-card p-4 sm:p-6">
          <ProfileEditor
            profile={profile}
            busy={busy}
            error={error}
            saved={saved}
            onDirty={() => {
              setSaved(false);
              if (error) onClearError();
            }}
            onSave={(preferences) => void save(preferences)}
          />
        </div>
      </Section>
    </div>
  );
}
