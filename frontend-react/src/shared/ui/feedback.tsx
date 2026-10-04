import { cn } from 'cn';
import type { ReactNode } from 'react';
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip';

/** Something went wrong; announced at once. */
export function ErrorText({ children, className }: { children: ReactNode; className?: string }) {
  return children ? (
    <p role="alert" className={cn('text-sm text-destructive', className)}>
      {children}
    </p>
  ) : null;
}

/** Something worked; announced politely. */
export function Notice({ children, className }: { children: ReactNode; className?: string }) {
  return children ? (
    <p role="status" className={cn('text-sm text-emerald-700 dark:text-emerald-400', className)}>
      {children}
    </p>
  ) : null;
}

/** The thin indeterminate bar every page shows while it loads, ≈ mat-progress-bar. */
export function LoadingBar({ label }: { label: string }) {
  return (
    <div
      role="progressbar"
      aria-label={label}
      className="h-1 w-full overflow-hidden rounded-full bg-muted"
    >
      <div className="h-full w-1/3 animate-[loading-bar_1.2s_ease-in-out_infinite] rounded-full bg-primary" />
    </div>
  );
}

/** A tooltip on hover and focus. The child must be able to take a ref (a button, a span, …). */
export function Tip({ text, children }: { text: ReactNode; children: ReactNode }) {
  if (!text) {
    return children;
  }
  return (
    <Tooltip>
      <TooltipTrigger asChild>{children}</TooltipTrigger>
      <TooltipContent className="max-w-sm whitespace-pre-line">{text}</TooltipContent>
    </Tooltip>
  );
}

export function PageTitle({ children }: { children: ReactNode }) {
  return <h1 className="text-2xl font-semibold tracking-tight">{children}</h1>;
}

/**
 * A translated sentence with a link inside it: the text carries `{link}` where the link goes, so the translation
 * decides the word order around it.
 */
export function WithLink({ text, link }: { text: string; link: ReactNode }) {
  const [before, after = ''] = text.split('{link}');
  return (
    <>
      {before}
      {link}
      {after}
    </>
  );
}
