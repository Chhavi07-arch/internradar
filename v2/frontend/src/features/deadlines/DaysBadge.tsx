import type { DeadlineItem } from '@/lib/api';
import { daysLabel } from '@/lib/format';
import { cn } from '@/lib/utils';

/** Days-left badge; red and amber only for genuinely close deadlines. */
export function DaysBadge({ item, className }: { item: Pick<DeadlineItem, 'group' | 'daysRemaining'>; className?: string }) {
  const tone =
    item.group === 'today'
      ? 'border-destructive/40 bg-destructive/[0.08] text-destructive'
      : item.group === 'within_3'
        ? 'border-warning/40 bg-warning-soft text-warning-soft-foreground'
        : item.group === 'within_7'
          ? 'border-warning/25 text-warning-soft-foreground'
          : item.group === 'expired'
            ? 'border-transparent bg-secondary text-muted-foreground'
            : 'border-border text-foreground';
  return (
    <span className={cn('inline-flex h-6 items-center rounded border px-2 text-xs font-medium whitespace-nowrap tabular-nums', tone, className)}>
      {daysLabel(item.daysRemaining, item.group === 'expired')}
    </span>
  );
}
