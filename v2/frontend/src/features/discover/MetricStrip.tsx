import type { ReactNode } from 'react';

import { Skeleton } from '@/components/ui/skeleton';
import { cn } from '@/lib/utils';

export type Metric = { label: string; value: number | null; hint: ReactNode; accent?: boolean; loading?: boolean };

export function MetricCard({ label, value, hint, accent, loading }: Metric) {
  return (
    <div className="grid content-start gap-2 bg-card px-4 py-4 sm:px-5">
      <dt className="text-[11px] font-medium tracking-[0.08em] text-muted-foreground uppercase">{label}</dt>
      <dd className="grid gap-1">
        {loading ? (
          <Skeleton className="h-8 w-14" />
        ) : (
          <span className={cn('text-[28px] leading-none font-medium tracking-tight tabular-nums', accent ? 'text-cobalt-text' : 'text-foreground')}>
            {value ?? '—'}
          </span>
        )}
        <span className="text-xs text-muted-foreground">{hint}</span>
      </dd>
    </div>
  );
}

export function MetricStrip({ metrics }: { metrics: Metric[] }) {
  return (
    <dl className="grid grid-cols-2 gap-px overflow-hidden rounded-lg border bg-hairline md:grid-cols-4" data-testid="metric-strip">
      {metrics.map((metric) => (
        <MetricCard key={metric.label} {...metric} />
      ))}
    </dl>
  );
}
