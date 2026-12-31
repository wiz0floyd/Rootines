// History is [Home, one view?, one entry per open overlay], so device Back always steps back once.

interface EntryState {
  rootinesView?: string;
  overlayDepth?: number;
}

const overlays: Array<() => void> = [];
let cancelPending: (() => void) | null = null;
let traveling = false; // a history.go() of ours has not landed yet
let syncQueued = false;

function entry(): EntryState {
  return (window.history.state as EntryState | null) ?? {};
}

function isOnViewEntry(): boolean {
  const view = entry().rootinesView;
  return view !== undefined && view !== "home";
}

function travel(delta: number): void {
  traveling = true;
  window.history.go(delta);
}

// Deferred, so one overlay replacing another in the same render leaves history alone.
function scheduleSync(): void {
  if (syncQueued) return;
  syncQueued = true;
  queueMicrotask(() => {
    syncQueued = false;
    if (traveling) return;
    const have = entry().overlayDepth ?? 0;
    const view = entry().rootinesView ?? "home";
    for (let depth = have + 1; depth <= overlays.length; depth += 1) {
      window.history.pushState({ rootinesView: view, overlayDepth: depth }, "");
    }
    if (overlays.length < have) travel(overlays.length - have);
  });
}

function handlePopState(): void {
  const wasTraveling = traveling;
  traveling = false;
  const top = overlays.at(-1);
  if (wasTraveling || !top || (entry().overlayDepth ?? 0) >= overlays.length) {
    scheduleSync();
    return;
  }
  top();
  window.setTimeout(() => {
    // It refused to close (unsaved drawing): return to its entry instead of adding one.
    if (overlays.at(-1) === top) travel(1);
    else scheduleSync();
  });
}

if (typeof window !== "undefined") window.addEventListener("popstate", handlePopState);

/** Gives an open overlay its own history entry. Returns the function that releases it. */
export function openOverlayEntry(close: () => void): () => void {
  overlays.push(close);
  scheduleSync();
  return () => {
    overlays.splice(overlays.indexOf(close), 1);
    scheduleSync();
  };
}

export function showViewEntry(view: string): void {
  cancelPending?.();
  if (isOnViewEntry() || (entry().overlayDepth ?? 0) > 0) {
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
  if (isOnViewEntry()) travel(-1 - (entry().overlayDepth ?? 0));
}
