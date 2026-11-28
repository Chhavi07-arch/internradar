import { LogOutIcon, MonitorIcon, MoonIcon, SunIcon } from 'lucide-react';

import { Avatar, AvatarFallback } from '@/components/ui/avatar';
import { Button } from '@/components/ui/button';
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
import { setThemePreference, useThemePreference } from '@/lib/theme';
import type { ThemePreference } from '@/lib/theme';

function initials(session: Session) {
  const source = session.name?.trim() || session.email?.trim() || '';
  if (!source) return '?';
  const words = source.split(/[\s@._-]+/).filter(Boolean);
  return ((words[0]?.[0] ?? '') + (session.name && words.length > 1 ? words[words.length - 1][0] : '')).toUpperCase();
}

type Props = { session: Session; signingOut: boolean; onSignOut: () => void };

export default function UserMenu({ session, signingOut, onSignOut }: Props) {
  const preference = useThemePreference();
  return (
    <DropdownMenu>
      <DropdownMenuTrigger
        render={
          <Button variant="ghost" className="h-9 gap-2 rounded-full px-1 sm:pr-3" aria-label="Account menu">
            <Avatar size="sm" className="size-7">
              <AvatarFallback className="bg-brand-soft text-xs font-medium text-brand-soft-foreground">{initials(session)}</AvatarFallback>
            </Avatar>
            <span className="hidden max-w-40 truncate text-sm sm:inline">{session.name || session.email || 'Account'}</span>
          </Button>
        }
      />
      <DropdownMenuContent align="end" className="w-64">
        <DropdownMenuGroup>
          <DropdownMenuLabel className="grid gap-0.5 px-2 py-1.5">
            <span className="truncate text-sm font-medium text-foreground">{session.name || 'Signed in'}</span>
            {session.email && <span className="truncate text-xs text-muted-foreground">{session.email}</span>}
          </DropdownMenuLabel>
        </DropdownMenuGroup>
        <DropdownMenuSeparator />
        <DropdownMenuGroup>
          <DropdownMenuLabel>Theme</DropdownMenuLabel>
          <DropdownMenuRadioGroup value={preference} onValueChange={(value) => setThemePreference(value as ThemePreference)}>
            <DropdownMenuRadioItem value="system"><MonitorIcon /> System</DropdownMenuRadioItem>
            <DropdownMenuRadioItem value="light"><SunIcon /> Light</DropdownMenuRadioItem>
            <DropdownMenuRadioItem value="dark"><MoonIcon /> Dark</DropdownMenuRadioItem>
          </DropdownMenuRadioGroup>
        </DropdownMenuGroup>
        <DropdownMenuSeparator />
        <DropdownMenuItem disabled={signingOut} onClick={onSignOut}>
          <LogOutIcon /> {signingOut ? 'Signing out…' : 'Sign out'}
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
