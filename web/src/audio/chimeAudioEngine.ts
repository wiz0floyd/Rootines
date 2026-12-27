export type SoundCueKey =
  | "chime"
  | "bubbles"
  | "twinkle"
  | "lullaby"
  | "fanfare"
  | "starPop"
  | "warning30s"
  | "overtime"
  | "celebration"
  | "celebrationLate"
  | "sleighBellPreview";

export interface SoundCueOption {
  readonly key: SoundCueKey;
  readonly label: string;
}

export const SOUND_CUE_OPTIONS: readonly SoundCueOption[] = [
  { key: "chime", label: "Marimba Chime" },
  { key: "bubbles", label: "Happy Bubbles" },
  { key: "twinkle", label: "Star Twinkle" },
  { key: "lullaby", label: "Bedtime Lullaby" },
  { key: "fanfare", label: "Sunny Fanfare" }
] as const;

export const SAMPLE_RATE = 22050;

interface SynthNote {
  readonly frequencyHz: number;
  readonly startMs: number;
  readonly durationMs: number;
  readonly gain: number;
  readonly isSleighBell?: boolean;
}

interface AudioBufferLike {
  getChannelData(channel: number): Float32Array;
  copyToChannel?(source: Float32Array<ArrayBuffer>, channelNumber: number): void;
}

interface AudioBufferSourceNodeLike {
  buffer: AudioBufferLike | null;
  connect(destination: unknown): void;
  start(when?: number): void;
  stop?(when?: number): void;
}

interface AudioContextLike {
  state: string;
  sampleRate?: number;
  destination: unknown;
  resume(): Promise<void>;
  createBuffer(numberOfChannels: number, length: number, sampleRate: number): AudioBufferLike;
  createBufferSource(): AudioBufferSourceNodeLike;
}

interface HtmlAudioLike {
  preload?: string;
  currentTime?: number;
  onended: (() => void) | null;
  onerror: (() => void) | null;
  play(): Promise<void> | void;
  pause(): void;
}

type AudioContextCtor = new () => AudioContextLike;
type HtmlAudioCtor = new (src: string) => HtmlAudioLike;

let cachedAudioContext: AudioContextLike | null = null;
let activeSourceNode: AudioBufferSourceNodeLike | null = null;
let activeHtmlAudio: HtmlAudioLike | null = null;
let activeHtmlAudioUrl: string | null = null;

function getAudioContextConstructor(): AudioContextCtor | null {
  const scope = globalThis as {
    AudioContext?: AudioContextCtor;
    webkitAudioContext?: AudioContextCtor;
  };
  const ctor = scope.AudioContext ?? scope.webkitAudioContext;
  return typeof ctor === "function" ? ctor : null;
}

/**
 * On iOS 17+ Safari and Home Screen PWAs, navigator.audioSession defaults to
 * "ambient", which is silenced whenever the physical ringer/mute switch is on.
 * Setting type = "playback" routes chimes to the media playback channel.
 */
function configurePlaybackAudioSession(): void {
  try {
    const nav = globalThis.navigator as
      | (Navigator & { audioSession?: { type?: string } })
      | undefined;
    if (nav?.audioSession && nav.audioSession.type !== "playback") {
      nav.audioSession.type = "playback";
    }
  } catch {
    // Ignore unsupported or read-only audioSession implementations.
  }
}

function stopActivePlayback(): void {
  if (activeSourceNode) {
    try {
      activeSourceNode.stop?.(0);
    } catch {
      // Ignore already-stopped source node
    }
    activeSourceNode = null;
  }
  if (activeHtmlAudio) {
    try {
      activeHtmlAudio.onended = null;
      activeHtmlAudio.onerror = null;
      activeHtmlAudio.pause();
    } catch {
      // Ignore already-stopped HTMLAudioElement
    }
    activeHtmlAudio = null;
  }
  if (activeHtmlAudioUrl) {
    try {
      if (activeHtmlAudioUrl.startsWith("blob:")) {
        URL.revokeObjectURL(activeHtmlAudioUrl);
      }
    } catch {
      // Ignore URL cleanup errors
    }
    activeHtmlAudioUrl = null;
  }
}

/**
 * Encodes normalized mono Float32 PCM samples into a 16-bit little-endian
 * RIFF/WAVE byte buffer for HTMLAudioElement fallback playback on iOS Safari.
 */
export function encodePcmToWavBytes(
  pcm: Float32Array,
  sampleRate = SAMPLE_RATE
): Uint8Array {
  const dataByteLength = pcm.length * 2;
  const buffer = new ArrayBuffer(44 + dataByteLength);
  const view = new DataView(buffer);

  const writeAscii = (offset: number, text: string) => {
    for (let i = 0; i < text.length; i++) {
      view.setUint8(offset + i, text.charCodeAt(i));
    }
  };

  writeAscii(0, "RIFF");
  view.setUint32(4, 36 + dataByteLength, true);
  writeAscii(8, "WAVE");
  writeAscii(12, "fmt ");
  view.setUint32(16, 16, true); // PCM chunk size
  view.setUint16(20, 1, true); // PCM format
  view.setUint16(22, 1, true); // mono
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * 2, true); // byte rate
  view.setUint16(32, 2, true); // block align
  view.setUint16(34, 16, true); // bits per sample
  writeAscii(36, "data");
  view.setUint32(40, dataByteLength, true);

  let offset = 44;
  for (let i = 0; i < pcm.length; i++) {
    const clamped = Math.max(-1, Math.min(1, pcm[i] ?? 0));
    const int16 = clamped < 0 ? Math.round(clamped * 0x8000) : Math.round(clamped * 0x7fff);
    view.setInt16(offset, int16, true);
    offset += 2;
  }

  return new Uint8Array(buffer);
}

function wavBytesToSrc(wavBytes: Uint8Array): string {
  if (typeof Blob === "function" && typeof URL !== "undefined" && typeof URL.createObjectURL === "function") {
    const copy = new Uint8Array(wavBytes.byteLength);
    copy.set(wavBytes);
    return URL.createObjectURL(new Blob([copy], { type: "audio/wav" }));
  }
  let binary = "";
  const chunkSize = 0x8000;
  for (let i = 0; i < wavBytes.length; i += chunkSize) {
    const slice = wavBytes.subarray(i, i + chunkSize);
    binary += String.fromCharCode(...slice);
  }
  return `data:audio/wav;base64,${btoa(binary)}`;
}

async function playPcmViaHtmlAudio(pcm: Float32Array): Promise<boolean> {
  const AudioCtor = (globalThis as { Audio?: HtmlAudioCtor }).Audio;
  if (typeof AudioCtor !== "function") return false;

  try {
    configurePlaybackAudioSession();
    stopActivePlayback();
    const wavBytes = encodePcmToWavBytes(pcm, SAMPLE_RATE);
    const src = wavBytesToSrc(wavBytes);
    const audio = new AudioCtor(src);
    audio.preload = "auto";
    activeHtmlAudio = audio;
    activeHtmlAudioUrl = src;

    const cleanup = () => {
      if (activeHtmlAudio === audio) {
        activeHtmlAudio = null;
      }
      if (activeHtmlAudioUrl === src) {
        if (src.startsWith("blob:")) {
          try {
            URL.revokeObjectURL(src);
          } catch {
            // Ignore cleanup failure
          }
        }
        activeHtmlAudioUrl = null;
      }
    };
    audio.onended = cleanup;
    audio.onerror = cleanup;

    const playResult = audio.play();
    if (!playResult || typeof (playResult as Promise<void>).then !== "function") {
      cleanup();
      return false;
    }
    await playResult;
    return true;
  } catch {
    stopActivePlayback();
    return false;
  }
}

function buildCueNotes(cue: string, isChristmas: boolean): SynthNote[] {
  switch (cue) {
    case "bubbles": {
      const base: SynthNote[] = [
        { frequencyHz: 440.0, startMs: 0, durationMs: 140, gain: 0.38 },
        { frequencyHz: 587.33, startMs: 85, durationMs: 160, gain: 0.4 },
        { frequencyHz: 783.99, startMs: 170, durationMs: 200, gain: 0.42 },
        { frequencyHz: 1046.5, startMs: 260, durationMs: 280, gain: 0.38 }
      ];
      return isChristmas
        ? [
            ...base,
            { frequencyHz: 2093.0, startMs: 120, durationMs: 140, gain: 0.14, isSleighBell: true },
            { frequencyHz: 2637.02, startMs: 230, durationMs: 170, gain: 0.14, isSleighBell: true }
          ]
        : base;
    }

    case "twinkle": {
      const base: SynthNote[] = [
        { frequencyHz: 783.99, startMs: 0, durationMs: 220, gain: 0.36 },
        { frequencyHz: 1046.5, startMs: 95, durationMs: 260, gain: 0.38 },
        { frequencyHz: 1318.51, startMs: 190, durationMs: 420, gain: 0.35 }
      ];
      return isChristmas
        ? [
            ...base,
            { frequencyHz: 2349.32, startMs: 110, durationMs: 150, gain: 0.15, isSleighBell: true },
            { frequencyHz: 3135.96, startMs: 220, durationMs: 190, gain: 0.15, isSleighBell: true }
          ]
        : base;
    }

    case "fanfare": {
      const base: SynthNote[] = [
        { frequencyHz: 523.25, startMs: 0, durationMs: 180, gain: 0.42 },
        { frequencyHz: 659.25, startMs: 120, durationMs: 180, gain: 0.42 },
        { frequencyHz: 783.99, startMs: 240, durationMs: 180, gain: 0.44 },
        { frequencyHz: 1046.5, startMs: 360, durationMs: 480, gain: 0.48 }
      ];
      return isChristmas
        ? [
            ...base,
            { frequencyHz: 2637.02, startMs: 140, durationMs: 140, gain: 0.16, isSleighBell: true },
            { frequencyHz: 3135.96, startMs: 280, durationMs: 180, gain: 0.17, isSleighBell: true },
            { frequencyHz: 3520.0, startMs: 380, durationMs: 240, gain: 0.16, isSleighBell: true }
          ]
        : base;
    }

    case "starPop": {
      if (isChristmas) {
        return [
          { frequencyHz: 659.25, startMs: 0, durationMs: 140, gain: 0.4 },
          { frequencyHz: 659.25, startMs: 110, durationMs: 140, gain: 0.4 },
          { frequencyHz: 783.99, startMs: 220, durationMs: 200, gain: 0.44 },
          { frequencyHz: 1046.5, startMs: 330, durationMs: 380, gain: 0.44 },
          { frequencyHz: 2349.32, startMs: 0, durationMs: 120, gain: 0.17, isSleighBell: true },
          { frequencyHz: 2637.02, startMs: 110, durationMs: 130, gain: 0.18, isSleighBell: true },
          { frequencyHz: 3135.96, startMs: 220, durationMs: 190, gain: 0.18, isSleighBell: true },
          { frequencyHz: 3520.0, startMs: 330, durationMs: 260, gain: 0.16, isSleighBell: true }
        ];
      }
      return [
        { frequencyHz: 587.33, startMs: 0, durationMs: 150, gain: 0.4 },
        { frequencyHz: 783.99, startMs: 95, durationMs: 170, gain: 0.42 },
        { frequencyHz: 987.77, startMs: 190, durationMs: 200, gain: 0.44 },
        { frequencyHz: 1174.66, startMs: 290, durationMs: 380, gain: 0.42 }
      ];
    }

    case "overtime": {
      const base: SynthNote[] = [
        { frequencyHz: 587.33, startMs: 0, durationMs: 260, gain: 0.34 },
        { frequencyHz: 440.0, startMs: 170, durationMs: 380, gain: 0.34 }
      ];
      return isChristmas
        ? [
            ...base,
            { frequencyHz: 2349.32, startMs: 170, durationMs: 180, gain: 0.11, isSleighBell: true }
          ]
        : base;
    }

    case "celebration": {
      if (isChristmas) {
        return [
          { frequencyHz: 659.25, startMs: 0, durationMs: 150, gain: 0.42 },
          { frequencyHz: 659.25, startMs: 140, durationMs: 150, gain: 0.42 },
          { frequencyHz: 659.25, startMs: 280, durationMs: 260, gain: 0.44 },
          { frequencyHz: 659.25, startMs: 510, durationMs: 150, gain: 0.42 },
          { frequencyHz: 783.99, startMs: 650, durationMs: 170, gain: 0.44 },
          { frequencyHz: 523.25, startMs: 810, durationMs: 170, gain: 0.42 },
          { frequencyHz: 587.33, startMs: 960, durationMs: 170, gain: 0.42 },
          { frequencyHz: 659.25, startMs: 1120, durationMs: 520, gain: 0.48 },
          { frequencyHz: 1046.5, startMs: 1120, durationMs: 520, gain: 0.34 },
          { frequencyHz: 2637.02, startMs: 0, durationMs: 130, gain: 0.17, isSleighBell: true },
          { frequencyHz: 2637.02, startMs: 140, durationMs: 130, gain: 0.17, isSleighBell: true },
          { frequencyHz: 3135.96, startMs: 280, durationMs: 200, gain: 0.2, isSleighBell: true },
          { frequencyHz: 2637.02, startMs: 510, durationMs: 130, gain: 0.17, isSleighBell: true },
          { frequencyHz: 3135.96, startMs: 650, durationMs: 150, gain: 0.18, isSleighBell: true },
          { frequencyHz: 3520.0, startMs: 1120, durationMs: 340, gain: 0.2, isSleighBell: true }
        ];
      }
      return [
        { frequencyHz: 523.25, startMs: 0, durationMs: 180, gain: 0.42 },
        { frequencyHz: 659.25, startMs: 130, durationMs: 180, gain: 0.42 },
        { frequencyHz: 783.99, startMs: 260, durationMs: 180, gain: 0.44 },
        { frequencyHz: 1046.5, startMs: 390, durationMs: 220, gain: 0.46 },
        { frequencyHz: 987.77, startMs: 560, durationMs: 180, gain: 0.42 },
        { frequencyHz: 1046.5, startMs: 700, durationMs: 620, gain: 0.48 },
        { frequencyHz: 1318.51, startMs: 700, durationMs: 620, gain: 0.3 }
      ];
    }

    case "warning30s":
      return [
        { frequencyHz: 659.25, startMs: 0, durationMs: 160, gain: 0.34 },
        { frequencyHz: 783.99, startMs: 130, durationMs: 220, gain: 0.34 }
      ];

    case "celebrationLate":
      return [
        { frequencyHz: 440.0, startMs: 0, durationMs: 200, gain: 0.38 },
        { frequencyHz: 523.25, startMs: 150, durationMs: 220, gain: 0.4 },
        { frequencyHz: 659.25, startMs: 310, durationMs: 420, gain: 0.42 }
      ];

    case "sleighBellPreview":
      return [
        { frequencyHz: 2349.32, startMs: 0, durationMs: 140, gain: 0.18, isSleighBell: true },
        { frequencyHz: 2637.02, startMs: 110, durationMs: 150, gain: 0.2, isSleighBell: true },
        { frequencyHz: 3135.96, startMs: 220, durationMs: 240, gain: 0.2, isSleighBell: true }
      ];

    case "lullaby":
      // Bedtime bells stay intentionally serene without sleigh-bell overtones.
      return [
        { frequencyHz: 392.0, startMs: 0, durationMs: 420, gain: 0.34 },
        { frequencyHz: 493.88, startMs: 220, durationMs: 440, gain: 0.34 },
        { frequencyHz: 587.33, startMs: 440, durationMs: 560, gain: 0.32 }
      ];

    case "chime":
    default: {
      const base: SynthNote[] = [
        { frequencyHz: 523.25, startMs: 0, durationMs: 260, gain: 0.42 },
        { frequencyHz: 659.25, startMs: 110, durationMs: 300, gain: 0.44 },
        { frequencyHz: 783.99, startMs: 220, durationMs: 420, gain: 0.45 }
      ];
      return isChristmas
        ? [
            ...base,
            { frequencyHz: 2093.0, startMs: 120, durationMs: 140, gain: 0.14, isSleighBell: true },
            { frequencyHz: 2637.02, startMs: 230, durationMs: 170, gain: 0.14, isSleighBell: true }
          ]
        : base;
    }
  }
}

/**
 * Pure warm marimba + optional Christmas sleigh-bell PCM synthesizer.
 * Returns normalized mono samples clamped within [-0.95, 0.95] at SAMPLE_RATE (22,050 Hz).
 */
export function synthesizeCuePcm(cue: string, isChristmas = false): Float32Array {
  const notes = buildCueNotes(cue, isChristmas);
  const totalMs = notes.reduce((max, note) => Math.max(max, note.startMs + note.durationMs), 400);
  const totalSamples = Math.floor(((totalMs + 40) * SAMPLE_RATE) / 1000);
  const mix = new Float64Array(totalSamples);

  for (const note of notes) {
    const startSample = Math.floor((note.startMs * SAMPLE_RATE) / 1000);
    const durSamples = Math.floor((note.durationMs * SAMPLE_RATE) / 1000);
    for (let i = 0; i < durSamples; i++) {
      const idx = startSample + i;
      if (idx >= totalSamples) break;
      const t = i / SAMPLE_RATE;

      let wave: number;
      if (note.isSleighBell) {
        const attack = Math.min(i / (SAMPLE_RATE * 0.004), 1.0);
        const decay = Math.exp(-t * 14.5);
        const shimmer = 0.72 + 0.28 * Math.sin(2 * Math.PI * 32.0 * t);
        const partials =
          Math.sin(2 * Math.PI * note.frequencyHz * t) +
          0.65 * Math.sin(2 * Math.PI * (note.frequencyHz * 1.498) * t) +
          0.45 * Math.sin(2 * Math.PI * (note.frequencyHz * 2.13) * t) +
          0.28 * Math.sin(2 * Math.PI * (note.frequencyHz * 2.76) * t);
        wave = partials * shimmer * attack * decay * note.gain * 0.48;
      } else {
        const attack = Math.min(i / (SAMPLE_RATE * 0.012), 1.0);
        const decay = Math.exp(-t * 6.5);
        const tone =
          Math.sin(2 * Math.PI * note.frequencyHz * t) +
          0.28 * Math.sin(2 * Math.PI * note.frequencyHz * 2.0 * t) * Math.exp(-t * 10.0) +
          0.1 * Math.sin(2 * Math.PI * note.frequencyHz * 3.0 * t) * Math.exp(-t * 15.0);
        wave = tone * attack * decay * note.gain;
      }

      mix[idx] = (mix[idx] ?? 0) + wave;
    }
  }

  const pcm = new Float32Array(totalSamples);
  for (let i = 0; i < totalSamples; i++) {
    const sample = mix[i] ?? 0;
    pcm[i] = Number.isFinite(sample) ? Math.max(-0.95, Math.min(0.95, sample)) : 0;
  }
  return pcm;
}

function startBufferOnContext(ctx: AudioContextLike, pcm: Float32Array): void {
  stopActivePlayback();
  const buffer = ctx.createBuffer(1, pcm.length, SAMPLE_RATE);
  buffer.getChannelData(0).set(pcm);

  const source = ctx.createBufferSource();
  source.buffer = buffer;
  source.connect(ctx.destination);
  activeSourceNode = source;
  source.start(0);
}

export async function unlockAudioContext(options?: { primeSilentBuffer?: boolean }): Promise<boolean> {
  configurePlaybackAudioSession();
  const Ctor = getAudioContextConstructor();
  if (!Ctor) return false;

  try {
    if (!cachedAudioContext || cachedAudioContext.state === "closed") {
      cachedAudioContext = new Ctor();
    }
    // Handle both standard "suspended" and Apple iOS Safari "interrupted" states.
    if (cachedAudioContext.state !== "running") {
      if (options?.primeSilentBuffer) {
        try {
          const silent = cachedAudioContext.createBuffer(1, 1, SAMPLE_RATE);
          const source = cachedAudioContext.createBufferSource();
          source.buffer = silent;
          source.connect(cachedAudioContext.destination);
          source.start(0);
        } catch {
          // Non-fatal; resume() still attempts unlock.
        }
      }
      await cachedAudioContext.resume();
    }
    return cachedAudioContext.state === "running";
  } catch {
    return false;
  }
}

/**
 * Installs persistent user-gesture listeners for iOS Safari & Home Screen PWAs.
 * Unlike a one-shot pointerdown listener (which WebKit ignores for audio unlock),
 * listening on touchend/click/keydown/pointerdown unlocks on first valid tap and
 * automatically recovers if iOS interrupts the AudioContext after backgrounding.
 */
export function installAudioUnlockListeners(target: EventTarget): () => void {
  const events: readonly string[] = ["touchend", "click", "keydown", "pointerdown"];
  const handleGesture = () => {
    if (cachedAudioContext && cachedAudioContext.state === "running") {
      configurePlaybackAudioSession();
      return;
    }
    void unlockAudioContext({ primeSilentBuffer: true });
  };

  for (const eventName of events) {
    target.addEventListener(eventName, handleGesture, { passive: true, capture: true });
  }

  return () => {
    for (const eventName of events) {
      target.removeEventListener(eventName, handleGesture, { capture: true });
    }
  };
}

export async function playCue(
  cue: string,
  options?: { isChristmas?: boolean; enabled?: boolean }
): Promise<boolean> {
  if (options?.enabled === false) return false;

  configurePlaybackAudioSession();
  const pcm = synthesizeCuePcm(cue, options?.isChristmas ?? false);

  try {
    // Fast synchronous path when AudioContext is already running: preserves
    // iOS Safari user-gesture activation without yielding to a microtask.
    if (cachedAudioContext && cachedAudioContext.state === "running") {
      startBufferOnContext(cachedAudioContext, pcm);
      return true;
    }

    const unlocked = await unlockAudioContext();
    if (unlocked && cachedAudioContext && cachedAudioContext.state === "running") {
      startBufferOnContext(cachedAudioContext, pcm);
      return true;
    }
  } catch {
    // Fall through to HTMLAudioElement WAV fallback.
  }

  return playPcmViaHtmlAudio(pcm);
}

export function resetAudioContextForTests(): void {
  stopActivePlayback();
  cachedAudioContext = null;
}
