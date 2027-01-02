import { SAMPLE_RATE, synthesizeCuePcm } from "../audio/chimeAudioEngine";
import { buildCurrentStepNotification } from "../pwa/runningRoutineNotification";
import type { ActiveTimerState } from "../timer/timerEngine";

/** Half the synth rate: every cue stays well under it, and the files are half the size. */
const RATE = SAMPLE_RATE / 2;
/** Silence after a step's end, so the overtime chime is inside the same file. */
export const MEDIA_TAIL_SECONDS = 300;
/** Chrome shows a tile only for media of 5 seconds or more. */
const SILENT_LOOP_SECONDS = 10;
const ACTIONS = ["play", "pause", "nexttrack"] as const;
/** Peak of the loudest tick, as a share of full scale. */
const LOUDEST_TICK = 0.08;

/**
 * Phones can stop audio that is completely silent, so the step ticks once a second.
 * Level 0..10 runs -60 dB to -20 dB at the middle, then up to 0 dB.
 */
export function tickAmplitude(level: number) {
  const decibels = level <= 5 ? -60 + 8 * level : -20 + 4 * (level - 5);
  return LOUDEST_TICK * 10 ** (decibels / 20);
}

export function isMediaPlayerSupported(): boolean {
  if (typeof navigator === "undefined" || !("mediaSession" in navigator)) return false;
  return typeof (globalThis as { MediaMetadata?: unknown }).MediaMetadata === "function";
}

/** A mono 16-bit WAV of silence with a tick each second (if any) and cues written over it. */
function buildWav(
  seconds: number,
  cues: { cue: string; atSeconds: number }[],
  isChristmas: boolean,
  tick = 0
) {
  const samples = Math.round(seconds * RATE);
  const bytes = new Uint8Array(44 + samples * 2);
  const view = new DataView(bytes.buffer);
  const ascii = (offset: number, text: string) => {
    for (let i = 0; i < text.length; i++) view.setUint8(offset + i, text.charCodeAt(i));
  };
  ascii(0, "RIFF");
  view.setUint32(4, 36 + samples * 2, true);
  ascii(8, "WAVE");
  ascii(12, "fmt ");
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, 1, true);
  view.setUint32(24, RATE, true);
  view.setUint32(28, RATE * 2, true);
  view.setUint16(32, 2, true);
  view.setUint16(34, 16, true);
  ascii(36, "data");
  view.setUint32(40, samples * 2, true);

  if (tick > 0) {
    const length = Math.round(RATE * 0.015);
    for (let second = 0; second < Math.floor(seconds); second++) {
      for (let i = 0; i < length; i++) {
        const value = tick * Math.exp((-6 * i) / length) * Math.sin((2 * Math.PI * 1000 * i) / RATE);
        view.setInt16(44 + (second * RATE + i) * 2, Math.round(value * 0x7fff), true);
      }
    }
  }

  for (const { cue, atSeconds } of cues) {
    const pcm = synthesizeCuePcm(cue, isChristmas);
    const start = Math.round(atSeconds * RATE);
    for (let i = 0; i < Math.floor(pcm.length / 2) && start + i < samples; i++) {
      const value = ((pcm[i * 2] ?? 0) + (pcm[i * 2 + 1] ?? 0)) / 2;
      view.setInt16(44 + (start + i) * 2, Math.round(value * 0x7fff), true);
    }
  }
  return bytes;
}

export interface StepWavInput {
  /** Chime at the start, or null when the step is already under way. */
  leadCue: string | null;
  /** Until the step's time is up; zero or less once it has passed. */
  remainingSeconds: number;
  chimes: boolean;
  isChristmas: boolean;
  tickLevel: number;
}

export function buildStepWav({ leadCue, remainingSeconds, chimes, isChristmas, tickLevel }: StepWavInput) {
  const remaining = Math.max(0, Math.ceil(remainingSeconds));
  const cues: { cue: string; atSeconds: number }[] = [];
  if (chimes && leadCue) cues.push({ cue: leadCue, atSeconds: 0 });
  if (chimes && remaining > 0) cues.push({ cue: "overtime", atSeconds: remaining });
  return buildWav(remaining + MEDIA_TAIL_SECONDS, cues, isChristmas, tickAmplitude(tickLevel));
}

export interface MediaAudio {
  src: string;
  loop: boolean;
  paused: boolean;
  onended: ((this: never, event: Event) => unknown) | null | (() => void);
  ontimeupdate: ((this: never, event: Event) => unknown) | null | (() => void);
  play(): Promise<void>;
  pause(): void;
  load(): void;
  removeAttribute(name: string): void;
}

export interface MediaStepPlayerDeps {
  audio: MediaAudio;
  session: MediaSession;
  createUrl(bytes: Uint8Array): string;
  revokeUrl(url: string): void;
  onTogglePause(): void;
  onNext(): void;
}

export interface MediaStepOptions {
  chimes: boolean;
  isChristmas: boolean;
  tickLevel: number;
}

export function createMediaStepPlayer(deps: MediaStepPlayerDeps) {
  const { audio, session } = deps;
  let state: ActiveTimerState | null = null;
  let options: MediaStepOptions = { chimes: true, isChristmas: false, tickLevel: 5 };
  let url: string | null = null;
  /** What the loaded audio was made for. */
  let trackKey: string | null = null;
  let stepKey: string | null = null;
  let segmentId: string | null = null;
  let shownOvertime = false;
  let active = false;

  const segmentOf = (s: ActiveTimerState) => s.routineSnapshot.segments[s.currentSegmentIndex];

  const retry = () => {
    window.removeEventListener("click", retry, true);
    if (active && state?.status !== "paused") start();
  };

  function start() {
    // Browsers refuse to start audio before the first tap: try again at the next one.
    void audio.play().catch(() => {
      if (active) window.addEventListener("click", retry, true);
    });
  }

  function load(bytes: Uint8Array, loop: boolean) {
    if (url) deps.revokeUrl(url);
    url = deps.createUrl(bytes);
    audio.src = url;
    audio.loop = loop;
  }

  function describe() {
    if (!state) return;
    const segment = segmentOf(state);
    const notification = buildCurrentStepNotification(state);
    if (!segment || !notification) return;
    const step = state.childName === "Kiddo" ? segment.title : `${state.childName} · ${segment.title}`;
    shownOvertime = state.status === "running" && state.segmentEndEpochMillis <= Date.now();
    const suffix =
      state.status === "paused" ? " paused" : shownOvertime ? " is taking extra time" : "";
    session.metadata = new MediaMetadata({
      title: step + suffix,
      artist: notification.body,
      album: "Rootines",
      artwork: [{ src: "/icons/icon-512.png", sizes: "512x512", type: "image/png" }]
    });
  }

  function showProgress() {
    if (!state || state.totalMillisInSegment <= 0) return;
    const duration = state.totalMillisInSegment / 1000;
    const left =
      state.status === "paused"
        ? state.pausedRemainingMillis
        : state.segmentEndEpochMillis - Date.now();
    const position = Math.min(duration, Math.max(0, duration - Math.max(0, left) / 1000));
    try {
      session.setPositionState({ duration, position: Math.round(position), playbackRate: 1 });
    } catch {
      // Progress is optional.
    }
  }

  /** Loads the current step's audio from this moment and plays it. */
  function playStep(leadCue: string | null) {
    if (!state) return;
    const remainingSeconds = (state.segmentEndEpochMillis - Date.now()) / 1000;
    load(buildStepWav({ leadCue, remainingSeconds, ...options }), false);
    // When the file runs out, keep the tile with ticks alone, so that no chime repeats
    audio.onended = () => {
      load(buildWav(SILENT_LOOP_SECONDS, [], false, tickAmplitude(options.tickLevel)), true);
      start();
    };
    audio.ontimeupdate = () => {
      if (state?.status === "running" && !shownOvertime && Date.now() >= state.segmentEndEpochMillis) {
        describe();
      }
    };
    start();
    session.playbackState = "playing";
    showProgress();
  }

  function setHandlers() {
    const handlers = {
      play: () => {
        if (state?.status === "paused") deps.onTogglePause();
        // Another app took the audio: bring the sound back, in step with the clock
        else playStep(null);
      },
      pause: () => {
        if (state?.status === "running") deps.onTogglePause();
      },
      nexttrack: () => deps.onNext()
    };
    for (const action of ACTIONS) session.setActionHandler(action, handlers[action]);
  }

  function stop() {
    if (!active) return;
    active = false;
    state = null;
    trackKey = stepKey = segmentId = null;
    window.removeEventListener("click", retry, true);
    audio.onended = null;
    audio.ontimeupdate = null;
    audio.pause();
    audio.removeAttribute("src");
    audio.load();
    if (url) deps.revokeUrl(url);
    url = null;
    session.metadata = null;
    session.playbackState = "none";
    for (const action of ACTIONS) session.setActionHandler(action, null);
  }

  function finish(finished: ActiveTimerState) {
    const key = `${finished.runId}|finished`;
    if (!active || trackKey === key) return;
    if (!options.chimes) return stop();
    trackKey = key;
    state = null;
    const cue = finished.finishedOnTime ? "celebration" : "celebrationLate";
    load(buildWav(synthesizeCuePcm(cue, options.isChristmas).length / SAMPLE_RATE, [{ cue, atSeconds: 0 }], options.isChristmas), false);
    audio.ontimeupdate = null;
    audio.onended = stop;
    start();
  }

  function sync(next: ActiveTimerState | null, nextOptions: MediaStepOptions) {
    const optionsChanged =
      options.chimes !== nextOptions.chimes ||
      options.isChristmas !== nextOptions.isChristmas ||
      options.tickLevel !== nextOptions.tickLevel;
    options = nextOptions;
    if (!next) return stop();
    if (next.status === "finished") return finish(next);
    const segment = segmentOf(next);
    if (!segment) return stop();

    state = next;
    const nextStepKey = `${next.runId}|${segment.segmentId}`;
    if (next.status === "paused") {
      // Nothing was playing (the app was reopened paused): no tile until it resumes
      if (!active) return;
      trackKey = null;
      window.removeEventListener("click", retry, true);
      audio.pause();
      session.playbackState = "paused";
      describe();
      showProgress();
      return;
    }

    const key = `${nextStepKey}|${next.segmentEndEpochMillis}`;
    if (key === trackKey && !optionsChanged) {
      describe();
      return;
    }
    const elapsed = next.totalMillisInSegment - (next.segmentEndEpochMillis - Date.now());
    const chime = nextStepKey !== stepKey && (stepKey !== null || elapsed < 3000);
    const justCompleted = segmentId !== null && next.completedSegmentIds.includes(segmentId);
    const leadCue = !chime ? null : justCompleted ? "starPop" : segment.soundCue || "chime";

    if (!active) {
      active = true;
      setHandlers();
    }
    trackKey = key;
    stepKey = nextStepKey;
    segmentId = segment.segmentId;
    describe();
    playStep(leadCue);
  }

  return { sync, stop };
}
