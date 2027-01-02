import "fake-indexeddb/auto";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { App } from "../../App";
import * as chimes from "../../audio/chimeAudioEngine";
import { resetVaultForTests, vault } from "../../data/indexedDbVault";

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

describe("Media Player during a routine (AC-MPT8, AC-MPT10, AC-MPT11, AC-MPT13)", () => {
  beforeEach(async () => {
    vi.restoreAllMocks();
    handlers.clear();
    session.metadata = null;
    window.localStorage.clear();
    window.localStorage.setItem("rootines.mediaPlayer", "true");
    window.history.replaceState({}, "", "/");
    await resetVaultForTests();
    vi.stubGlobal(
      "MediaMetadata",
      class {
        constructor(init: object) {
          Object.assign(this, init);
        }
      }
    );
    Object.defineProperty(navigator, "mediaSession", { configurable: true, value: session });
    URL.createObjectURL = vi.fn(() => "blob:step");
    URL.revokeObjectURL = vi.fn();
    vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue(undefined);
    vi.spyOn(HTMLMediaElement.prototype, "pause").mockImplementation(() => {});
    vi.spyOn(HTMLMediaElement.prototype, "load").mockImplementation(() => {});
  });

  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
    Reflect.deleteProperty(navigator, "mediaSession");
  });

  async function startMorning() {
    const cue = vi.spyOn(chimes, "playCue");
    const user = userEvent.setup();
    render(<App />);
    await screen.findByRole("heading", { name: /morning preschool/i });
    const morning = (await vault.loadVaultSnapshot())!.routines[0]!;
    await user.click(await screen.findByRole("button", { name: "Start Morning Preschool" }));
    await user.click(await screen.findByRole("button", { name: /Run Without Clock Goal/i }));
    await screen.findByRole("button", { name: /Done/i });
    await waitFor(() => expect(session.metadata).not.toBeNull());
    return { user, morning, cue };
  }

  const chimesHeardFromApp = (cue: { mock: { calls: unknown[][] } }) =>
    cue.mock.calls.filter(([, options]) => (options as { enabled?: boolean })?.enabled !== false);

  it("keeps the Tick Volume after a reload (AC-MPT16)", async () => {
    const user = userEvent.setup();
    const openSlider = async () => {
      await user.click(await screen.findByRole("button", { name: /Notification settings/i }));
      return screen.findByRole("slider", { name: "Tick Volume" });
    };
    render(<App />);
    fireEvent.change(await openSlider(), { target: { value: "2" } });
    cleanup();
    render(<App />);
    expect(await openSlider()).toHaveValue("2");
  });

  it("puts the step on the tile and leaves the chimes to the player", async () => {
    const { user, morning, cue } = await startMorning();
    expect(session.metadata!.title).toContain(morning.segments[0]!.title);
    await user.click(screen.getByRole("button", { name: /Done/i }));
    await waitFor(() => expect(session.metadata!.title).toContain(morning.segments[1]!.title));
    expect(chimesHeardFromApp(cue)).toEqual([]);
  });

  it("completes the step from the tile's Next, and pauses from its Pause", async () => {
    const { morning } = await startMorning();
    await act(async () => handlers.get("nexttrack")!());
    await waitFor(() => expect(session.metadata!.title).toContain(morning.segments[1]!.title));

    await act(async () => handlers.get("pause")!());
    await waitFor(() => expect(session.metadata!.title).toMatch(/paused$/));
    expect((await vault.loadActiveTimerState<{ status: string }>())!.status).toBe("paused");
  });

  it("acts on the tile after the app was sent back to Home", async () => {
    const { user, morning } = await startMorning();
    await user.click(screen.getByRole("button", { name: "End Early" }));
    await user.click(screen.getByRole("button", { name: /Back to Home/i }));
    expect(screen.queryByRole("button", { name: /Done Step/i })).toBeNull();
    expect(session.metadata).not.toBeNull();
    await act(async () => handlers.get("nexttrack")!());
    await waitFor(() => expect(session.metadata!.title).toContain(morning.segments[1]!.title));
  });
});
