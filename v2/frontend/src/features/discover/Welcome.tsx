import type { ReactNode } from 'react';

import type { Session } from '@/lib/api';
import { dayPeriod, firstName } from '@/lib/format';

const dateFormat = new Intl.DateTimeFormat(undefined, { weekday: 'long', day: 'numeric', month: 'long' });

export function Welcome({ session, context }: { session: Session; context: ReactNode }) {
  const now = new Date();
  const name = firstName(session);
  return (
    <header className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
      <div className="grid gap-1.5">
        <h1 className="font-display text-[34px] leading-[1.05] text-foreground sm:text-[40px]" data-testid="welcome">
          Good {dayPeriod(now)}{name ? `, ${name}` : ''}.
        </h1>
        <p className="text-sm text-muted-foreground">{context}</p>
      </div>
      <p className="flex items-center gap-2 text-xs text-muted-foreground sm:pb-1">
        <span className="h-px w-6 bg-cobalt-hi" aria-hidden />
        <time dateTime={`${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`}>{dateFormat.format(now)}</time>
      </p>
    </header>
  );
}
