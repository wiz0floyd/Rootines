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
  renderControls: () => ReactNode;
}

export interface SortableListProps<T> {
  items: readonly T[];
  getKey: (item: T) => string;
  getLabel: (item: T) => string;
  onReorder: (orderedKeys: string[]) => void;
  renderItem: (item: T, index: number, controls: SortableItemControls) => ReactNode;
  disabled?: boolean;
  ariaLabel?: string;
  className?: string;
}

interface ActiveDragState {
  pointerId: number;
  key: string;
  handleEl: HTMLButtonElement;
  initialKeys: string[];
  workingKeys: string[];
  currentIndex: number;
  startY: number;
  lastSwapY: number;
}

const SWAP_TRAVEL_HYSTERESIS_PX = 8;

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

/**
 * Accessible reorderable list combining:
 * - Container-owned pointer drag-to-reorder on a >= 48px x 48px handle with
 *   swap hysteresis (prevents oscillation across unequal-height cards) and
 *   guaranteed cleanup on pointerup, pointercancel, lostpointercapture, and unmount
 * - Explicit >= 48px x 48px Move Up / Move Down buttons with polite live announcements
 */
export function SortableList<T>({
  items,
  getKey,
  getLabel,
  onReorder,
  renderItem,
  disabled = false,
  ariaLabel,
  className
}: SortableListProps<T>) {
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
      if (active.handleEl.hasPointerCapture?.(active.pointerId)) {
        active.handleEl.releasePointerCapture(active.pointerId);
      }
    } catch {
      // Synthetic events or detached nodes may throw; ignore safely.
    }

    const finalKeys = active.workingKeys;
    const initialKeys = active.initialKeys;
    dragRef.current = null;
    setDraggingKey(null);
    setPreviewKeys(null);
    setDragOffsetY(0);

    if (shouldCommit && !arraysEqual(initialKeys, finalKeys)) {
      onReorderRef.current(finalKeys);
      const movedItem = finalKeys.indexOf(active.key);
      if (movedItem >= 0) {
        setAnnouncement(`Moved item to position ${movedItem + 1} of ${finalKeys.length}.`);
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
    index: number,
    event: ReactPointerEvent<HTMLButtonElement>
  ) => {
    if (disabled || items.length < 2) return;
    if (event.pointerType === "mouse" && event.button !== 0) return;

    event.preventDefault();
    const handleEl = event.currentTarget;
    try {
      handleEl.setPointerCapture?.(event.pointerId);
    } catch {
      // jsdom or older browsers may not implement pointer capture on synthetic events.
    }

    const initialKeys = items.map(getKey);
    dragRef.current = {
      pointerId: event.pointerId,
      key,
      handleEl,
      initialKeys,
      workingKeys: [...initialKeys],
      currentIndex: index,
      startY: event.clientY,
      lastSwapY: event.clientY
    };
    setDraggingKey(key);
    setPreviewKeys([...initialKeys]);
    setDragOffsetY(0);
  };

  const handlePointerMove = (event: ReactPointerEvent<HTMLElement>) => {
    const active = dragRef.current;
    if (!active || active.pointerId !== event.pointerId) return;

    setDragOffsetY(event.clientY - active.startY);

    if (Math.abs(event.clientY - active.lastSwapY) < SWAP_TRAVEL_HYSTERESIS_PX) {
      return;
    }

    const { currentIndex, workingKeys } = active;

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
          setPreviewKeys([...updated]);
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
          setPreviewKeys([...updated]);
        }
      }
    }
  };

  const handleMove = (index: number, delta: -1 | 1, label: string) => {
    if (disabled) return;
    const keys = items.map(getKey);
    const targetIndex = index + delta;
    if (targetIndex < 0 || targetIndex >= keys.length) return;
    const nextKeys = moveItem(keys, index, targetIndex);
    onReorder(nextKeys);
    setAnnouncement(`Moved ${label} to position ${targetIndex + 1} of ${keys.length}.`);
  };

  return (
    <>
      <ol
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
            className: "icon-button sortable-handle",
            disabled: disabled || orderedItems.length < 2,
            "aria-label": `Drag ${label} to reorder`,
            style: { touchAction: "none" },
            onPointerDown: (event) => handlePointerDown(key, index, event),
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

          const controls: SortableItemControls = {
            dragHandleProps,
            moveUpProps,
            moveDownProps,
            isFirst,
            isLast,
            isDragging,
            renderControls: () => (
              <div className="sortable-controls">
                <button {...dragHandleProps}>
                  <span aria-hidden="true">⠿</span>
                </button>
                <button {...moveUpProps}>
                  <span aria-hidden="true">↑</span>
                </button>
                <button {...moveDownProps}>
                  <span aria-hidden="true">↓</span>
                </button>
              </div>
            )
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
