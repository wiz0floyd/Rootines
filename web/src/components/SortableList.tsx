import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ButtonHTMLAttributes,
  type HTMLAttributes,
  type PointerEvent as ReactPointerEvent,
  type ReactNode
} from "react";
import "./shared.css";

export interface SortableItemControls {
  dragHandleProps: HTMLAttributes<HTMLButtonElement> & {
    type: "button";
    disabled: boolean;
    ref: (el: HTMLButtonElement | null) => void;
  };
  moveUpProps: ButtonHTMLAttributes<HTMLButtonElement>;
  moveDownProps: ButtonHTMLAttributes<HTMLButtonElement>;
  isFirst: boolean;
  isLast: boolean;
  isDragging: boolean;
  renderDragHandle: () => ReactNode;
  renderMoveButtons: () => ReactNode;
  renderControls: () => ReactNode;
}

export interface SortableListProps<T> {
  items: readonly T[];
  getKey: (item: T) => string;
  getLabel: (item: T) => string;
  onReorder: (orderedKeys: string[]) => void;
  renderItem: (item: T, index: number, controls: SortableItemControls) => ReactNode;
  disabled?: boolean;
  showMoveButtons?: boolean;
  ariaLabel?: string;
  className?: string;
}

interface ActiveDragState {
  pointerId: number;
  key: string;
  label: string;
  listEl: HTMLOListElement;
  initialKeys: string[];
  workingKeys: string[];
  currentIndex: number;
  originClientY: number;
  lastSwapY: number;
  hasMovedBeyondSlop: boolean;
  anchorLayoutTop: number;
  visualDeltaOffset: number;
}

const SWAP_TRAVEL_HYSTERESIS_PX = 8;
const DRAG_SLOP_PX = 6;
const AUTO_SCROLL_EDGE_PX = 56;
const AUTO_SCROLL_STEP_PX = 14;

function moveItem(keys: readonly string[], fromIndex: number, toIndex: number): string[] {
  const next = [...keys];
  if (fromIndex < 0 || fromIndex >= next.length || toIndex < 0 || toIndex >= next.length) {
    return next;
  }
  const [moved] = next.splice(fromIndex, 1);
  if (moved === undefined) return next;
  next.splice(toIndex, 0, moved);
  return next;
}

function arraysEqual(a: readonly string[], b: readonly string[]): boolean {
  if (a.length !== b.length) return false;
  for (let i = 0; i < a.length; i++) {
    if (a[i] !== b[i]) return false;
  }
  return true;
}

function findScrollableAncestor(el: HTMLElement | null): HTMLElement | null {
  let node = el?.parentElement ?? null;
  while (node) {
    const style = window.getComputedStyle(node);
    const overflowY = style.overflowY;
    if ((overflowY === "auto" || overflowY === "scroll") && node.scrollHeight > node.clientHeight) {
      return node;
    }
    node = node.parentElement;
  }
  return null;
}

/**
 * Accessible reorderable list combining:
 * - Stable container-owned pointer capture on <ol> (never lost when <li> reorders)
 * - 6px drag slop, swap hysteresis, and layout-compensated translateY so the card
 *   never jumps past the finger on swap
 * - Edge auto-scroll inside the nearest scrollable container or window
 * - Explicit >= 48px x 48px Move Up / Move Down buttons with polite live announcements
 *   (hidden when fewer than 2 items exist)
 */
export function SortableList<T>({
  items,
  getKey,
  getLabel,
  onReorder,
  renderItem,
  disabled = false,
  showMoveButtons = false,
  ariaLabel,
  className
}: SortableListProps<T>) {
  const listRef = useRef<HTMLOListElement | null>(null);
  const rowRefs = useRef<Map<string, HTMLLIElement>>(new Map());
  const handleRefs = useRef<Map<string, HTMLButtonElement>>(new Map());
  const dragRef = useRef<ActiveDragState | null>(null);
  const onReorderRef = useRef(onReorder);
  onReorderRef.current = onReorder;

  const [previewKeys, setPreviewKeys] = useState<string[] | null>(null);
  const [draggingKey, setDraggingKey] = useState<string | null>(null);
  const [dragOffsetY, setDragOffsetY] = useState(0);
  const [announcement, setAnnouncement] = useState("");

  const itemByKey = new Map<string, T>();
  for (const item of items) {
    itemByKey.set(getKey(item), item);
  }

  const orderedItems: T[] = previewKeys
    ? previewKeys
        .map((key) => itemByKey.get(key))
        .filter((item): item is T => item !== undefined)
    : [...items];

  const finishDrag = useCallback((shouldCommit: boolean, pointerId?: number) => {
    const active = dragRef.current;
    if (!active) return;
    if (pointerId !== undefined && active.pointerId !== pointerId) return;

    try {
      if (active.listEl.hasPointerCapture?.(active.pointerId)) {
        active.listEl.releasePointerCapture(active.pointerId);
      }
    } catch {
      // Synthetic events or detached nodes may throw; ignore safely.
    }

    const finalKeys = active.workingKeys;
    const initialKeys = active.initialKeys;
    const movedLabel = active.label;
    dragRef.current = null;
    setDraggingKey(null);
    setPreviewKeys(null);
    setDragOffsetY(0);

    if (shouldCommit && !arraysEqual(initialKeys, finalKeys)) {
      onReorderRef.current(finalKeys);
      const movedItem = finalKeys.indexOf(active.key);
      if (movedItem >= 0) {
        setAnnouncement(`Moved ${movedLabel} to position ${movedItem + 1} of ${finalKeys.length}.`);
      }
    }
  }, []);

  useEffect(() => {
    return () => {
      if (dragRef.current) {
        finishDrag(false);
      }
    };
  }, [finishDrag]);

  const handlePointerDown = (
    key: string,
    label: string,
    index: number,
    event: ReactPointerEvent<HTMLButtonElement>
  ) => {
    if (disabled || items.length < 2) return;
    if (event.pointerType === "mouse" && event.button !== 0) return;

    const listEl = listRef.current;
    if (!listEl) return;

    event.preventDefault();
    try {
      listEl.setPointerCapture?.(event.pointerId);
    } catch {
      // jsdom or older browsers may not implement pointer capture on synthetic events.
    }

    const rowEl = rowRefs.current.get(key);
    const anchorLayoutTop = rowEl ? rowEl.getBoundingClientRect().top : 0;
    const initialKeys = items.map(getKey);
    dragRef.current = {
      pointerId: event.pointerId,
      key,
      label,
      listEl,
      initialKeys,
      workingKeys: [...initialKeys],
      currentIndex: index,
      originClientY: event.clientY,
      lastSwapY: event.clientY,
      hasMovedBeyondSlop: false,
      anchorLayoutTop,
      visualDeltaOffset: 0
    };
    setDragOffsetY(0);
  };

  const applyEdgeAutoScroll = (listEl: HTMLOListElement, clientY: number) => {
    const scrollContainer = findScrollableAncestor(listEl);
    if (scrollContainer) {
      const box = scrollContainer.getBoundingClientRect();
      if (clientY < box.top + AUTO_SCROLL_EDGE_PX) {
        scrollContainer.scrollTop -= AUTO_SCROLL_STEP_PX;
      } else if (clientY > box.bottom - AUTO_SCROLL_EDGE_PX) {
        scrollContainer.scrollTop += AUTO_SCROLL_STEP_PX;
      }
      return;
    }
    if (typeof window !== "undefined") {
      if (clientY < AUTO_SCROLL_EDGE_PX) {
        window.scrollBy?.(0, -AUTO_SCROLL_STEP_PX);
      } else if (clientY > window.innerHeight - AUTO_SCROLL_EDGE_PX) {
        window.scrollBy?.(0, AUTO_SCROLL_STEP_PX);
      }
    }
  };

  const handlePointerMove = (event: ReactPointerEvent<HTMLElement>) => {
    const active = dragRef.current;
    if (!active || active.pointerId !== event.pointerId) return;

    const rawDelta = event.clientY - active.originClientY;
    if (!active.hasMovedBeyondSlop) {
      if (Math.abs(rawDelta) < DRAG_SLOP_PX) {
        return;
      }
      active.hasMovedBeyondSlop = true;
      setDraggingKey(active.key);
      setPreviewKeys([...active.workingKeys]);
    }

    applyEdgeAutoScroll(active.listEl, event.clientY);

    let currentOffset = event.clientY - active.originClientY;
    active.visualDeltaOffset = currentOffset;

    if (Math.abs(event.clientY - active.lastSwapY) >= SWAP_TRAVEL_HYSTERESIS_PX) {
      const { currentIndex, workingKeys } = active;
      const gap = Number.parseFloat(window.getComputedStyle(active.listEl).rowGap || "0") || 0;

      // Check downward swap with 55% hysteresis threshold
      if (currentIndex < workingKeys.length - 1) {
        const nextKey = workingKeys[currentIndex + 1];
        const nextEl = nextKey !== undefined ? rowRefs.current.get(nextKey) : undefined;
        if (nextEl) {
          const rect = nextEl.getBoundingClientRect();
          if (event.clientY > rect.top + rect.height * 0.55) {
            const updated = moveItem(workingKeys, currentIndex, currentIndex + 1);
            active.workingKeys = updated;
            active.currentIndex = currentIndex + 1;
            active.lastSwapY = event.clientY;
            active.originClientY += rect.height + gap;
            currentOffset = event.clientY - active.originClientY;
            active.visualDeltaOffset = currentOffset;
            setPreviewKeys([...updated]);
            setDragOffsetY(currentOffset);
            return;
          }
        }
      }

      // Check upward swap with 45% hysteresis threshold
      if (currentIndex > 0) {
        const prevKey = workingKeys[currentIndex - 1];
        const prevEl = prevKey !== undefined ? rowRefs.current.get(prevKey) : undefined;
        if (prevEl) {
          const rect = prevEl.getBoundingClientRect();
          if (event.clientY < rect.top + rect.height * 0.45) {
            const updated = moveItem(workingKeys, currentIndex, currentIndex - 1);
            active.workingKeys = updated;
            active.currentIndex = currentIndex - 1;
            active.lastSwapY = event.clientY;
            active.originClientY -= rect.height + gap;
            currentOffset = event.clientY - active.originClientY;
            active.visualDeltaOffset = currentOffset;
            setPreviewKeys([...updated]);
            setDragOffsetY(currentOffset);
            return;
          }
        }
      }
    }

    setDragOffsetY(currentOffset);
  };

  const handleMove = (index: number, delta: -1 | 1, label: string, refocusKey?: string) => {
    if (disabled) return;
    const keys = items.map(getKey);
    const targetIndex = index + delta;
    if (targetIndex < 0 || targetIndex >= keys.length) return;
    const nextKeys = moveItem(keys, index, targetIndex);
    onReorder(nextKeys);
    setAnnouncement(`Moved ${label} to position ${targetIndex + 1} of ${keys.length}.`);
    if (refocusKey && typeof requestAnimationFrame === "function") {
      requestAnimationFrame(() => {
        handleRefs.current.get(refocusKey)?.focus();
      });
    }
  };

  const showReorderControls = orderedItems.length >= 2;

  return (
    <>
      <ol
        ref={listRef}
        className={`sortable-list ${className ?? ""}`.trim()}
        aria-label={ariaLabel}
        onPointerMove={handlePointerMove}
        onPointerUp={(e) => finishDrag(true, e.pointerId)}
        onPointerCancel={(e) => finishDrag(false, e.pointerId)}
        onLostPointerCapture={(e) => finishDrag(false, e.pointerId)}
      >
        {orderedItems.map((item, index) => {
          const key = getKey(item);
          const label = getLabel(item);
          const isFirst = index === 0;
          const isLast = index === orderedItems.length - 1;
          const isDragging = draggingKey === key;

          const dragHandleProps: SortableItemControls["dragHandleProps"] = {
            type: "button",
            className: "sortable-handle",
            disabled: disabled || !showReorderControls,
            "aria-label": `Drag ${label} to reorder`,
            style: { touchAction: "none" },
            onPointerDown: (event) => handlePointerDown(key, label, index, event),
            onKeyDown: (event) => {
              if (disabled || !showReorderControls) return;
              if (event.key === "ArrowUp") {
                event.preventDefault();
                handleMove(index, -1, label, key);
              } else if (event.key === "ArrowDown") {
                event.preventDefault();
                handleMove(index, 1, label, key);
              }
            },
            ref: (el) => {
              if (el) {
                handleRefs.current.set(key, el);
              } else {
                handleRefs.current.delete(key);
              }
            }
          };

          const moveUpProps: ButtonHTMLAttributes<HTMLButtonElement> = {
            type: "button",
            className: "icon-button sortable-move-button",
            disabled: disabled || isFirst,
            "aria-label": `Move ${label} up`,
            onClick: () => handleMove(index, -1, label)
          };

          const moveDownProps: ButtonHTMLAttributes<HTMLButtonElement> = {
            type: "button",
            className: "icon-button sortable-move-button",
            disabled: disabled || isLast,
            "aria-label": `Move ${label} down`,
            onClick: () => handleMove(index, 1, label)
          };

          const renderDragHandle = () =>
            showReorderControls ? (
              <button {...dragHandleProps}>
                <svg
                  viewBox="0 0 24 24"
                  width="22"
                  height="22"
                  fill="currentColor"
                  aria-hidden="true"
                >
                  <circle cx="9" cy="6" r="1.8" />
                  <circle cx="15" cy="6" r="1.8" />
                  <circle cx="9" cy="12" r="1.8" />
                  <circle cx="15" cy="12" r="1.8" />
                  <circle cx="9" cy="18" r="1.8" />
                  <circle cx="15" cy="18" r="1.8" />
                </svg>
              </button>
            ) : null;

          const renderMoveButtons = () =>
            showReorderControls && showMoveButtons ? (
              <div className="sortable-move-group">
                <button {...moveUpProps}>
                  <span aria-hidden="true">↑</span>
                </button>
                <button {...moveDownProps}>
                  <span aria-hidden="true">↓</span>
                </button>
              </div>
            ) : null;

          const controls: SortableItemControls = {
            dragHandleProps,
            moveUpProps,
            moveDownProps,
            isFirst,
            isLast,
            isDragging,
            renderDragHandle,
            renderMoveButtons,
            renderControls: () =>
              showReorderControls ? (
                <div className="sortable-controls">
                  {renderDragHandle()}
                  {renderMoveButtons()}
                </div>
              ) : null
          };

          return (
            <li
              key={key}
              data-sortable-key={key}
              className={`sortable-item ${isDragging ? "sortable-item--dragging" : ""}`.trim()}
              style={isDragging ? { transform: `translateY(${dragOffsetY}px)` } : undefined}
              ref={(el) => {
                if (el) {
                  rowRefs.current.set(key, el);
                } else {
                  rowRefs.current.delete(key);
                }
              }}
            >
              {renderItem(item, index, controls)}
            </li>
          );
        })}
      </ol>
      <div className="visually-hidden" aria-live="polite" aria-atomic="true">
        {announcement}
      </div>
    </>
  );
}
