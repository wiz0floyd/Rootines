import "fake-indexeddb/auto";
import { fireEvent, act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { App } from "../../App";
import { NotificationSettings, type NotificationSettingsProps } from "../../components/NotificationSettings";
import { resetVaultForTests, vault } from "../../data/indexedDbVault";
import { DEVICE_PUSH_OFF } from "../devicePushPreferences";

const worker = { postMessage: vi.fn() };
const sentTypes = () => worker.postMessage.mock.calls.map(([m]) => (m as { type: string }).type);

function stubNotifications(permission: NotificationPermission) {
  vi.stubGlobal("Notification", { permission, requestPermission: vi.fn(async () => permission) });
}

async function setVisibility(state: "hidden" | "visible") {
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => state });
  await act(async () => {
    document.dispatchEvent(new Event("visibilitychange"));
    await Promise.resolve();
  });
}

describe("Notification & Chime Settings + Deep-Link Launch (AC-SSR6, AC-SSR7)", () => {
  beforeEach(async () => {
    vi.restoreAllMocks();
    worker.postMessage.mockClear();
    stubNotifications("granted");
    Object.defineProperty(navigator, "serviceWorker", {
      configurable: true,
      value: Object.assign(new EventTarget(), { ready: Promise.resolve({ active: worker }) })
    });
    window.localStorage.clear();
    window.history.replaceState({}, "", "/");
    await resetVaultForTests();
  });

  afterEach(() => {
    cleanup(); // Unmount first: the app removes its service worker listener
    vi.unstubAllGlobals();
    Reflect.deleteProperty(navigator, "serviceWorker");
    Reflect.deleteProperty(document, "visibilityState");
  });

  it("offers the on-device step and a sign-in prompt when signed out (AC-RRN5)", async () => {
    const user = userEvent.setup();
    render(<App />);
    await user.click(await screen.findByRole("button", { name: /Notification settings/i }));

    expect(await screen.findByTestId("quick-notification-settings-sheet")).toBeInTheDocument();
    expect(screen.getByTestId("push-state-local-only")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Open Family Sync/i })).toBeInTheDocument();
    expect(screen.queryByRole("switch", { name: /Follow Other Devices/ })).toBeNull();

    const choices = screen.getByRole("radiogroup", { name: "Show Current Step" });
    expect(within(choices).getByRole("radio", { name: /^Off/ })).toBeChecked();
    const step = within(choices).getByRole("radio", { name: /^Notification/ });
    await user.click(step);
    await waitFor(() => expect(step).toBeChecked());
    expect(window.localStorage.getItem("rootines.showCurrentStep")).toBe("true");
  });

  it("selects Notification for a device that had the switch on (AC-MPT2)", async () => {
    window.localStorage.setItem("rootines.showCurrentStep", "true");
    const user = userEvent.setup();
    render(<App />);
    await user.click(await screen.findByRole("button", { name: /Notification settings/i }));
    expect(await screen.findByRole("radio", { name: /^Notification/ })).toBeChecked();
  });

  it("keeps the step choice off and says why when notifications are refused", async () => {
    stubNotifications("denied");
    const user = userEvent.setup();
    render(<App />);
    await user.click(await screen.findByRole("button", { name: /Notification settings/i }));
    expect(await screen.findByTestId("push-state-blocked")).toBeInTheDocument();
    expect(screen.queryByRole("radio", { name: /^Notification/ })).toBeNull();
  });

  it("shows the current step on leaving the app and clears it on return (AC-RRN2, AC-RRN3, AC-RRN4)", async () => {
    const { unmount } = render(<App />);
    await screen.findByRole("heading", { name: /morning preschool/i });
    const morning = (await vault.loadVaultSnapshot())!.routines[0]!;
    unmount();
    window.history.replaceState({}, "", `/?startRoutine=${encodeURIComponent(morning.id)}`);
    const switchedOff = render(<App />);
    await screen.findByRole("button", { name: /Done/i });

    await setVisibility("hidden");
    expect(sentTypes()).not.toContain("ROOTINES_SHOW_STEP");
    await setVisibility("visible");

    // Reopen with the switch on; the running timer is restored from this device
    switchedOff.unmount();
    window.localStorage.setItem("rootines.showCurrentStep", "true");
    render(<App />);
    await screen.findByRole("button", { name: /Done/i });
    await act(async () => Promise.resolve());
    worker.postMessage.mockClear();

    await setVisibility("hidden");
    expect(worker.postMessage).toHaveBeenCalledExactlyOnceWith({
      type: "ROOTINES_SHOW_STEP",
      notification: expect.objectContaining({
        title: expect.stringContaining(morning.segments[0]!.title),
        body: expect.stringMatching(/^Step 1 of /),
        seq: expect.any(Number)
      })
    });
    worker.postMessage.mockClear();
    await setVisibility("visible");
    expect(sentTypes()).toEqual(["ROOTINES_CLEAR_STEP"]);
  });

  it("keeps a switch tapped while saved settings are still loading (AC-SSR9)", async () => {
    let finishLoading!: () => void;
    const loading = new Promise<void>((resolve) => (finishLoading = resolve));
    const load = vault.loadParentSettings.bind(vault);
    vi.spyOn(vault, "loadParentSettings").mockImplementation(async () => {
      const stored = await load();
      await loading;
      return stored;
    });
    const user = userEvent.setup();
    render(<App />);

    await user.click(await screen.findByRole("button", { name: /Notification settings/i }));
    await user.click(await screen.findByRole("switch", { name: /Gentle Chimes/ }));
    await new Promise((resolve) => setTimeout(resolve, 20));
    finishLoading();

    // The routines appear only after loading, so a tap that loading overwrote would show by now
    await screen.findByRole("heading", { name: /morning preschool/i, hidden: true });
    await waitFor(() =>
      expect(screen.getByRole("switch", { name: /Gentle Chimes/ })).not.toBeChecked()
    );
    expect((await load()).chimesEnabled).toBe(false);
  });

  it("launches matching routine from ?startRoutine=<id> deep-link and cleans URL", async () => {
    // Hydrate once to seed default routines, then read the first routine ID
    const { unmount } = render(<App />);
    await screen.findByRole("heading", { name: /morning preschool/i });
    const snapshot = await vault.loadVaultSnapshot();
    const morning = snapshot!.routines[0]!;
    unmount();

    window.history.replaceState({}, "", `/?startRoutine=${encodeURIComponent(morning.id)}`);
    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole("heading", { name: morning.title })).toBeInTheDocument();
      expect(screen.getByRole("button", { name: /Done/i })).toBeInTheDocument();
    });
    expect(window.location.search).toBe("");
  });

  it("cleans ?openTimer=<childId> and stays on Home without starting a routine when nothing is live (AC-RSA7)", async () => {
    window.history.replaceState({}, "", "/?openTimer=child_primary");
    render(<App />);
    await screen.findByRole("heading", { name: /morning preschool/i });
    await waitFor(() => expect(window.location.search).toBe(""));
    expect(screen.queryByRole("button", { name: /Done Step/i })).toBeNull();
    expect(await vault.loadActiveTimerState()).toBeNull();
  });
});

describe("Notification settings on one screen (AC-RRN1, AC-RRN16, AC-RSA2, AC-RSA9)", () => {
  const base: NotificationSettingsProps = {
    chimesEnabled: true,
    pushState: "ready-off",
    localStep: "available",
    prefs: DEVICE_PUSH_OFF,
    busy: false,
    testStatus: null,
    error: null,
    leadMinutes: 5,
    scheduled: [{ id: "r1", title: "Bedtime", clock: "6:55 PM" }],
    onToggleChimes: vi.fn(),
    stepMode: "off",
    mediaSupported: true,
    onStepMode: vi.fn(),
    tickLevel: 5,
    onTickLevel: vi.fn(),
    onToggle: vi.fn(),
    onSendTest: vi.fn(),
    onLeadChange: vi.fn(),
    onOpenFamilySync: vi.fn()
  };

  it("groups every switch and toggles only the one tapped", async () => {
    const user = userEvent.setup();
    const onToggle = vi.fn();
    render(<NotificationSettings {...base} prefs={{ ...DEVICE_PUSH_OFF, stepOvertime: true }} onToggle={onToggle} />);
    const during = screen.getByRole("region", { name: "During a Routine" });
    expect(within(during).getAllByRole("switch").map((s) => s.querySelector(".switch-row-title")!.textContent)).toEqual([
      "Gentle Chimes", "Follow Other Devices", "Step Overtime"
    ]);
    expect(screen.getByRole("switch", { name: /Step Overtime/ })).toBeChecked();
    for (const [name, kind] of [
      [/Follow Other Devices/, "routineStartAlerts"],
      [/Time to Start/, "startReminders"]
    ] as const) {
      await user.click(screen.getByRole("switch", { name }));
      expect(onToggle).toHaveBeenLastCalledWith(kind);
    }
  });

  it("offers Off, Notification, and Media Player as one choice (AC-MPT1, AC-MPT3)", async () => {
    const user = userEvent.setup();
    const onStepMode = vi.fn();
    render(<NotificationSettings {...base} onStepMode={onStepMode} />);
    const group = screen.getByRole("radiogroup", { name: "Show Current Step" });
    expect(within(group).getAllByRole("radio").map((r) => r.querySelector(".switch-row-title")!.textContent)).toEqual([
      "Off", "Notification", "Media Player"
    ]);
    expect(within(group).getByRole("radio", { name: /^Off/ })).toBeChecked();
    await user.click(within(group).getByRole("radio", { name: /^Media Player/ }));
    expect(onStepMode).toHaveBeenLastCalledWith("media");
  });

  it("offers Tick Volume only with Media Player, set to the middle (AC-MPT15)", () => {
    const onTickLevel = vi.fn();
    const { rerender } = render(<NotificationSettings {...base} onTickLevel={onTickLevel} />);
    expect(screen.queryByRole("slider", { name: "Tick Volume" })).toBeNull();

    rerender(<NotificationSettings {...base} stepMode="media" onTickLevel={onTickLevel} />);
    const slider = screen.getByRole("slider", { name: "Tick Volume" });
    expect(slider).toHaveValue("5");
    expect(slider).toHaveAttribute("min", "0");
    expect(slider).toHaveAttribute("max", "10");
    fireEvent.change(slider, { target: { value: "0" } });
    expect(onTickLevel).toHaveBeenLastCalledWith(0);
  });

  it("moves between choices with the arrow keys", async () => {
    const user = userEvent.setup();
    const onStepMode = vi.fn();
    render(<NotificationSettings {...base} onStepMode={onStepMode} />);
    screen.getByRole("radio", { name: /^Off/ }).focus();
    await user.keyboard("{ArrowDown}");
    expect(onStepMode).toHaveBeenLastCalledWith("notification");
  });

  it("still offers Media Player when notifications are blocked (AC-MPT4)", () => {
    render(<NotificationSettings {...base} pushState="blocked" localStep="blocked" />);
    expect(screen.queryByRole("radio", { name: /^Notification/ })).toBeNull();
    expect(screen.getByRole("radio", { name: /^Media Player/ })).toBeInTheDocument();
  });

  it("does not offer Media Player where media controls are missing (AC-MPT5)", () => {
    render(<NotificationSettings {...base} mediaSupported={false} />);
    expect(screen.queryByRole("radio", { name: /^Media Player/ })).toBeNull();
  });

  it("hides Step Overtime while Media Player is chosen (AC-MPT7)", () => {
    render(<NotificationSettings {...base} stepMode="media" prefs={{ ...DEVICE_PUSH_OFF, stepOvertime: true }} />);
    expect(screen.queryByRole("switch", { name: /Step Overtime/ })).toBeNull();
    expect(screen.getByRole("switch", { name: /Follow Other Devices/ })).toBeInTheDocument();
  });

  it("shows the reminder time and schedule only while Time to Start is on", async () => {
    const user = userEvent.setup();
    const onLeadChange = vi.fn();
    const { rerender } = render(<NotificationSettings {...base} />);
    expect(screen.queryByRole("combobox")).toBeNull();
    expect(screen.queryByText(/6:55 PM/)).toBeNull();
    expect(screen.queryByRole("button", { name: /Send Test/ })).toBeNull();

    rerender(
      <NotificationSettings {...base} prefs={{ ...DEVICE_PUSH_OFF, startReminders: true }} onLeadChange={onLeadChange} />
    );
    expect(screen.getByText(/6:55 PM/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Send Test Notification" })).toBeEnabled();
    const lead = screen.getByRole("combobox", { name: "Remind me" });
    expect(lead).toHaveDisplayValue("5 min early");
    await user.selectOptions(lead, "At start");
    expect(onLeadChange).toHaveBeenCalledWith(0);
  });
});
