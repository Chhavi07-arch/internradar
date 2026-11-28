import type { ReactNode } from 'react';
import { RefreshCwIcon, TriangleAlertIcon } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';
import { cn } from '@/lib/utils';

export function EmptyState({
  icon,
  title,
  children,
  action,
  className,
}: {
  icon?: ReactNode;
  title: string;
  children?: ReactNode;
  action?: ReactNode;
  className?: string;
}) {
  return (
    <div className={cn('grid justify-items-center gap-2 rounded-lg border border-dashed px-6 py-14 text-center', className)}>
      {icon && (
        <div className="mb-2 flex size-10 items-center justify-center rounded-md border bg-surface text-muted-foreground [&_svg]:size-[18px]">
          {icon}
        </div>
      )}
      <p className="font-display text-2xl text-foreground">{title}</p>
      {children && <div className="max-w-md text-sm text-pretty text-muted-foreground">{children}</div>}
      {action && <div className="mt-3">{action}</div>}
    </div>
  );
}

export function ErrorState({ title = 'Something went wrong', message, onRetry }: { title?: string; message: string; onRetry?: () => void }) {
  return (
    <div role="alert" className="flex flex-col gap-3 rounded-lg border border-destructive/30 bg-destructive/[0.06] p-4 sm:flex-row sm:items-start">
      <TriangleAlertIcon className="size-4 shrink-0 text-destructive sm:mt-0.5" aria-hidden />
      <div className="grid flex-1 gap-1">
        <p className="text-sm font-medium text-foreground">{title}</p>
        <p className="text-sm text-muted-foreground">{message}</p>
      </div>
      {onRetry && (
        <Button variant="outline" size="sm" onClick={onRetry} className="self-start">
          <RefreshCwIcon data-icon="inline-start" aria-hidden /> Retry
        </Button>
      )}
    </div>
  );
}

function RowSkeleton() {
  return (
    <div className="grid grid-cols-[40px_1fr] gap-4 p-5" aria-hidden>
      <Skeleton className="size-10 rounded-md" />
      <div className="grid gap-3">
        <div className="flex items-start justify-between gap-4">
          <div className="grid flex-1 gap-2">
            <Skeleton className="h-4 w-2/3" />
            <Skeleton className="h-3 w-1/2" />
          </div>
          <Skeleton className="hidden h-8 w-20 sm:block" />
        </div>
        <div className="flex gap-1.5">
          <Skeleton className="h-5 w-20 rounded-full" />
          <Skeleton className="h-5 w-28 rounded-full" />
        </div>
        <div className="flex justify-between">
          <Skeleton className="h-3 w-36" />
          <Skeleton className="h-7 w-32" />
        </div>
      </div>
    </div>
  );
}

export function LoadingSkeleton({ label, rows = 4 }: { label: string; rows?: number }) {
  return (
    <div role="status" aria-label={label} className="divide-y rounded-lg border bg-card">
      {Array.from({ length: rows }, (_, index) => (
        <RowSkeleton key={index} />
      ))}
    </div>
  );
}
