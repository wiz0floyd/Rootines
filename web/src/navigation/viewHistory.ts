// The history stack is at most [Home, one view], so device Back from any view lands on Home.

let cancelPending: (() => void) | null = null;

function entryView(): string | undefined {
  return (window.history.state as { rootinesView?: string } | null)?.rootinesView;
}

export function isOnViewEntry(): boolean {
  const view = entryView();
  return view !== undefined && view !== "home";
}

export function showViewEntry(view: string): void {
  cancelPending?.();
  if (isOnViewEntry()) {
    window.history.replaceState({ rootinesView: view }, "");
    return;
  }
  const push = () => window.history.pushState({ rootinesView: view }, "");
  // Chrome's Back button skips past entries added without a tap, so wait for one.
  if (window.navigator.userActivation?.isActive !== false) {
    push();
    return;
  }
  const onClick = () => {
    cancelPending?.();
    push();
  };
  cancelPending = () => {
    window.removeEventListener("click", onClick, true);
    cancelPending = null;
  };
  window.addEventListener("click", onClick, true);
}

export function leaveViewEntry(): void {
  cancelPending?.();
  if (isOnViewEntry()) window.history.back();
}
