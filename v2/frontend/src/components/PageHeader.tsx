import type { ReactNode } from 'react';

import { cn } from '@/lib/utils';

export function PageHeader({
  eyebrow,
  title,
  description,
  aside,
  className,
}: {
  eyebrow?: string;
  title: ReactNode;
  description?: ReactNode;
  aside?: ReactNode;
  className?: string;
}) {
  return (
    <header className={cn('flex flex-col gap-4 border-b pb-6 sm:flex-row sm:items-end sm:justify-between', className)}>
      <div className="grid gap-2">
        {eyebrow && (
          <p className="eyebrow flex items-center gap-2">
            <span className="h-px w-6 bg-cobalt-hi" aria-hidden />
            {eyebrow}
          </p>
        )}
        <h1 className="font-display text-4xl leading-[1.05] text-foreground sm:text-[44px]">{title}</h1>
        {description && <div className="max-w-xl text-sm text-pretty text-muted-foreground">{description}</div>}
      </div>
      {aside && <div className="shrink-0">{aside}</div>}
    </header>
  );
}

/** Section heading used inside pages: serif title, optional sans intro. */
export function SectionHeading({ id, title, children, aside }: { id?: string; title: string; children?: ReactNode; aside?: ReactNode }) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-3">
      <div className="grid gap-1">
        <h2 id={id} className="font-display text-[28px] leading-tight text-foreground">
          {title}
        </h2>
        {children && <p className="text-sm text-muted-foreground">{children}</p>}
      </div>
      {aside}
    </div>
  );
}
