import type { ComponentType } from 'react';
import { BookmarkIcon, CompassIcon, UserRoundIcon } from 'lucide-react';

import { BrandMark } from '@/components/BrandMark';
import type { Session } from '@/lib/api';
import { href, useRoute } from '@/lib/router';
import type { Route } from '@/lib/router';
import { cn } from '@/lib/utils';
import { AccountMenu } from './AccountMenu';

type NavItem = { route: Route; label: string; icon: ComponentType<{ className?: string }>; count?: number | null };

export type NavProps = {
  session: Session;
  savedCount: number | null;
  showNav: boolean;
  signingOut: boolean;
  onSignOut: () => void;
  onNavigate?: () => void;
};

function NavLink({ item, active, onNavigate }: { item: NavItem; active: boolean; onNavigate?: () => void }) {
  const Icon = item.icon;
  return (
    <a
      href={href(item.route)}
      aria-current={active ? 'page' : undefined}
      onClick={onNavigate}
      className={cn(
        'group relative flex h-9 items-center gap-3 rounded-md px-2.5 text-sm transition-colors duration-150',
        active ? 'bg-cobalt text-white' : 'text-muted-foreground hover:bg-secondary hover:text-foreground',
      )}
    >
      <Icon className={cn('size-4 shrink-0', active ? 'text-white' : 'text-subtle group-hover:text-foreground')} />
      <span className="flex-1">{item.label}</span>
      {item.count != null && (
        <span
          className={cn(
            'min-w-6 rounded px-1.5 text-center text-xs tabular-nums',
            active ? 'bg-white/15 text-white' : 'bg-secondary text-muted-foreground',
          )}
        >
          {item.count}
          <span className="sr-only"> saved</span>
        </span>
      )}
    </a>
  );
}

function Group({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="grid gap-1">
      <p className="px-2.5 pb-1 text-[10px] font-medium tracking-[0.12em] text-subtle uppercase">{label}</p>
      <ul className="grid gap-0.5">{children}</ul>
    </div>
  );
}

/** Shared by the desktop sidebar and the mobile drawer. */
export function SidebarNav({ session, savedCount, showNav, signingOut, onSignOut, onNavigate }: NavProps) {
  const route = useRoute();
  return (
    <div className="flex h-full flex-col">
      <div className="px-4 pt-5 pb-6">
        <a href={href('discover')} onClick={onNavigate} className="inline-flex rounded-md" aria-label="InternRadar, go to Discover">
          <BrandMark subtitle />
        </a>
      </div>
      <nav aria-label="Primary" className="grid flex-1 content-start gap-6 px-3">
        {showNav ? (
          <>
            <Group label="Discover">
              <li><NavLink item={{ route: 'discover', label: 'Discover', icon: CompassIcon }} active={route === 'discover'} onNavigate={onNavigate} /></li>
              <li><NavLink item={{ route: 'saved', label: 'Saved', icon: BookmarkIcon, count: savedCount }} active={route === 'saved'} onNavigate={onNavigate} /></li>
            </Group>
            <Group label="Account">
              <li><NavLink item={{ route: 'profile', label: 'Profile', icon: UserRoundIcon }} active={route === 'profile'} onNavigate={onNavigate} /></li>
            </Group>
          </>
        ) : (
          <div className="grid gap-2 px-2.5">
            <p className="text-[10px] font-medium tracking-[0.12em] text-subtle uppercase">Getting started</p>
            <p className="flex items-center gap-2 text-sm text-foreground">
              <span className="inline-flex size-5 items-center justify-center rounded-full bg-cobalt text-[11px] text-white tabular-nums">1</span>
              Set up your profile
            </p>
          </div>
        )}
      </nav>
      <div className="border-t p-2">
        <AccountMenu session={session} signingOut={signingOut} onSignOut={onSignOut} />
      </div>
    </div>
  );
}
