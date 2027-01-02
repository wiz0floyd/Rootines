import { DefaultRoutines } from "@rootines/domain";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { completeCurrentStep, startRoutineRun, togglePause, type ActiveTimerState } from "../../timer/timerEngine";
import {
  MEDIA_TAIL_SECONDS,
  buildStepWav,
  createMediaStepPlayer,
  isMediaPlayerSupported
} from "../mediaStepPlayer";

const NOW = Date.UTC(2027, 0, 2, 12, 0, 0);
const RATE = 11025;
const OPTIONS = { chimes: true, isChristmas: false };

function startRun(): ActiveTimerState {
  return startRoutineRun({
    routine: DefaultRoutines.morningPreschool("hh", "user"),
    childId: "child 1",
    childName: "Ava",
    deviceId: "dev",
    updatedByName: "Parent",
    nowEpochMillis: NOW
  });
}

/** Loudest sample in a slice of the WAV, given as seconds from its start. */
function peak(wav: Uint8Array, fromSec: number, toSec: number): number {
  const view = new DataView(wav.buffer);
  let max = 0;
  for (let i = Math.floor(fromSec * RATE); i < Math.floor(toSec * RATE); i++) {
    max = Math.max(max, Math.abs(view.getInt16(44 + i * 2, true)));
  }
  return max;
}

function fakeAudio() {
  const audio = {
    src: "",
    loop: false,
    currentTime: 0,
    paused: true,
    onended: null as null | (() => void),
    ontimeupdate: null as null | (() => void),
    play: vi.fn(async () => {
      audio.paused = false;
    }),
    pause: vi.fn(() => {
      audio.paused = true;
    }),
    load: vi.fn(),
    removeAttribute: vi.fn(() => {
      audio.src = "";
    })
  };
  return audio;
}

function fakeSession() {
  const handlers = new Map<string, () => void>();
  const session = {
    metadata: null as null | { title: string; artist: string },
    playbackState: "none",
    setPositionState: vi.fn(),
    setActionHandler: vi.fn((action: string, handler: (() => void) | null) => {
      if (handler) handlers.set(action, handler);
      else handlers.delete(action);
    })
  };
  return { session, handlers };
}

function setup() {
  const audio = fakeAudio();
  const { session, handlers } = fakeSession();
  const onTogglePause = vi.fn();
  const onNext = vi.fn();
  let urls = 0;
  const player = createMediaStepPlayer({
    audio,
    session: session as unknown as MediaSession,
    createUrl: () => `blob:${++urls}`,
    revokeUrl: vi.fn(),
    onTogglePause,
    onNext
  });
  return { audio, session, handlers, onTogglePause, onNext, player };
}

describe("Step track (AC-MPT8, AC-MPT9, AC-MPT13)", () => {
  it("has the step chime, silence, then the overtime chime at the step's end", () => {
    const wav = buildStepWav({ leadCue: "chime", remainingSeconds: 60, ...OPTIONS });
    expect(wav.length).toBe(44 + (60 + MEDIA_TAIL_SECONDS) * RATE * 2);
    expect(peak(wav, 0, 1)).toBeGreaterThan(1000);
    expect(peak(wav, 2, 59.9)).toBe(0);
    expect(peak(wav, 60, 61)).toBeGreaterThan(1000);
    expect(peak(wav, 62, 60 + MEDIA_TAIL_SECONDS)).toBe(0);
  });

  it("has no lead chime when resuming mid-step, and no overtime chime once past time", () => {
    const resumed = buildStepWav({ leadCue: null, remainingSeconds: 30, ...OPTIONS });
    expect(peak(resumed, 0, 29.9)).toBe(0);
    const late = buildStepWav({ leadCue: null, remainingSeconds: -5, ...OPTIONS });
    expect(peak(late, 0, 10)).toBe(0);
  });

  it("is silent throughout with Gentle Chimes off", () => {
    const wav = buildStepWav({ leadCue: "chime", remainingSeconds: 10, chimes: false, isChristmas: false });
    expect(peak(wav, 0, 20)).toBe(0);
  });
});

describe("Media step player (AC-MPT8..AC-MPT12)", () => {
  beforeEach(() => {
    vi.useFakeTimers({ now: NOW });
    vi.stubGlobal(
      "MediaMetadata",
      class {
        constructor(init: object) {
          Object.assign(this, init);
        }
      }
    );
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it("plays the step and describes it on the tile", () => {
    const { audio, session, player } = setup();
    const state = startRun();
    player.sync(state, OPTIONS);
    const step = state.routineSnapshot.segments[0]!;

    expect(audio.play).toHaveBeenCalledTimes(1);
    expect(audio.loop).toBe(false);
    expect(session.metadata!.title).toBe(`Ava · ${step.title}`);
    expect(session.metadata!.artist).toMatch(/^Step 1 of \d+ · /);
    expect(session.playbackState).toBe("playing");
    expect(session.setPositionState).toHaveBeenCalledWith({
      duration: state.totalMillisInSegment / 1000,
      position: 0,
      playbackRate: 1
    });
  });

  it("does not reload for a change that keeps the same step and end time", () => {
    const { audio, player } = setup();
    const state = startRun();
    player.sync(state, OPTIONS);
    player.sync({ ...state, revision: state.revision + 1 }, OPTIONS);
    expect(audio.play).toHaveBeenCalledTimes(1);
  });

  it("says the step is taking extra time once its time runs out", () => {
    const { audio, session, player } = setup();
    const state = startRun();
    player.sync(state, OPTIONS);
    vi.setSystemTime(state.segmentEndEpochMillis + 1000);
    audio.ontimeupdate!();
    expect(session.metadata!.title).toMatch(/is taking extra time$/);
  });

  it("keeps the tile with silence, without repeating a chime, when the track runs out", () => {
    const { audio, player } = setup();
    player.sync(startRun(), OPTIONS);
    const first = audio.src;
    audio.onended!();
    expect(audio.src).not.toBe(first);
    expect(audio.loop).toBe(true);
    expect(audio.play).toHaveBeenCalledTimes(2);
  });

  it("pauses with the routine and passes tile buttons on", () => {
    const { audio, session, handlers, onTogglePause, onNext, player } = setup();
    const state = startRun();
    player.sync(state, OPTIONS);

    handlers.get("pause")!();
    expect(onTogglePause).toHaveBeenCalledTimes(1);

    const paused = togglePause(state, NOW + 5000);
    player.sync(paused, OPTIONS);
    expect(audio.paused).toBe(true);
    expect(session.playbackState).toBe("paused");
    expect(session.metadata!.title).toMatch(/paused$/);

    handlers.get("play")!();
    expect(onTogglePause).toHaveBeenCalledTimes(2);
    handlers.get("nexttrack")!();
    expect(onNext).toHaveBeenCalledTimes(1);
  });

  it("brings sound back on Play without changing the routine after another app took the audio", () => {
    const { audio, handlers, onTogglePause, player } = setup();
    player.sync(startRun(), OPTIONS);
    audio.paused = true;
    handlers.get("play")!();
    expect(audio.play).toHaveBeenCalledTimes(2);
    expect(onTogglePause).not.toHaveBeenCalled();
  });

  it("plays the finish sound once, then removes the tile", () => {
    const { audio, session, handlers, player } = setup();
    let state = startRun();
    player.sync(state, OPTIONS);
    while (state.status !== "finished") state = completeCurrentStep(state, NOW + 1000);
    player.sync(state, OPTIONS);
    expect(audio.play).toHaveBeenCalledTimes(2);
    expect(audio.loop).toBe(false);

    audio.onended!();
    expect(session.metadata).toBeNull();
    expect(session.playbackState).toBe("none");
    expect(handlers.size).toBe(0);
  });

  it("removes the tile at once when the routine is ended", () => {
    const { audio, session, player } = setup();
    player.sync(startRun(), OPTIONS);
    player.sync(null, OPTIONS);
    expect(audio.paused).toBe(true);
    expect(session.metadata).toBeNull();
  });

  it("tries again at the next tap when the browser refuses to start", async () => {
    const { audio, player } = setup();
    audio.play.mockRejectedValueOnce(new Error("NotAllowedError"));
    player.sync(startRun(), OPTIONS);
    await vi.advanceTimersByTimeAsync(0);
    window.dispatchEvent(new Event("click"));
    expect(audio.play).toHaveBeenCalledTimes(2);
  });
});

describe("Media Player support (AC-MPT5)", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    Reflect.deleteProperty(navigator, "mediaSession");
  });

  function stub(userAgent: string, maxTouchPoints = 0) {
    vi.stubGlobal("MediaMetadata", class {});
    Object.defineProperty(navigator, "mediaSession", { configurable: true, value: {} });
    vi.spyOn(navigator, "userAgent", "get").mockReturnValue(userAgent);
    Object.defineProperty(navigator, "maxTouchPoints", { configurable: true, value: maxTouchPoints });
  }

  it("is offered on Android, not on iPhone, iPad, or without media controls", () => {
    expect(isMediaPlayerSupported()).toBe(false);
    stub("Mozilla/5.0 (Linux; Android 16)");
    expect(isMediaPlayerSupported()).toBe(true);
    stub("Mozilla/5.0 (iPhone; CPU iPhone OS 19_0)");
    expect(isMediaPlayerSupported()).toBe(false);
    stub("Mozilla/5.0 (Macintosh; Intel Mac OS X)", 5);
    expect(isMediaPlayerSupported()).toBe(false);
    Reflect.deleteProperty(navigator, "maxTouchPoints");
  });
});
