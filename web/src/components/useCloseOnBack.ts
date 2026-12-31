import { useEffect, useRef } from "react";
import { openOverlayEntry } from "../navigation/viewHistory";

/** Lets the device Back button close the topmost open overlay. */
export function useCloseOnBack(isOpen: boolean, onClose: () => void): void {
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  useEffect(() => {
    if (!isOpen) return;
    return openOverlayEntry(() => onCloseRef.current());
  }, [isOpen]);
}
