import { useEffect, useRef } from "react";

interface CloseWatcherLike {
  onclose: (() => void) | null;
  destroy: () => void;
}

const overlays: Array<() => void> = [];
let watcher: CloseWatcherLike | null = null;

// One shared watcher: Chrome can group separate ones, which would close two overlays at once.
function syncWatcher(): void {
  const CloseWatcher = (window as { CloseWatcher?: new () => CloseWatcherLike }).CloseWatcher;
  if (overlays.length === 0) {
    watcher?.destroy();
    watcher = null;
    return;
  }
  if (watcher || !CloseWatcher) return;
  watcher = new CloseWatcher();
  watcher.onclose = () => {
    watcher = null;
    overlays.at(-1)?.();
    // The top overlay may refuse to close (unsaved drawing), so keep watching.
    syncWatcher();
  };
}

/** Lets the device Back button close the topmost open overlay. */
export function useCloseOnBack(isOpen: boolean, onClose: () => void): void {
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  useEffect(() => {
    if (!isOpen) return;
    const close = () => onCloseRef.current();
    overlays.push(close);
    syncWatcher();
    return () => {
      overlays.splice(overlays.indexOf(close), 1);
      syncWatcher();
    };
  }, [isOpen]);
}
