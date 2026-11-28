import { cn } from '@/lib/utils';

/** Backend relevance score (0–100) from ranking against the profile. Not a probability. */
export function MatchIndicator({ score, className }: { score: number; className?: string }) {
  const value = Math.max(0, Math.min(100, Math.round(Number.isFinite(score) ? score : 0)));
  return (
    <div className={cn('grid w-24 gap-1.5', className)}>
      <div className="flex items-baseline justify-between gap-2">
        <span className="text-[10px] font-medium tracking-[0.1em] text-muted-foreground uppercase">Relevance</span>
        <span className="text-sm font-medium text-cobalt-text tabular-nums">{value}</span>
      </div>
      <div
        role="meter"
        aria-label="Relevance score"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={value}
        aria-valuetext={`${value} out of 100`}
        className="h-1 overflow-hidden rounded-full bg-foreground/10"
      >
        <div className="h-full rounded-full bg-cobalt-hi" style={{ width: `${value}%` }} />
      </div>
    </div>
  );
}
