import { useEffect } from "react";

/** Controls wider than this get the gentler `crayon-wiggle-soft` animation (AC-DS3). */
export const CRAYON_TAP_BIG_WIDTH_PX = 200;

/** Fallback clear delay when no animation fires (e.g. Reduce Motion halo). */
const FALLBACK_CLEAR_MS = 700;

const TAPPABLE_SELECTOR = 'button, [role="button"], [role="switch"]';

function findTappable(target: EventTarget | null): HTMLElement | null {
  if (!(target instanceof Element)) return null;
  const el = target.closest<HTMLElement>(TAPPABLE_SELECTOR);
  if (!el) return null;
  if ((el as HTMLButtonElement).disabled || el.getAttribute("aria-disabled") === "true") return null;
  return el;
}

/**
 * Installs app-wide "crayon wiggle" tap feedback (AC-DS3/AC-DS4): on pointerdown
 * (or Enter/Space keyboard activation) an enabled button receives
 * `data-crayon-tap="small" | "big"`, which CSS animates. The marker is cleared on
 * `animationend` or after a short fallback timeout so the full wiggle always plays.
 */
export function installCrayonTapFeedback(root: Document = document): () => void {
  const timers = new Map<HTMLElement, ReturnType<typeof setTimeout>>();

  const clear = (el: HTMLElement) => {
    el.removeAttribute("data-crayon-tap");
    const t = timers.get(el);
    if (t !== undefined) clearTimeout(t);
    timers.delete(el);
  };

  const trigger = (el: HTMLElement) => {
    const explicitSize = el.getAttribute("data-crayon-tap-size");
    const size =
      explicitSize === "big" || explicitSize === "small"
        ? explicitSize
        : el.getBoundingClientRect().width > CRAYON_TAP_BIG_WIDTH_PX
          ? "big"
          : "small";
    if (el.hasAttribute("data-crayon-tap")) {
      // Restart the animation on rapid repeat taps.
      el.removeAttribute("data-crayon-tap");
      void el.offsetWidth;
    }
    el.setAttribute("data-crayon-tap", size);
    const prev = timers.get(el);
    if (prev !== undefined) clearTimeout(prev);
    timers.set(
      el,
      setTimeout(() => clear(el), FALLBACK_CLEAR_MS)
    );
  };

  const onPointerDown = (event: Event) => {
    const el = findTappable(event.target);
    if (el) trigger(el);
  };

  const onKeyDown = (event: Event) => {
    const key = (event as KeyboardEvent).key;
    if (key !== "Enter" && key !== " ") return;
    const el = findTappable(event.target);
    if (el) trigger(el);
  };

  const onAnimationEnd = (event: Event) => {
    const el = event.target;
    if (el instanceof HTMLElement && el.hasAttribute("data-crayon-tap")) clear(el);
  };

  root.addEventListener("pointerdown", onPointerDown, true);
  root.addEventListener("keydown", onKeyDown, true);
  root.addEventListener("animationend", onAnimationEnd, true);

  return () => {
    root.removeEventListener("pointerdown", onPointerDown, true);
    root.removeEventListener("keydown", onKeyDown, true);
    root.removeEventListener("animationend", onAnimationEnd, true);
    for (const el of Array.from(timers.keys())) clear(el);
  };
}

/** React hook wrapper that installs crayon tap feedback for the lifetime of the app shell. */
export function useCrayonTapFeedback(): void {
  useEffect(() => {
    if (typeof document === "undefined") return undefined;
    return installCrayonTapFeedback(document);
  }, []);
}
