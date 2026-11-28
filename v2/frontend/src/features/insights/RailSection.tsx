import { useId } from 'react';
import type { ReactNode } from 'react';
import { ChevronDownIcon } from 'lucide-react';

import { cn } from '@/lib/utils';

type Props = { title: string; collapsible: boolean; defaultOpen?: boolean; aside?: ReactNode; children: ReactNode; className?: string; testId?: string };

/** Static section in the right rail; a disclosure when the rail stacks below the feed. */
export function RailSection({ title, collapsible, defaultOpen = false, aside, children, className, testId }: Props) {
  const headingId = useId();
  if (collapsible) {
    return (
      <details open={defaultOpen} className={cn('group border-b last:border-b-0', className)} data-testid={testId}>
        <summary className="flex cursor-pointer list-none items-center justify-between gap-3 px-4 py-3.5 [&::-webkit-details-marker]:hidden">
          <span className="text-[11px] font-medium tracking-[0.08em] text-muted-foreground uppercase">{title}</span>
          <ChevronDownIcon className="size-4 text-subtle transition-transform duration-150 group-open:rotate-180" aria-hidden />
        </summary>
        <div className="px-4 pb-4">{children}</div>
      </details>
    );
  }
  return (
    <section aria-labelledby={headingId} className={cn('grid gap-3 border-b px-5 py-5 last:border-b-0', className)} data-testid={testId}>
      <div className="flex items-center justify-between gap-3">
        <h2 id={headingId} className="text-[11px] font-medium tracking-[0.08em] text-muted-foreground uppercase">
          {title}
        </h2>
        {aside}
      </div>
      {children}
    </section>
  );
}
