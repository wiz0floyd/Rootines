import {
  useCallback,
  useEffect,
  useId,
  useRef,
  useState,
  type MouseEvent,
  type PointerEvent as ReactPointerEvent
} from "react";
import { TREE_STAGES, TreeGrowthEngine, type ChildProfile } from "@rootines/domain";
import { GrowingTreeIllustration } from "../../components/GrowingTreeIllustration";
import "../../components/shared.css";
import "./home.css";
import { useCloseOnBack } from "../../components/useCloseOnBack";

export interface TreeFullScreenModalProps {
  isOpen: boolean;
  child: ChildProfile;
  isChristmas: boolean;
  onClose: () => void;
  onOpenDetails: () => void;
}

const MIN_ZOOM = 1;
const MAX_ZOOM = 2.5;
const ZOOM_STEP = 0.5;

function clampZoom(value: number): number {
  return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, Math.round(value * 20) / 20));
}

function clampPanOffset(value: number, zoom: number, viewportSpan: number): number {
  if (zoom <= MIN_ZOOM) return 0;
  const maxOffset = ((zoom - 1) * viewportSpan) / 2;
  return Math.max(-maxOffset, Math.min(maxOffset, value));
}

/**
 * Full-screen zoomable Growing Tree viewer (AC-P1HOME7):
 * - Accessible modal dialog with Escape, Tab focus trap, and focus restoration
 * - Dedicated >= 48x48px Zoom Out (-), Reset (100%), and Zoom In (+) buttons (WCAG 2.5.1)
 * - Supports pinch-to-zoom, double-tap 1x <-> 2x toggle, and drag-to-pan when zoomed
 * - Cleanly transitions to TreeGardenProgressSheet via "Tree Details"
 */
export function TreeFullScreenModal({
  isOpen,
  child,
  isChristmas,
  onClose,
  onOpenDetails
}: TreeFullScreenModalProps) {
  const titleId = useId();
  const dialogRef = useRef<HTMLDivElement | null>(null);
  const viewportRef = useRef<HTMLDivElement | null>(null);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;
  useCloseOnBack(isOpen, onClose);

  const [zoom, setZoom] = useState(MIN_ZOOM);
  const [pan, setPan] = useState({ x: 0, y: 0 });
  const [isDragging, setIsDragging] = useState(false);

  const pointersRef = useRef<Map<number, { x: number; y: number }>>(new Map());
  const pinchStartRef = useRef<{ distance: number; zoom: number } | null>(null);
  const dragStartRef = useRef<{ pointerId: number; originX: number; originY: number } | null>(null);
  const lastTapRef = useRef<number>(0);

  // Reset zoom & pan each time the modal opens
  useEffect(() => {
    if (!isOpen) return;
    setZoom(MIN_ZOOM);
    setPan({ x: 0, y: 0 });
    setIsDragging(false);
    pointersRef.current.clear();
    pinchStartRef.current = null;
    dragStartRef.current = null;
  }, [isOpen, child.id]);

  const applyZoom = useCallback((nextZoomRaw: number) => {
    const nextZoom = clampZoom(nextZoomRaw);
    setZoom(nextZoom);
    if (nextZoom <= MIN_ZOOM) {
      setPan({ x: 0, y: 0 });
    } else {
      const rect = viewportRef.current?.getBoundingClientRect();
      const spanX = rect?.width || 320;
      const spanY = rect?.height || 320;
      setPan((prev) => ({
        x: clampPanOffset(prev.x, nextZoom, spanX),
        y: clampPanOffset(prev.y, nextZoom, spanY)
      }));
    }
  }, []);

  const handleZoomIn = useCallback(() => {
    setZoom((prev) => {
      const next = clampZoom(prev + ZOOM_STEP);
      if (next <= MIN_ZOOM) {
        setPan({ x: 0, y: 0 });
      }
      return next;
    });
  }, []);

  const handleZoomOut = useCallback(() => {
    setZoom((prev) => {
      const next = clampZoom(prev - ZOOM_STEP);
      if (next <= MIN_ZOOM) {
        setPan({ x: 0, y: 0 });
      } else {
        const rect = viewportRef.current?.getBoundingClientRect();
        const spanX = rect?.width || 320;
        const spanY = rect?.height || 320;
        setPan((curr) => ({
          x: clampPanOffset(curr.x, next, spanX),
          y: clampPanOffset(curr.y, next, spanY)
        }));
      }
      return next;
    });
  }, []);

  const handleResetZoom = useCallback(() => {
    setZoom(MIN_ZOOM);
    setPan({ x: 0, y: 0 });
  }, []);

  // Lock body scroll, trap focus, handle Escape & +/-/0 keyboard shortcuts
  useEffect(() => {
    if (!isOpen) return;

    const previouslyFocused =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    dialogRef.current?.focus();

    const handleKeyDown = (event: KeyboardEvent) => {
      const openDialogs = document.querySelectorAll('[role="dialog"]');
      const topmost = openDialogs[openDialogs.length - 1];
      if (topmost && topmost !== dialogRef.current) return;

      if (event.key === "Escape") {
        event.preventDefault();
        onCloseRef.current();
        return;
      }
      if (event.key === "+" || event.key === "=") {
        event.preventDefault();
        handleZoomIn();
        return;
      }
      if (event.key === "-") {
        event.preventDefault();
        handleZoomOut();
        return;
      }
      if (event.key === "0") {
        event.preventDefault();
        handleResetZoom();
        return;
      }

      if (event.key === "Tab" && dialogRef.current) {
        const focusable = Array.from(
          dialogRef.current.querySelectorAll<HTMLElement>(
            'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
          )
        ).filter((el) => el.offsetParent !== null || el === document.activeElement);

        if (focusable.length === 0) {
          event.preventDefault();
          dialogRef.current.focus();
          return;
        }
        const first = focusable[0]!;
        const last = focusable[focusable.length - 1]!;
        if (
          event.shiftKey &&
          (document.activeElement === first || document.activeElement === dialogRef.current)
        ) {
          event.preventDefault();
          last.focus();
        } else if (!event.shiftKey && document.activeElement === last) {
          event.preventDefault();
          first.focus();
        }
      }
    };

    document.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("keydown", handleKeyDown);
      document.body.style.overflow = prevOverflow;
      previouslyFocused?.focus?.();
    };
  }, [handleResetZoom, handleZoomIn, handleZoomOut, isOpen]);

  if (!isOpen) return null;

  const treeState = TreeGrowthEngine.evaluate(child.onTimeCompletions, child.totalCompletions);
  const currentStageIndex = TREE_STAGES.findIndex((stage) => stage.id === treeState.stage.id);
  const nextStage = currentStageIndex >= 0 ? TREE_STAGES[currentStageIndex + 1] : undefined;
  const progressPercent = Math.round(treeState.progressToNextStage * 100);
  const starWord = treeState.totalOnTimeCompletions === 1 ? "star" : "stars";
  const zoomPercent = Math.round(zoom * 100);

  const handleBackdropClick = (event: MouseEvent<HTMLDivElement>) => {
    if (event.target === event.currentTarget) {
      onClose();
    }
  };

  const handlePointerDown = (event: ReactPointerEvent<HTMLDivElement>) => {
    event.currentTarget.setPointerCapture?.(event.pointerId);
    pointersRef.current.set(event.pointerId, { x: event.clientX, y: event.clientY });

    if (pointersRef.current.size === 2) {
      const [p1, p2] = Array.from(pointersRef.current.values());
      if (p1 && p2) {
        const distance = Math.hypot(p2.x - p1.x, p2.y - p1.y);
        pinchStartRef.current = { distance: Math.max(distance, 1), zoom };
        dragStartRef.current = null;
        setIsDragging(false);
      }
      return;
    }

    const now = Date.now();
    if (now - lastTapRef.current < 280) {
      lastTapRef.current = 0;
      applyZoom(zoom > MIN_ZOOM ? MIN_ZOOM : 2);
      return;
    }
    lastTapRef.current = now;

    if (zoom > MIN_ZOOM) {
      dragStartRef.current = {
        pointerId: event.pointerId,
        originX: event.clientX - pan.x,
        originY: event.clientY - pan.y
      };
      setIsDragging(true);
    }
  };

  const handlePointerMove = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (!pointersRef.current.has(event.pointerId)) return;
    pointersRef.current.set(event.pointerId, { x: event.clientX, y: event.clientY });

    if (pointersRef.current.size === 2 && pinchStartRef.current) {
      const [p1, p2] = Array.from(pointersRef.current.values());
      if (p1 && p2) {
        const distance = Math.hypot(p2.x - p1.x, p2.y - p1.y);
        const ratio = distance / pinchStartRef.current.distance;
        applyZoom(pinchStartRef.current.zoom * ratio);
      }
      return;
    }

    if (dragStartRef.current && dragStartRef.current.pointerId === event.pointerId && zoom > MIN_ZOOM) {
      const rect = viewportRef.current?.getBoundingClientRect();
      const spanX = rect?.width || 320;
      const spanY = rect?.height || 320;
      setPan({
        x: clampPanOffset(event.clientX - dragStartRef.current.originX, zoom, spanX),
        y: clampPanOffset(event.clientY - dragStartRef.current.originY, zoom, spanY)
      });
    }
  };

  const handlePointerUpOrCancel = (event: ReactPointerEvent<HTMLDivElement>) => {
    pointersRef.current.delete(event.pointerId);
    if (pointersRef.current.size < 2) {
      pinchStartRef.current = null;
    }
    if (dragStartRef.current?.pointerId === event.pointerId) {
      dragStartRef.current = null;
      setIsDragging(false);
    }
  };

  return (
    <div className="tree-fullscreen-backdrop" onClick={handleBackdropClick}>
      <div
        ref={dialogRef}
        className="tree-fullscreen-dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        data-testid="tree-fullscreen-viewer"
        tabIndex={-1}
      >
        <div className="tree-fullscreen-header">
          <div className="tree-fullscreen-title-group">
            <h2 id={titleId} className="tree-fullscreen-title">
              {child.name}&apos;s Growing Tree
            </h2>
            <p className="tree-fullscreen-hint">Pinch or tap + to zoom in</p>
          </div>
          <button
            type="button"
            className="sketch-icon-button"
            aria-label="Close full-screen tree"
            onClick={onClose}
          >
            <span aria-hidden="true">✕</span>
          </button>
        </div>

        <div
          ref={viewportRef}
          className="tree-fullscreen-viewport"
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={handlePointerUpOrCancel}
          onPointerCancel={handlePointerUpOrCancel}
        >
          <div
            className={`tree-fullscreen-canvas ${isDragging ? "tree-fullscreen-canvas--dragging" : ""}`.trim()}
            data-testid="tree-fullscreen-canvas"
            data-zoom={String(zoom)}
            style={{
              transform: `translate3d(${pan.x}px, ${pan.y}px, 0) scale(${zoom})`
            }}
          >
            <GrowingTreeIllustration
              onTimeCompletions={child.onTimeCompletions}
              totalCompletions={child.totalCompletions}
              isChristmas={isChristmas}
              size="fullscreen"
              showStarBadge={false}
            />
          </div>
          <span className="home-tree-star-pill tree-fullscreen-star-pill" aria-hidden="true">
            <span>★</span>
            <span>
              {treeState.totalOnTimeCompletions} {starWord}
            </span>
          </span>
        </div>

        <div className="tree-fullscreen-zoom-row" role="group" aria-label="Tree zoom controls">
          <button
            type="button"
            className="secondary-button tree-fullscreen-zoom-btn"
            aria-label="Zoom out"
            disabled={zoom <= MIN_ZOOM}
            onClick={handleZoomOut}
          >
            <span aria-hidden="true">−</span>
          </button>
          <button
            type="button"
            className="secondary-button tree-fullscreen-zoom-reset"
            data-testid="tree-zoom-reset-button"
            onClick={handleResetZoom}
          >
            <span>{zoomPercent}%</span>
            <span className="visually-hidden"> zoom — reset to 100%</span>
          </button>
          <button
            type="button"
            className="secondary-button tree-fullscreen-zoom-btn"
            aria-label="Zoom in"
            disabled={zoom >= MAX_ZOOM}
            onClick={handleZoomIn}
          >
            <span aria-hidden="true">+</span>
          </button>
        </div>

        <p className="visually-hidden" role="status" aria-live="polite">
          Tree zoom {zoomPercent}%
        </p>

        <div className="story-card tree-fullscreen-footer-card">
          <div className="tree-fullscreen-progress-row">
            <strong className="tree-fullscreen-stage-title">{treeState.stage.title}</strong>
            <span className="tree-fullscreen-progress-meta">
              {nextStage
                ? `${treeState.remainingToNextStage} more ★ to ${nextStage.title}`
                : "Top tree stage reached!"}
            </span>
          </div>
          <div className="tree-progress-track" aria-hidden="true">
            <div
              className="tree-progress-fill"
              style={{
                width: `${Math.max(progressPercent, treeState.totalOnTimeCompletions > 0 ? 8 : 4)}%`
              }}
            />
          </div>
          <div className="tree-fullscreen-actions">
            <button
              type="button"
              className="secondary-button tree-fullscreen-action-btn"
              onClick={onOpenDetails}
            >
              Tree Details
            </button>
            <button
              type="button"
              className="primary-button tree-fullscreen-action-btn"
              onClick={onClose}
            >
              Done
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
