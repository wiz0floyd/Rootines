import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { ModalSheet } from "../ModalSheet";
import { SortableList } from "../SortableList";

interface TestItem {
  id: string;
  title: string;
}

const ITEMS: TestItem[] = [
  { id: "a", title: "Potty" },
  { id: "b", title: "Brush Teeth" },
  { id: "c", title: "Get Dressed" }
];

describe("SortableList", () => {
  it("hides Move Up and Move Down buttons by default and supports keyboard ArrowUp/ArrowDown on the drag grip", () => {
    const onReorder = vi.fn();
    render(
      <SortableList
        items={ITEMS}
        getKey={(item) => item.id}
        getLabel={(item) => item.title}
        onReorder={onReorder}
        ariaLabel="Morning steps"
        renderItem={(item, _idx, controls) => (
          <div>
            <span>{item.title}</span>
            {controls.renderControls()}
          </div>
        )}
      />
    );

    const handleA = screen.getByRole("button", { name: "Drag Potty to reorder" });
    expect(handleA.classList.contains("sortable-handle")).toBe(true);
    expect(screen.queryByRole("button", { name: "Move Potty up" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Move Potty down" })).not.toBeInTheDocument();

    fireEvent.keyDown(handleA, { key: "ArrowDown" });
    expect(onReorder).toHaveBeenCalledWith(["b", "a", "c"]);

    const handleB = screen.getByRole("button", { name: "Drag Brush Teeth to reorder" });
    fireEvent.keyDown(handleB, { key: "ArrowUp" });
    expect(onReorder).toHaveBeenCalledWith(["b", "a", "c"]);
  });

  it("reorders items via Move Up and Move Down buttons when showMoveButtons is enabled", () => {
    const onReorder = vi.fn();
    render(
      <SortableList
        items={ITEMS}
        getKey={(item) => item.id}
        getLabel={(item) => item.title}
        onReorder={onReorder}
        showMoveButtons
        ariaLabel="Morning steps"
        renderItem={(item, _idx, controls) => (
          <div>
            <span>{item.title}</span>
            {controls.renderControls()}
          </div>
        )}
      />
    );

    const moveAUp = screen.getByRole("button", { name: "Move Potty up" });
    const moveADown = screen.getByRole("button", { name: "Move Potty down" });
    const moveBUp = screen.getByRole("button", { name: "Move Brush Teeth up" });
    const moveCDown = screen.getByRole("button", { name: "Move Get Dressed down" });
    const handleA = screen.getByRole("button", { name: "Drag Potty to reorder" });

    expect(moveAUp).toBeDisabled();
    expect(moveCDown).toBeDisabled();
    expect(moveADown).not.toBeDisabled();
    expect(handleA.classList.contains("sortable-handle")).toBe(true);

    fireEvent.click(moveADown);
    expect(onReorder).toHaveBeenCalledWith(["b", "a", "c"]);

    fireEvent.click(moveBUp);
    expect(onReorder).toHaveBeenCalledWith(["b", "a", "c"]);
  });

  it("disables drag handle and move buttons when disabled prop is true", () => {
    render(
      <SortableList
        items={ITEMS}
        getKey={(item) => item.id}
        getLabel={(item) => item.title}
        onReorder={vi.fn()}
        disabled
        showMoveButtons
        renderItem={(item, _idx, controls) => (
          <div>
            <span>{item.title}</span>
            {controls.renderControls()}
          </div>
        )}
      />
    );

    expect(screen.getByRole("button", { name: "Drag Potty to reorder" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Move Potty down" })).toBeDisabled();
  });

  it("supports pointer drag-to-reorder with hysteresis and clean release", () => {
    const onReorder = vi.fn();
    const { container } = render(
      <SortableList
        items={ITEMS}
        getKey={(item) => item.id}
        getLabel={(item) => item.title}
        onReorder={onReorder}
        renderItem={(item, _idx, controls) => (
          <div>
            <span>{item.title}</span>
            {controls.renderControls()}
          </div>
        )}
      />
    );

    const dispatchPointer = (
      target: Element,
      type: "pointerdown" | "pointermove" | "pointerup" | "pointercancel" | "lostpointercapture",
      clientY: number,
      pointerId = 7
    ) => {
      const evt = new MouseEvent(type, {
        bubbles: true,
        cancelable: true,
        clientY,
        button: 0
      });
      Object.defineProperty(evt, "pointerId", { value: pointerId });
      Object.defineProperty(evt, "pointerType", { value: "touch" });
      fireEvent(target, evt);
    };

    const listItems = Array.from(container.querySelectorAll("li.sortable-item"));
    // Unequal row heights: item A = 60px, item B = 120px, item C = 80px
    const rects: Record<string, DOMRect> = {
      a: { top: 0, bottom: 60, height: 60, left: 0, right: 320, width: 320, x: 0, y: 0, toJSON: () => ({}) },
      b: { top: 60, bottom: 180, height: 120, left: 0, right: 320, width: 320, x: 0, y: 60, toJSON: () => ({}) },
      c: { top: 180, bottom: 260, height: 80, left: 0, right: 320, width: 320, x: 0, y: 180, toJSON: () => ({}) }
    };
    listItems.forEach((el) => {
      const key = el.getAttribute("data-sortable-key") ?? "";
      Object.defineProperty(el, "getBoundingClientRect", {
        value: () => rects[key],
        configurable: true
      });
    });

    const handleA = screen.getByRole("button", { name: "Drag Potty to reorder" });
    dispatchPointer(handleA, "pointerdown", 30);
    // Still inside B's 55% threshold (60 + 120 * 0.55 = 126): should not swap yet
    dispatchPointer(handleA, "pointermove", 110);
    expect(
      Array.from(container.querySelectorAll("li.sortable-item")).map((el) =>
        el.getAttribute("data-sortable-key")
      )
    ).toEqual(["a", "b", "c"]);
    // Crosses B's 55% threshold: swaps A below B
    dispatchPointer(handleA, "pointermove", 132);
    expect(
      Array.from(container.querySelectorAll("li.sortable-item")).map((el) =>
        el.getAttribute("data-sortable-key")
      )
    ).toEqual(["b", "a", "c"]);
    dispatchPointer(handleA, "pointerup", 132);

    expect(onReorder).toHaveBeenCalledTimes(1);
    expect(onReorder).toHaveBeenCalledWith(["b", "a", "c"]);

    // pointercancel must not commit reorder
    onReorder.mockClear();
    dispatchPointer(handleA, "pointerdown", 30, 8);
    dispatchPointer(handleA, "pointermove", 132, 8);
    dispatchPointer(handleA, "pointercancel", 132, 8);
    expect(onReorder).not.toHaveBeenCalled();

    // lostpointercapture must also clean up without committing
    dispatchPointer(handleA, "pointerdown", 30, 9);
    dispatchPointer(handleA, "pointermove", 132, 9);
    dispatchPointer(handleA, "lostpointercapture", 132, 9);
    expect(onReorder).not.toHaveBeenCalled();
  });

  it("captures pointer on stable list container and compensates translateY after swap so card never jumps", () => {
    const onReorder = vi.fn();
    const { container } = render(
      <SortableList
        items={ITEMS}
        getKey={(item) => item.id}
        getLabel={(item) => item.title}
        onReorder={onReorder}
        renderItem={(item, _idx, controls) => (
          <div>
            <span>{item.title}</span>
            {controls.renderControls()}
          </div>
        )}
      />
    );

    const ol = container.querySelector("ol.sortable-list")!;
    const olCapture = vi.fn();
    const olRelease = vi.fn();
    const olHasCapture = vi.fn(() => true);
    Object.defineProperty(ol, "setPointerCapture", { value: olCapture, configurable: true });
    Object.defineProperty(ol, "releasePointerCapture", { value: olRelease, configurable: true });
    Object.defineProperty(ol, "hasPointerCapture", { value: olHasCapture, configurable: true });

    const listItems = Array.from(container.querySelectorAll("li.sortable-item"));
    // Track mutable top positions simulating DOM reorder: before swap A@0..60, B@60..180, C@180..260
    const rowTops: Record<string, { top: number; height: number }> = {
      a: { top: 0, height: 60 },
      b: { top: 60, height: 120 },
      c: { top: 180, height: 80 }
    };
    listItems.forEach((el) => {
      const key = el.getAttribute("data-sortable-key") ?? "";
      Object.defineProperty(el, "getBoundingClientRect", {
        value: () => {
          const entry = rowTops[key]!;
          return {
            top: entry.top,
            bottom: entry.top + entry.height,
            height: entry.height,
            left: 0,
            right: 320,
            width: 320,
            x: 0,
            y: entry.top,
            toJSON: () => ({})
          };
        },
        configurable: true
      });
    });

    const handleA = screen.getByRole("button", { name: "Drag Potty to reorder" });
    const handleCapture = vi.fn();
    Object.defineProperty(handleA, "setPointerCapture", { value: handleCapture, configurable: true });

    const send = (type: string, clientY: number) => {
      const evt = new MouseEvent(type, { bubbles: true, cancelable: true, clientY, button: 0 });
      Object.defineProperty(evt, "pointerId", { value: 42 });
      Object.defineProperty(evt, "pointerType", { value: "touch" });
      fireEvent(type === "pointerdown" ? handleA : ol, evt);
    };

    send("pointerdown", 30);
    expect(olCapture).toHaveBeenCalledWith(42);
    expect(handleCapture).not.toHaveBeenCalled();

    // Drag down past B's 55% mark (126). After swap, B moves to top=0..120 and A moves to top=120..180.
    send("pointermove", 132);
    rowTops.b!.top = 0;
    rowTops.a!.top = 120;
    // Pointer moves slightly further to 136 -> visual offset relative to A's new layout top (120) must be near 16px, NOT 106px!
    send("pointermove", 136);
    const draggedLi = container.querySelector('li[data-sortable-key="a"]') as HTMLElement;
    const match = /translateY\((-?\d+(?:\.\d+)?)px\)/.exec(draggedLi.style.transform);
    const translateY = match ? Number(match[1]) : NaN;
    expect(Math.abs(translateY)).toBeLessThan(30);
    send("pointerup", 136);
    expect(onReorder).toHaveBeenCalledWith(["b", "a", "c"]);
  });

  it("hides drag and move controls when list has fewer than 2 items", () => {
    render(
      <SortableList
        items={[ITEMS[0]!]}
        getKey={(item) => item.id}
        getLabel={(item) => item.title}
        onReorder={vi.fn()}
        renderItem={(item, _idx, controls) => (
          <div>
            <span>{item.title}</span>
            {controls.renderControls()}
          </div>
        )}
      />
    );
    expect(screen.queryByRole("button", { name: /drag potty/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /move potty/i })).not.toBeInTheDocument();
  });
});


describe("ModalSheet", () => {
  it("renders accessible dialog, closes on Close button, Escape key, and backdrop click", () => {
    const onClose = vi.fn();
    render(
      <ModalSheet
        isOpen={true}
        title="Tree Progress"
        onClose={onClose}
        testId="tree-modal"
        footer={<button type="button">Done</button>}
      >
        <p>Keep growing!</p>
      </ModalSheet>
    );

    const dialog = screen.getByRole("dialog", { name: "Tree Progress" });
    expect(dialog).toHaveAttribute("aria-modal", "true");
    expect(dialog).toHaveAttribute("data-testid", "tree-modal");
    expect(screen.getByText("Keep growing!")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Done" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Close dialog" }));
    expect(onClose).toHaveBeenCalledTimes(1);

    fireEvent.keyDown(document, { key: "Escape" });
    expect(onClose).toHaveBeenCalledTimes(2);

    // Clicking inside dialog must not trigger backdrop close
    fireEvent.click(dialog);
    expect(onClose).toHaveBeenCalledTimes(2);

    // Clicking backdrop closes modal
    fireEvent.click(dialog.parentElement!);
    expect(onClose).toHaveBeenCalledTimes(3);
  });

  it("renders nothing when isOpen is false", () => {
    render(
      <ModalSheet isOpen={false} title="Hidden" onClose={vi.fn()}>
        <p>Should not mount</p>
      </ModalSheet>
    );
    expect(screen.queryByRole("dialog")).toBeNull();
  });
});
