import type { ReactNode } from 'react';

import { TooltipProvider } from '@/components/ui/tooltip';
import { MobileNav } from './MobileNav';
import { SidebarNav } from './SidebarNav';
import type { NavProps } from './SidebarNav';

export function AppShell({ children, ...nav }: Omit<NavProps, 'onNavigate'> & { children: ReactNode }) {
  return (
    <TooltipProvider delay={200}>
      <a
        href="#main"
        onClick={(event) => {
          // Keep the hash route intact; just move focus.
          event.preventDefault();
          document.getElementById('main')?.focus();
        }}
        className="sr-only z-[60] rounded-md bg-cobalt px-3 py-2 text-sm text-white focus:not-sr-only focus:fixed focus:top-3 focus:left-3"
      >
        Skip to content
      </a>
      <div className="min-h-dvh lg:grid lg:grid-cols-[240px_minmax(0,1fr)]">
        <div className="sticky top-0 hidden h-dvh border-r bg-surface lg:block">
          <SidebarNav {...nav} />
        </div>
        <MobileNav {...nav} />
        <main id="main" tabIndex={-1} className="min-w-0 outline-none">
          {children}
        </main>
      </div>
    </TooltipProvider>
  );
}
