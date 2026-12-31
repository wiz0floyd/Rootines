import { useEffect, useId, useRef, type MouseEvent, type ReactNode } from "react";
import { useCloseOnBack } from "./useCloseOnBack";
import "./shared.css";

export interface ModalSheetProps {
  isOpen: boolean;
  title: string;
  onClose: () => void;
  children: ReactNode;
  footer?: ReactNode;
  testId?: string;
  id?: string;
}

let openModalCount = 0;
let savedBodyOverflow = "";

/**
 * Accessible bottom-sheet / centered dialog wrapper obeying WCAG 2.1 Level AA:
 * - role="dialog", aria-modal="true", aria-labelledby connected to visible h2
 * - >= 48px x 48px Close button with aria-label="Close dialog"
 * - Escape closes the topmost open dialog and restores focus
 * - Backdrop click closes without closing on inner clicks
 * - max-height: 90dvh with internal scrolling for 200% text scaling
 */
export function ModalSheet({
  isOpen,
  title,
  onClose,
  children,
  footer,
  testId,
  id
}: ModalSheetProps) {
  const generatedId = useId();
  const titleId = id ? `${id}-title` : `${generatedId}-title`;
  const dialogRef = useRef<HTMLDivElement | null>(null);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;
  useCloseOnBack(isOpen, onClose);

  useEffect(() => {
    if (!isOpen) return;

    const previouslyFocused =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;

    if (openModalCount === 0) {
      savedBodyOverflow = document.body.style.overflow;
      document.body.style.overflow = "hidden";
    }
    openModalCount += 1;

    dialogRef.current?.focus();

    const handleKeyDown = (event: KeyboardEvent) => {
      const openDialogs = document.querySelectorAll('[role="dialog"]');
      const topmost = openDialogs[openDialogs.length - 1];
      if (topmost && topmost !== dialogRef.current) return;

      if (event.key === "Escape") {
        event.preventDefault();
        onCloseRef.current();
        return;
      }

      if (event.key === "Tab" && dialogRef.current) {
        const focusable = Array.from(
          dialogRef.current.querySelectorAll<HTMLElement>(
            'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
          )
        ).filter((el) => el.offsetParent !== null || el === document.activeElement);

        if (focusable.length === 0) {
          event.preventDefault();
          dialogRef.current.focus();
          return;
        }
        const first = focusable[0]!;
        const last = focusable[focusable.length - 1]!;
        if (event.shiftKey && (document.activeElement === first || document.activeElement === dialogRef.current)) {
          event.preventDefault();
          last.focus();
        } else if (!event.shiftKey && document.activeElement === last) {
          event.preventDefault();
          first.focus();
        }
      }
    };

    document.addEventListener("keydown", handleKeyDown);

    return () => {
      document.removeEventListener("keydown", handleKeyDown);
      openModalCount = Math.max(0, openModalCount - 1);
      if (openModalCount === 0) {
        document.body.style.overflow = savedBodyOverflow;
      }
      previouslyFocused?.focus?.();
    };
  }, [isOpen]);

  if (!isOpen) return null;

  const handleBackdropClick = (event: MouseEvent<HTMLDivElement>) => {
    if (event.target === event.currentTarget) {
      onClose();
    }
  };

  return (
    <div className="modal-backdrop" onClick={handleBackdropClick}>
      <div
        ref={dialogRef}
        id={id}
        className="modal-sheet"
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        data-testid={testId}
        tabIndex={-1}
      >
        <div className="modal-header">
          <h2 id={titleId} className="modal-title">
            {title}
          </h2>
          <button
            type="button"
            className="icon-button modal-close-button"
            onClick={onClose}
            aria-label="Close dialog"
          >
            <span aria-hidden="true">✕</span>
          </button>
        </div>
        <div className="modal-body">{children}</div>
        {footer ? <div className="modal-footer">{footer}</div> : null}
      </div>
    </div>
  );
}
