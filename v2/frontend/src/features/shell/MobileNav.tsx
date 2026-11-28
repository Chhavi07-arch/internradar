import { useState } from 'react';
import { MenuIcon } from 'lucide-react';

import { BrandMark } from '@/components/BrandMark';
import { Sheet } from '@/components/ui/sheet';
import { href } from '@/lib/router';
import { SidebarNav } from './SidebarNav';
import type { NavProps } from './SidebarNav';

export function MobileNav(props: Omit<NavProps, 'onNavigate'>) {
  const [open, setOpen] = useState(false);
  return (
    <header className="sticky top-0 z-40 flex h-14 items-center justify-between gap-3 border-b bg-background/90 px-4 backdrop-blur lg:hidden">
      <a href={href('discover')} className="inline-flex rounded-md" aria-label="InternRadar, go to Discover">
        <BrandMark />
      </a>
      <Sheet
        open={open}
        onOpenChange={setOpen}
        title="Navigation"
        trigger={
          <button
            type="button"
            className="inline-flex size-9 items-center justify-center rounded-md border text-foreground transition-colors hover:bg-secondary"
            aria-label="Open menu"
            data-testid="mobile-menu"
          >
            <MenuIcon className="size-4" aria-hidden />
          </button>
        }
      >
        <SidebarNav {...props} onNavigate={() => setOpen(false)} />
      </Sheet>
    </header>
  );
}
