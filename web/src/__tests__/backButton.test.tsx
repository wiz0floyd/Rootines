import "fake-indexeddb/auto";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App } from "../App";
import { resetVaultForTests } from "../data/indexedDbVault";
import { ModalSheet } from "../components/ModalSheet";
import { leaveViewEntry, showViewEntry } from "../navigation/viewHistory";

const currentView = () => (window.history.state as { rootinesView?: string } | null)?.rootinesView;

function stubActivation(isActive: boolean) {
  Object.defineProperty(window.navigator, "userActivation", {
    configurable: true,
    value: { isActive, hasBeenActive: isActive }
  });
}

beforeEach(async () => {
  window.localStorage.clear();
  window.history.replaceState(null, "");
  await resetVaultForTests();
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  Reflect.deleteProperty(window.navigator, "userActivation");
});

const depth = () =>
  (window.history.state as { overlayDepth?: number } | null)?.overlayDepth ?? 0;

function Sheets({ lower, upper, open = 2 }: { lower: () => void; upper: () => void; open?: number }) {
  return (
    <>
      <ModalSheet isOpen={open > 0} title="Lower" onClose={lower}>a</ModalSheet>
      <ModalSheet isOpen={open > 1} title="Upper" onClose={upper}>b</ModalSheet>
    </>
  );
}

describe("AC-P1BACK1: Back closes the top overlay", () => {
  it("closes only the top sheet", async () => {
    const lower = vi.fn();
    const upper = vi.fn();
    render(<Sheets lower={lower} upper={upper} />);
    await waitFor(() => expect(depth()).toBe(2));
    window.history.back();
    await waitFor(() => expect(upper).toHaveBeenCalledTimes(1));
    expect(lower).not.toHaveBeenCalled();
  });

  it("returns to the sheet's entry when it refuses to close, and keeps handling Back", async () => {
    const onClose = vi.fn();
    render(<ModalSheet isOpen title="Dirty" onClose={onClose}>a</ModalSheet>);
    await waitFor(() => expect(depth()).toBe(1));
    window.history.back();
    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(depth()).toBe(1));
    window.history.back();
    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(2));
  });

  it("removes the entry when the sheet is closed on screen", async () => {
    const noop = () => {};
    const { rerender } = render(<Sheets lower={noop} upper={noop} open={1} />);
    await waitFor(() => expect(depth()).toBe(1));
    rerender(<Sheets lower={noop} upper={noop} open={0} />);
    await waitFor(() => expect(depth()).toBe(0));
  });

  it("closes the full-screen tree", async () => {
    const user = userEvent.setup();
    render(<App />);
    await user.click(await screen.findByTestId("home-tree-zoom-button"));
    await screen.findByTestId("tree-fullscreen-viewer");
    await waitFor(() => expect(depth()).toBe(1));
    window.history.back();
    await waitFor(() =>
      expect(screen.queryByTestId("tree-fullscreen-viewer")).not.toBeInTheDocument()
    );
  });
});

describe("View history", () => {
  it("AC-P1BACK2: an on-screen Back returns to the Home entry instead of rewriting", async () => {
    const user = userEvent.setup();
    render(<App />);
    await user.click(await screen.findByRole("button", { name: /drawing space/i }));
    expect(currentView()).toBe("drawing");
    const go = vi.spyOn(window.history, "go");
    await user.click(screen.getByRole("button", { name: "Back" }));
    expect(go).toHaveBeenCalledWith(-1);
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
