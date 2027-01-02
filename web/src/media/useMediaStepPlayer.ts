import { useEffect, useRef } from "react";
import type { ActiveTimerState } from "../timer/timerEngine";
import { createMediaStepPlayer, type MediaStepOptions } from "./mediaStepPlayer";

export type MediaCommand = "next" | "togglePause";

/** Keeps the media tile in step with the running routine. Pass a null state to remove it. */
export function useMediaStepPlayer(
  state: ActiveTimerState | null,
  { chimes, isChristmas, tickLevel }: MediaStepOptions,
  onCommand: (command: MediaCommand) => void
): void {
  const playerRef = useRef<ReturnType<typeof createMediaStepPlayer> | null>(null);
  const onCommandRef = useRef(onCommand);
  onCommandRef.current = onCommand;

  useEffect(() => {
    if (!playerRef.current) {
      if (!state) return;
      playerRef.current = createMediaStepPlayer({
        audio: new Audio(),
        session: navigator.mediaSession,
        createUrl: (bytes) =>
          URL.createObjectURL(new Blob([new Uint8Array(bytes)], { type: "audio/wav" })),
        revokeUrl: (url) => URL.revokeObjectURL(url),
        onTogglePause: () => onCommandRef.current("togglePause"),
        onNext: () => onCommandRef.current("next")
      });
    }
    playerRef.current.sync(state, { chimes, isChristmas, tickLevel });
  }, [state, chimes, isChristmas, tickLevel]);

  useEffect(() => () => playerRef.current?.stop(), []);
}
