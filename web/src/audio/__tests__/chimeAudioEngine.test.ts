import { afterEach, describe, expect, it, vi } from "vitest";
import {
  SAMPLE_RATE,
  SOUND_CUE_OPTIONS,
  encodePcmToWavBytes,
  installAudioUnlockListeners,
  playCue,
  resetAudioContextForTests,
  synthesizeCuePcm,
  unlockAudioContext,
  type SoundCueKey
} from "../chimeAudioEngine";

const ALL_CUES: readonly SoundCueKey[] = [
  "chime",
  "bubbles",
  "twinkle",
  "fanfare",
  "starPop",
  "overtime",
  "celebration"
];

function rms(samples: Float32Array): number {
  let sumSq = 0;
  for (let i = 0; i < samples.length; i++) {
    const v = samples[i] ?? 0;
    sumSq += v * v;
  }
  return Math.sqrt(sumSq / Math.max(samples.length, 1));
}

function samplesEqual(a: Float32Array, b: Float32Array): boolean {
  if (a.length !== b.length) return false;
  for (let i = 0; i < a.length; i++) {
    if (Math.abs((a[i] ?? 0) - (b[i] ?? 0)) > 1e-6) return false;
  }
  return true;
}

describe("chimeAudioEngine", () => {
  const originalAudioContext = (globalThis as { AudioContext?: unknown }).AudioContext;
  const originalWebkitAudioContext = (globalThis as { webkitAudioContext?: unknown })
    .webkitAudioContext;
  const originalAudio = (globalThis as { Audio?: unknown }).Audio;
  const originalAudioSession = (navigator as { audioSession?: unknown }).audioSession;

  afterEach(() => {
    resetAudioContextForTests();
    if (originalAudioContext === undefined) {
      delete (globalThis as { AudioContext?: unknown }).AudioContext;
    } else {
      (globalThis as { AudioContext?: unknown }).AudioContext = originalAudioContext;
    }
    if (originalWebkitAudioContext === undefined) {
      delete (globalThis as { webkitAudioContext?: unknown }).webkitAudioContext;
    } else {
      (globalThis as { webkitAudioContext?: unknown }).webkitAudioContext =
        originalWebkitAudioContext;
    }
    if (originalAudio === undefined) {
      delete (globalThis as { Audio?: unknown }).Audio;
    } else {
      (globalThis as { Audio?: unknown }).Audio = originalAudio;
    }
    if (originalAudioSession === undefined) {
      delete (navigator as { audioSession?: unknown }).audioSession;
    } else {
      Object.defineProperty(navigator, "audioSession", {
        value: originalAudioSession,
        configurable: true,
        writable: true
      });
    }
    vi.restoreAllMocks();
  });

  it("exposes SAMPLE_RATE = 22050 and core sound cue options", () => {
    expect(SAMPLE_RATE).toBe(22050);
    const keys = SOUND_CUE_OPTIONS.map((opt) => opt.key);
    expect(keys).toEqual(expect.arrayContaining(["chime", "bubbles", "twinkle", "fanfare"]));
    for (const opt of SOUND_CUE_OPTIONS) {
      expect(opt.label.trim().length).toBeGreaterThan(0);
    }
  });

  it("synthesizes bounded, non-silent, distinct PCM waveforms for every cue", () => {
    const rendered = new Map<string, Float32Array>();

    for (const cue of ALL_CUES) {
      const pcm = synthesizeCuePcm(cue, false);
      expect(pcm).toBeInstanceOf(Float32Array);
      expect(pcm.length).toBeGreaterThan(SAMPLE_RATE * 0.25);

      let maxAbs = 0;
      let allFinite = true;
      for (let i = 0; i < pcm.length; i++) {
        const sample = pcm[i] ?? 0;
        if (!Number.isFinite(sample)) {
          allFinite = false;
          break;
        }
        const abs = Math.abs(sample);
        if (abs > maxAbs) maxAbs = abs;
      }

      expect(allFinite).toBe(true);
      expect(maxAbs).toBeLessThanOrEqual(1);
      expect(maxAbs).toBeGreaterThan(0.05);
      expect(rms(pcm)).toBeGreaterThan(0.01);
      rendered.set(cue, pcm);
    }

    // Ensure every cue has a distinct acoustic signature
    for (let i = 0; i < ALL_CUES.length; i++) {
      for (let j = i + 1; j < ALL_CUES.length; j++) {
        const a = rendered.get(ALL_CUES[i]!)!;
        const b = rendered.get(ALL_CUES[j]!)!;
        expect(samplesEqual(a, b)).toBe(false);
      }
    }
  });

  it("falls back cleanly for unknown cues and keeps lullaby calm without sleigh bells", () => {
    const fallback = synthesizeCuePcm("unknown_cue", false);
    const chime = synthesizeCuePcm("chime", false);
    expect(samplesEqual(fallback, chime)).toBe(true);

    const lullabyPlain = synthesizeCuePcm("lullaby", false);
    const lullabyXmas = synthesizeCuePcm("lullaby", true);
    expect(rms(lullabyPlain)).toBeGreaterThan(0.01);
    expect(samplesEqual(lullabyPlain, lullabyXmas)).toBe(true);
  });

  it("adds distinct Christmas sleigh-bell overtones when isChristmas is true", () => {
    for (const cue of ALL_CUES) {
      const regular = synthesizeCuePcm(cue, false);
      const christmas = synthesizeCuePcm(cue, true);
      expect(samplesEqual(regular, christmas)).toBe(false);

      // Verify bounded output with sleigh bells layered
      let maxAbs = 0;
      let allFinite = true;
      for (let i = 0; i < christmas.length; i++) {
        const sample = christmas[i] ?? 0;
        if (!Number.isFinite(sample)) {
          allFinite = false;
          break;
        }
        const abs = Math.abs(sample);
        if (abs > maxAbs) maxAbs = abs;
      }
      expect(allFinite).toBe(true);
      expect(maxAbs).toBeLessThanOrEqual(1);
    }
  });

  it("returns false silently when AudioContext is unavailable or blocked", async () => {
    delete (globalThis as { AudioContext?: unknown }).AudioContext;
    delete (globalThis as { webkitAudioContext?: unknown }).webkitAudioContext;

    await expect(unlockAudioContext()).resolves.toBe(false);
    await expect(playCue("chime")).resolves.toBe(false);
  });

  it("skips playback when enabled is false without creating an AudioContext", async () => {
    const ctorSpy = vi.fn();
    (globalThis as { AudioContext?: unknown }).AudioContext = ctorSpy;

    const played = await playCue("fanfare", { enabled: false, isChristmas: true });
    expect(played).toBe(false);
    expect(ctorSpy).not.toHaveBeenCalled();
  });

  it("resumes suspended AudioContext, copies PCM into AudioBuffer, and plays via BufferSource", async () => {
    const copiedChannels: Float32Array[] = [];
    const startSpy = vi.fn();
    const connectSpy = vi.fn();
    const resumeSpy = vi.fn().mockImplementation(async function (this: { state: string }) {
      this.state = "running";
    });

    class FakeAudioContext {
      state = "suspended";
      sampleRate = 44100;
      destination = { id: "dest" };
      resume = resumeSpy;
      createBuffer(_channels: number, length: number, sampleRate: number) {
        expect(sampleRate).toBe(SAMPLE_RATE);
        const channelData = new Float32Array(length);
        copiedChannels.push(channelData);
        return {
          duration: length / sampleRate,
          length,
          sampleRate,
          getChannelData: () => channelData,
          copyToChannel: (src: Float32Array) => {
            channelData.set(src);
          }
        };
      }
      createBufferSource() {
        return {
          buffer: null as unknown,
          connect: connectSpy,
          start: startSpy,
          onended: null as (() => void) | null
        };
      }
    }

    (globalThis as { AudioContext?: unknown }).AudioContext = FakeAudioContext;

    const played = await playCue("chime", { isChristmas: true, enabled: true });
    expect(played).toBe(true);
    expect(resumeSpy).toHaveBeenCalledTimes(1);
    expect(connectSpy).toHaveBeenCalledTimes(1);
    expect(startSpy).toHaveBeenCalledTimes(1);
    expect(copiedChannels.length).toBe(1);
    expect(samplesEqual(copiedChannels[0]!, synthesizeCuePcm("chime", true))).toBe(true);
  });

  it("never throws when AudioContext resume or playback throws", async () => {
    class ThrowingAudioContext {
      state = "suspended";
      destination = {};
      resume = vi.fn().mockRejectedValue(new Error("Autoplay blocked"));
      createBuffer() {
        throw new Error("boom");
      }
      createBufferSource() {
        throw new Error("boom");
      }
    }

    (globalThis as { AudioContext?: unknown }).AudioContext = ThrowingAudioContext;

    await expect(unlockAudioContext()).resolves.toBe(false);
    await expect(playCue("bubbles")).resolves.toBe(false);
  });

  it("exposes lullaby in SOUND_CUE_OPTIONS and synthesizes warning30s, celebrationLate, and sleighBellPreview", () => {
    const keys = SOUND_CUE_OPTIONS.map((opt) => opt.key);
    expect(keys).toContain("lullaby");

    const extraCues: readonly SoundCueKey[] = [
      "warning30s",
      "celebrationLate",
      "sleighBellPreview"
    ];
    for (const cue of extraCues) {
      const pcm = synthesizeCuePcm(cue, false);
      expect(pcm.length).toBeGreaterThan(SAMPLE_RATE * 0.2);
      expect(rms(pcm)).toBeGreaterThan(0.01);
    }
    expect(
      samplesEqual(synthesizeCuePcm("celebration", false), synthesizeCuePcm("celebrationLate", false))
    ).toBe(false);
  });

  it("stops prior overlapping BufferSource before starting a new cue", async () => {
    const stopSpies: Array<ReturnType<typeof vi.fn>> = [];

    class OverlapAudioContext {
      state = "running";
      sampleRate = 44100;
      destination = { id: "dest" };
      resume = vi.fn().mockResolvedValue(undefined);
      createBuffer(_channels: number, length: number, sampleRate: number) {
        const channelData = new Float32Array(length);
        return {
          duration: length / sampleRate,
          length,
          sampleRate,
          getChannelData: () => channelData,
          copyToChannel: (src: Float32Array) => {
            channelData.set(src);
          }
        };
      }
      createBufferSource() {
        const stop = vi.fn();
        stopSpies.push(stop);
        return {
          buffer: null as unknown,
          connect: vi.fn(),
          start: vi.fn(),
          stop,
          onended: null as (() => void) | null
        };
      }
    }

    (globalThis as { AudioContext?: unknown }).AudioContext = OverlapAudioContext;

    await playCue("chime");
    await playCue("fanfare");

    expect(stopSpies).toHaveLength(2);
    expect(stopSpies[0]).toHaveBeenCalledTimes(1);
    expect(stopSpies[1]).not.toHaveBeenCalled();
  });

  it("sets navigator.audioSession.type to playback on iOS Safari when available", async () => {
    const audioSession = { type: "ambient" };
    Object.defineProperty(navigator, "audioSession", {
      value: audioSession,
      configurable: true,
      writable: true
    });

    class RunningAudioContext {
      state = "running";
      sampleRate = 44100;
      destination = {};
      resume = vi.fn().mockResolvedValue(undefined);
      createBuffer(_channels: number, length: number, sampleRate: number) {
        const channelData = new Float32Array(length);
        return {
          duration: length / sampleRate,
          length,
          sampleRate,
          getChannelData: () => channelData
        };
      }
      createBufferSource() {
        return {
          buffer: null as unknown,
          connect: vi.fn(),
          start: vi.fn(),
          stop: vi.fn()
        };
      }
    }

    (globalThis as { AudioContext?: unknown }).AudioContext = RunningAudioContext;

    const played = await playCue("starPop");
    expect(played).toBe(true);
    expect(audioSession.type).toBe("playback");
  });

  it("resumes an iOS Safari 'interrupted' AudioContext before playing a chime", async () => {
    const startSpy = vi.fn();
    const resumeSpy = vi.fn().mockImplementation(async function (this: { state: string }) {
      this.state = "running";
    });

    class InterruptedAudioContext {
      state = "interrupted";
      sampleRate = 44100;
      destination = {};
      resume = resumeSpy;
      createBuffer(_channels: number, length: number, sampleRate: number) {
        const channelData = new Float32Array(length);
        return {
          duration: length / sampleRate,
          length,
          sampleRate,
          getChannelData: () => channelData
        };
      }
      createBufferSource() {
        return {
          buffer: null as unknown,
          connect: vi.fn(),
          start: startSpy,
          stop: vi.fn()
        };
      }
    }

    (globalThis as { AudioContext?: unknown }).AudioContext = InterruptedAudioContext;

    const played = await playCue("starPop");
    expect(played).toBe(true);
    expect(resumeSpy).toHaveBeenCalledTimes(1);
    // 1-sample silent unlock buffer + actual chime buffer (or at least the chime buffer)
    expect(startSpy).toHaveBeenCalled();
  });

  it("encodes valid 16-bit mono RIFF/WAVE bytes and falls back to HTMLAudioElement when Web Audio stays interrupted", async () => {
    const pcm = synthesizeCuePcm("starPop", false);
    const wav = encodePcmToWavBytes(pcm, SAMPLE_RATE);
    expect(String.fromCharCode(wav[0]!, wav[1]!, wav[2]!, wav[3]!)).toBe("RIFF");
    expect(String.fromCharCode(wav[8]!, wav[9]!, wav[10]!, wav[11]!)).toBe("WAVE");
    expect(wav.byteLength).toBe(44 + pcm.length * 2);

    class StuckInterruptedAudioContext {
      state = "interrupted";
      sampleRate = 44100;
      destination = {};
      resume = vi.fn().mockResolvedValue(undefined);
      createBuffer(_channels: number, length: number, sampleRate: number) {
        const channelData = new Float32Array(length);
        return {
          duration: length / sampleRate,
          length,
          sampleRate,
          getChannelData: () => channelData
        };
      }
      createBufferSource() {
        return {
          buffer: null as unknown,
          connect: vi.fn(),
          start: vi.fn(),
          stop: vi.fn()
        };
      }
    }

    const playSpies: Array<ReturnType<typeof vi.fn>> = [];
    const pauseSpies: Array<ReturnType<typeof vi.fn>> = [];
    const createdSrcs: string[] = [];

    class FakeHtmlAudio {
      src: string;
      preload = "";
      currentTime = 0;
      onended: (() => void) | null = null;
      onerror: (() => void) | null = null;
      play = vi.fn().mockResolvedValue(undefined);
      pause = vi.fn();
      constructor(src: string) {
        this.src = src;
        createdSrcs.push(src);
        playSpies.push(this.play);
        pauseSpies.push(this.pause);
      }
    }

    (globalThis as { AudioContext?: unknown }).AudioContext = StuckInterruptedAudioContext;
    (globalThis as { Audio?: unknown }).Audio = FakeHtmlAudio;

    const played1 = await playCue("starPop");
    const played2 = await playCue("celebration");

    expect(played1).toBe(true);
    expect(played2).toBe(true);
    expect(createdSrcs).toHaveLength(2);
    expect(createdSrcs[0]!.startsWith("blob:") || createdSrcs[0]!.startsWith("data:audio/wav;base64,")).toBe(true);
    expect(playSpies[0]).toHaveBeenCalledTimes(1);
    expect(pauseSpies[0]).toHaveBeenCalledTimes(1);
    expect(playSpies[1]).toHaveBeenCalledTimes(1);
  });

  it("installs persistent iOS gesture listeners that unlock on touchend and recover after interruption", async () => {
    const created: GestureAudioContext[] = [];

    class GestureAudioContext {
      state = "suspended";
      sampleRate = 44100;
      destination = {};
      resume = vi.fn().mockImplementation(async () => {
        this.state = "running";
      });
      createBuffer(_channels: number, length: number, sampleRate: number) {
        const channelData = new Float32Array(length);
        return {
          duration: length / sampleRate,
          length,
          sampleRate,
          getChannelData: () => channelData
        };
      }
      createBufferSource() {
        return {
          buffer: null as unknown,
          connect: vi.fn(),
          start: vi.fn(),
          stop: vi.fn()
        };
      }
      constructor() {
        created.push(this);
      }
    }

    (globalThis as { AudioContext?: unknown }).AudioContext = GestureAudioContext;

    const cleanup = installAudioUnlockListeners(window);
    try {
      window.dispatchEvent(new Event("touchend"));
      await Promise.resolve();
      const ctx = created[0];
      expect(ctx).toBeDefined();
      expect(ctx!.resume).toHaveBeenCalledTimes(1);
      expect(ctx!.state).toBe("running");

      // Simulate iOS backgrounding interrupting the AudioContext, then user taps again
      ctx!.state = "interrupted";
      window.dispatchEvent(new Event("click"));
      await Promise.resolve();
      expect(ctx!.resume).toHaveBeenCalledTimes(2);
      expect(ctx!.state).toBe("running");
    } finally {
      cleanup();
    }
  });
});
