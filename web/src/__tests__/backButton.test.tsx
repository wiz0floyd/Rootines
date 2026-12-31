import "fake-indexeddb/auto";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { act } from "react";
import { App } from "../App";
import { resetVaultForTests } from "../data/indexedDbVault";
import { ModalSheet } from "../components/ModalSheet";
import { leaveViewEntry, showViewEntry } from "../navigation/viewHistory";

class FakeCloseWatcher {
  static active: FakeCloseWatcher[] = [];
  onclose: (() => void) | null = null;
  constructor() {
    FakeCloseWatcher.active.push(this);
  }
  destroy() {
    FakeCloseWatcher.active = FakeCloseWatcher.active.filter((w) => w !== this);
  }
  static requestClose() {
    const top = FakeCloseWatcher.active.at(-1);
    if (!top) return;
    top.destroy();
    act(() => top.onclose?.());
  }
}

const currentView = () => (window.history.state as { rootinesView?: string } | null)?.rootinesView;

function stubActivation(isActive: boolean) {
  Object.defineProperty(window.navigator, "userActivation", {
    configurable: true,
    value: { isActive, hasBeenActive: isActive }
  });
}

beforeEach(async () => {
  FakeCloseWatcher.active = [];
  window.localStorage.clear();
  window.history.replaceState(null, "");
  await resetVaultForTests();
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  Reflect.deleteProperty(window.navigator, "userActivation");
});

describe("AC-P1BACK1: Back closes the top overlay", () => {
  beforeEach(() => vi.stubGlobal("CloseWatcher", FakeCloseWatcher));

  it("closes only the top sheet", () => {
    const lower = vi.fn();
    const upper = vi.fn();
    render(
      <>
        <ModalSheet isOpen title="Lower" onClose={lower}>a</ModalSheet>
        <ModalSheet isOpen title="Upper" onClose={upper}>b</ModalSheet>
      </>
    );
    FakeCloseWatcher.requestClose();
    expect(upper).toHaveBeenCalledTimes(1);
    expect(lower).not.toHaveBeenCalled();
  });

  it("keeps handling close requests while a sheet refuses to close", () => {
    const onClose = vi.fn();
    render(<ModalSheet isOpen title="Dirty" onClose={onClose}>a</ModalSheet>);
    FakeCloseWatcher.requestClose();
    FakeCloseWatcher.requestClose();
    expect(onClose).toHaveBeenCalledTimes(2);
  });

  it("releases the watcher when the sheet closes", () => {
    const { rerender } = render(<ModalSheet isOpen title="S" onClose={() => {}}>a</ModalSheet>);
    expect(FakeCloseWatcher.active).toHaveLength(1);
    rerender(<ModalSheet isOpen={false} title="S" onClose={() => {}}>a</ModalSheet>);
    expect(FakeCloseWatcher.active).toHaveLength(0);
  });

  it("closes the full-screen tree", async () => {
    const user = userEvent.setup();
    render(<App />);
    await user.click(await screen.findByRole("button", { name: /zoom in on/i }));
    await screen.findByRole("dialog");
    FakeCloseWatcher.requestClose();
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
  });
});

describe("View history", () => {
  it("AC-P1BACK2: an on-screen Back returns to the Home entry instead of rewriting", async () => {
    const user = userEvent.setup();
    render(<App />);
    await user.click(await screen.findByRole("button", { name: /drawing space/i }));
    expect(currentView()).toBe("drawing");
    const back = vi.spyOn(window.history, "back");
    await user.click(screen.getByRole("button", { name: "Back" }));
    expect(back).toHaveBeenCalledTimes(1);
    await waitFor(() => expect(currentView()).toBe("home"));
    expect(screen.getByRole("heading", { level: 1, name: /rootines/i })).toBeInTheDocument();
  });

  it("AC-P1BACK3: a second view replaces the first, so the stack stays one deep", () => {
    const push = vi.spyOn(window.history, "pushState");
    showViewEntry("drawing");
    showViewEntry("timer");
    expect(push).toHaveBeenCalledTimes(1);
    expect(currentView()).toBe("timer");
  });

  it("AC-P1BACK4: waits for the first tap when the view opened without one", () => {
    stubActivation(false);
    showViewEntry("timer");
    expect(currentView()).toBeUndefined();
    window.dispatchEvent(new MouseEvent("click"));
    expect(currentView()).toBe("timer");
  });

  it("AC-P1BACK4: drops the waiting entry when the view is left first", () => {
    stubActivation(false);
    showViewEntry("timer");
    leaveViewEntry();
    window.dispatchEvent(new MouseEvent("click"));
    expect(currentView()).not.toBe("timer");
  });

  it("AC-P1BACK5: a reload on a view entry with no timer returns to the Home entry", async () => {
    window.history.replaceState({ rootinesView: "home" }, "");
    window.history.pushState({ rootinesView: "drawing" }, "");
    render(<App />);
    await screen.findByRole("heading", { name: /morning preschool/i });
    await waitFor(() => expect(currentView()).toBe("home"));
  });
});
