import { ChevronsUpDownIcon, LogOutIcon, MonitorIcon, MoonIcon, SunIcon } from 'lucide-react';

import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuGroup,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import type { Session } from '@/lib/api';
import { initials } from '@/lib/format';
import { setThemePreference, useThemePreference } from '@/lib/theme';
import type { ThemePreference } from '@/lib/theme';

export function InitialsAvatar({ session, className = 'size-8 text-xs' }: { session: Session; className?: string }) {
  return (
    <span
      className={`inline-flex shrink-0 items-center justify-center rounded-full bg-cobalt font-medium text-white ${className}`}
      aria-hidden
    >
      {initials(session)}
    </span>
  );
}

type Props = { session: Session; signingOut: boolean; onSignOut: () => void };

export function AccountMenu({ session, signingOut, onSignOut }: Props) {
  const preference = useThemePreference();
  return (
    <DropdownMenu>
      <DropdownMenuTrigger
        className="flex w-full items-center gap-3 rounded-md p-2 text-left transition-colors duration-150 hover:bg-secondary aria-expanded:bg-secondary"
        aria-label="Account and theme"
        data-testid="account-menu"
      >
        <InitialsAvatar session={session} />
        <span className="grid min-w-0 flex-1 leading-tight">
          <span className="truncate text-sm font-medium text-foreground">{session.name || 'Signed in'}</span>
          {session.email && <span className="truncate text-xs text-muted-foreground">{session.email}</span>}
        </span>
        <ChevronsUpDownIcon className="size-4 shrink-0 text-subtle" aria-hidden />
      </DropdownMenuTrigger>
      <DropdownMenuContent side="top" align="start" className="w-60">
        <DropdownMenuGroup>
          <DropdownMenuLabel>Theme</DropdownMenuLabel>
          <DropdownMenuRadioGroup value={preference} onValueChange={(value) => setThemePreference(value as ThemePreference)}>
            <DropdownMenuRadioItem value="dark"><MoonIcon aria-hidden /> Dark</DropdownMenuRadioItem>
            <DropdownMenuRadioItem value="light"><SunIcon aria-hidden /> Light</DropdownMenuRadioItem>
            <DropdownMenuRadioItem value="system"><MonitorIcon aria-hidden /> System</DropdownMenuRadioItem>
          </DropdownMenuRadioGroup>
        </DropdownMenuGroup>
        <DropdownMenuSeparator />
        <DropdownMenuItem disabled={signingOut} onClick={onSignOut}>
          <LogOutIcon aria-hidden /> {signingOut ? 'Signing out…' : 'Sign out'}
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
