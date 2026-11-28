import { ArrowRightIcon } from 'lucide-react';

import type { Profile, Session } from '@/lib/api';
import { href } from '@/lib/router';
import { cn } from '@/lib/utils';
import { InitialsAvatar } from '../shell/AccountMenu';

export function completeness(profile: Profile) {
  const checks = [profile.roles.length > 0, profile.locations.length > 0, profile.graduationYear != null];
  return { done: checks.filter(Boolean).length, total: checks.length };
}

export function ProfileSummary({ session, profile }: { session: Session; profile: Profile }) {
  const { done, total } = completeness(profile);
  return (
    <div className="grid gap-4">
      <div className="flex items-center gap-3">
        <InitialsAvatar session={session} className="size-10 text-sm" />
        <div className="grid min-w-0 leading-tight">
          <p className="truncate text-sm font-medium text-foreground">{session.name || 'Student'}</p>
          {session.email && <p className="truncate text-xs text-muted-foreground">{session.email}</p>}
          {profile.graduationYear != null && <p className="mt-1 text-xs text-muted-foreground tabular-nums">Class of {profile.graduationYear}</p>}
        </div>
      </div>
      <div className="grid gap-2">
        <div className="flex items-baseline justify-between text-xs">
          <span className="text-muted-foreground">Profile details</span>
          <span className="font-medium text-foreground tabular-nums">
            {done} of {total} details
          </span>
        </div>
        <div
          role="meter"
          aria-label="Profile completeness"
          aria-valuemin={0}
          aria-valuemax={total}
          aria-valuenow={done}
          aria-valuetext={`${done} of ${total} details set`}
          className="grid grid-cols-3 gap-1"
        >
          {Array.from({ length: total }, (_, index) => (
            <span key={index} className={cn('h-1 rounded-full', index < done ? 'bg-cobalt-hi' : 'bg-foreground/10')} />
          ))}
        </div>
        <p className="text-xs text-muted-foreground">Target roles, preferred locations and graduation year.</p>
      </div>
      <a
        href={href('profile')}
        className="inline-flex w-fit items-center gap-1.5 rounded text-sm font-medium text-cobalt-text underline-offset-4 hover:underline"
      >
        Edit profile <ArrowRightIcon className="size-3.5" aria-hidden />
      </a>
    </div>
  );
}
