import { cn } from '@/lib/utils';

/** Radar glyph on a cobalt tile; decorative, the wordmark carries the name. */
export function BrandGlyph({ className }: { className?: string }) {
  return (
    <span className={cn('inline-flex size-7 shrink-0 items-center justify-center rounded-md bg-cobalt text-white', className)} aria-hidden>
      <svg viewBox="0 0 24 24" fill="none" className="size-[70%]">
        <circle cx="12" cy="12" r="9" stroke="currentColor" strokeOpacity="0.45" strokeWidth="1.25" />
        <circle cx="12" cy="12" r="5.25" stroke="currentColor" strokeOpacity="0.7" strokeWidth="1.25" />
        <path d="M12 12 L18.4 5.6" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
        <circle cx="12" cy="12" r="1.6" fill="currentColor" />
        <circle cx="16.2" cy="9.2" r="1.1" fill="currentColor" />
      </svg>
    </span>
  );
}

export function BrandMark({ subtitle = false, className }: { subtitle?: boolean; className?: string }) {
  return (
    <span className={cn('flex items-center gap-2.5', className)}>
      <BrandGlyph />
      <span className="grid leading-none">
        <span className="text-[15px] font-semibold tracking-tight text-foreground">InternRadar</span>
        {subtitle && <span className="mt-1 text-[10px] font-medium tracking-[0.12em] text-subtle uppercase">Student workspace</span>}
      </span>
    </span>
  );
}
