import type { ReactNode } from 'react';
import { Dialog } from '@base-ui/react/dialog';
import { XIcon } from 'lucide-react';

import { cn } from '@/lib/utils';

type Props = {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  trigger?: React.ReactElement<Record<string, unknown>>;
  title: string;
  children: ReactNode;
  className?: string;
  side?: "left" | "right";
  finalFocus?: React.RefObject<HTMLElement | null>;
};

/** Left-edge drawer built on the Base UI dialog (focus trap, Escape, scroll lock). */
export function Sheet({ open, onOpenChange, trigger, title, children, className, side = "left", finalFocus }: Props) {
  return (
    <Dialog.Root open={open} onOpenChange={onOpenChange}>
      {trigger && <Dialog.Trigger render={trigger} />}
      <Dialog.Portal>
        <Dialog.Backdrop className="fixed inset-0 z-50 bg-black/60 transition-opacity duration-200 data-ending-style:opacity-0 data-starting-style:opacity-0" />
        <Dialog.Popup
          finalFocus={finalFocus}
          className={cn(
            'fixed inset-y-0 z-50 flex flex-col bg-surface text-foreground shadow-xl outline-none motion-safe:transition-transform motion-safe:duration-200',
            side === 'left' ? 'left-0 w-[min(88vw,300px)] border-r data-ending-style:-translate-x-full data-starting-style:-translate-x-full'
              : 'right-0 w-full sm:w-[min(100vw,42rem)] sm:border-l data-ending-style:translate-x-full data-starting-style:translate-x-full',
            className,
          )}
        >
          <Dialog.Title className="sr-only">{title}</Dialog.Title>
          <Dialog.Close
            className="absolute top-3 right-3 inline-flex size-8 items-center justify-center rounded-md text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground"
            aria-label={side === 'left' ? 'Close menu' : 'Close job details'}
          >
            <XIcon className="size-4" aria-hidden />
          </Dialog.Close>
          {children}
        </Dialog.Popup>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
