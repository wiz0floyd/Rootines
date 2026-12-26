import {
  useCallback,
  useEffect,
  useId,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type PointerEvent as ReactPointerEvent
} from "react";
import {
  SketchStrokeCodec,
  isPhotoIconData,
  type CustomSketchIcon,
  type CustomSketchStroke,
  type SketchPoint,
  type SketchStrokeWidthCode
} from "@rootines/domain";
import {
  ERASER_WIDTH_MULTIPLIER,
  SKETCH_COLOR_HEX,
  SKETCH_INK_HEX,
  SKETCH_PAPER_HEX
} from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";
import "./drawing.css";

export interface SketchCanvasModalProps {
  isOpen: boolean;
  editingIcon: CustomSketchIcon | null;
  householdId: string;
  userId: string;
  onClose: () => void;
  onSave: (icon: CustomSketchIcon, asCopy: boolean) => Promise<void>;
}

const PALETTE_ORDER: ReadonlyArray<{ key: string; label: string; ariaLabel: string }> = [
  { key: "ink", label: "Graphite", ariaLabel: "Ink color" },
  { key: "coral", label: "Coral", ariaLabel: "Coral color" },
  { key: "tangerine", label: "Tangerine", ariaLabel: "Tangerine color" },
  { key: "gold", label: "Gold", ariaLabel: "Gold color" },
  { key: "mint", label: "Mint", ariaLabel: "Mint color" },
  { key: "sky", label: "Sky", ariaLabel: "Sky color" },
  { key: "periwinkle", label: "Periwinkle", ariaLabel: "Periwinkle color" },
  { key: "berry", label: "Berry", ariaLabel: "Berry color" },
  { key: "lavender", label: "Lavender", ariaLabel: "Lavender color" },
  { key: "eraser", label: "Eraser", ariaLabel: "Eraser tool" }
];

const BRUSH_SIZES: ReadonlyArray<{
  code: SketchStrokeWidthCode;
  label: string;
  ariaLabel: string;
  fractionOfSize: number;
}> = [
  { code: "s", label: "Small", ariaLabel: "Small brush", fractionOfSize: 0.04 },
  { code: "m", label: "Medium", ariaLabel: "Medium brush", fractionOfSize: 0.07 },
  { code: "l", label: "Large", ariaLabel: "Large brush", fractionOfSize: 0.11 }
];

const FALLBACK_CANVAS_SIZE = 280;
const MAX_LABEL_LENGTH = 30;
const DEFAULT_DRAWING_LABEL = "My Drawing";

function createSketchUuid(): string {
  const cryptoObj = globalThis.crypto;
  if (cryptoObj && typeof cryptoObj.randomUUID === "function") {
    return cryptoObj.randomUUID();
  }
  if (cryptoObj && typeof cryptoObj.getRandomValues === "function") {
    const bytes = new Uint8Array(16);
    cryptoObj.getRandomValues(bytes);
    bytes[6] = ((bytes[6] ?? 0) & 0x0f) | 0x40;
    bytes[8] = ((bytes[8] ?? 0) & 0x3f) | 0x80;
    const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
  }
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = Math.floor(Math.random() * 16);
    const v = c === "x" ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

function clamp01(value: number): number {
  if (!Number.isFinite(value)) return 0;
  return Math.min(Math.max(value, 0), 1);
}

function decodeInitialStrokes(icon: CustomSketchIcon | null): CustomSketchStroke[] {
  if (!icon || isPhotoIconData(icon.strokesData)) return [];
  return SketchStrokeCodec.decode(icon.strokesData ?? "");
}

function resolveStrokeColor(colorKey: string): string {
  if (colorKey === "eraser") return SKETCH_PAPER_HEX;
  if (colorKey === "ink") return SKETCH_INK_HEX;
  return SKETCH_COLOR_HEX[colorKey] ?? SKETCH_INK_HEX;
}

function resolveLineWidthPx(
  widthCode: SketchStrokeWidthCode,
  sizeCssPx: number,
  colorKey: string
): number {
  const match = BRUSH_SIZES.find((b) => b.code === widthCode);
  const base = Math.max(2, (match?.fractionOfSize ?? 0.07) * sizeCssPx);
  return colorKey === "eraser" ? base * ERASER_WIDTH_MULTIPLIER : base;
}

export function SketchCanvasModal({
  isOpen,
  editingIcon,
  householdId,
  userId,
  onClose,
  onSave
}: SketchCanvasModalProps) {
  const labelInputId = useId();
  const canvasHintId = useId();
  const discardTitleId = useId();

  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const canvasWrapRef = useRef<HTMLDivElement | null>(null);
  const cssSizeRef = useRef<number>(FALLBACK_CANVAS_SIZE);
  const activeStrokeRef = useRef<CustomSketchStroke | null>(null);
  const activePointerIdRef = useRef<number | null>(null);
  const strokesRef = useRef<CustomSketchStroke[]>([]);
  const rafIdRef = useRef<number | null>(null);

  const [label, setLabel] = useState(DEFAULT_DRAWING_LABEL);
  const [strokes, setStrokes] = useState<CustomSketchStroke[]>([]);
  const [undoStack, setUndoStack] = useState<CustomSketchStroke[][]>([]);
  const [redoStack, setRedoStack] = useState<CustomSketchStroke[][]>([]);
  const [selectedColor, setSelectedColor] = useState<string>("coral");
  const [selectedWidth, setSelectedWidth] = useState<SketchStrokeWidthCode>("m");
  const [toolsCollapsed, setToolsCollapsed] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [showDiscardConfirm, setShowDiscardConfirm] = useState(false);
  const [isSaving, setIsSaving] = useState(false);

  const [initialSnapshot, setInitialSnapshot] = useState<{ label: string; encoded: string }>({
    label: DEFAULT_DRAWING_LABEL,
    encoded: ""
  });

  strokesRef.current = strokes;

  // Reset modal session synchronously whenever opened or target icon changes to avoid any flash.
  useLayoutEffect(() => {
    if (!isOpen) return;
    const loadedStrokes = decodeInitialStrokes(editingIcon);
    const loadedLabel = editingIcon ? editingIcon.label : DEFAULT_DRAWING_LABEL;
    setLabel(loadedLabel);
    setStrokes(loadedStrokes);
    strokesRef.current = loadedStrokes;
    setUndoStack([]);
    setRedoStack([]);
    setSelectedColor("coral");
    setSelectedWidth("m");
    setErrorMessage(null);
    setShowDiscardConfirm(false);
    setIsSaving(false);
    activeStrokeRef.current = null;
    activePointerIdRef.current = null;
    setInitialSnapshot({
      label: loadedLabel,
      encoded: SketchStrokeCodec.encode(loadedStrokes)
    });
  }, [isOpen, editingIcon]);

  const drawCanvas = useCallback(
    (strokeList: readonly CustomSketchStroke[], inProgress?: CustomSketchStroke | null) => {
      const canvas = canvasRef.current;
      if (!canvas) return;
      const ctx = canvas.getContext("2d");
      if (!ctx) return;

      const size = cssSizeRef.current > 0 ? cssSizeRef.current : FALLBACK_CANVAS_SIZE;
      const dpr = Math.max(1, window.devicePixelRatio || 1);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

      // Fixed warm cream sketchbook paper across all 4 themes so ink & eraser stay legible
      ctx.fillStyle = SKETCH_PAPER_HEX;
      ctx.fillRect(0, 0, size, size);

      const traceSmoothStroke = (pts: readonly SketchPoint[], offsetX = 0, offsetY = 0) => {
        const start = pts[0];
        if (!start) return;
        ctx.beginPath();
        ctx.moveTo(start.x * size + offsetX, start.y * size + offsetY);
        if (pts.length === 2) {
          const second = pts[1]!;
          ctx.lineTo(second.x * size + offsetX, second.y * size + offsetY);
        } else {
          for (let i = 1; i < pts.length - 1; i++) {
            const curr = pts[i]!;
            const next = pts[i + 1]!;
            const midX = ((curr.x + next.x) / 2) * size + offsetX;
            const midY = ((curr.y + next.y) / 2) * size + offsetY;
            if (typeof ctx.quadraticCurveTo === "function") {
              ctx.quadraticCurveTo(curr.x * size + offsetX, curr.y * size + offsetY, midX, midY);
            } else {
              ctx.lineTo(midX, midY);
            }
          }
          const last = pts[pts.length - 1]!;
          ctx.lineTo(last.x * size + offsetX, last.y * size + offsetY);
        }
        ctx.stroke();
      };

      const toRender = inProgress ? [...strokeList, inProgress] : strokeList;
      for (const stroke of toRender) {
        const first = stroke.points[0];
        if (!first) continue;
        const strokeColor = resolveStrokeColor(stroke.colorKey);
        const lineWidth = resolveLineWidthPx(stroke.widthCode, size, stroke.colorKey);
        const isEraser = stroke.colorKey === "eraser";

        ctx.strokeStyle = strokeColor;
        ctx.fillStyle = strokeColor;
        ctx.lineCap = "round";
        ctx.lineJoin = "round";

        if (stroke.points.length === 1) {
          ctx.globalAlpha = 1;
          ctx.beginPath();
          ctx.arc(first.x * size, first.y * size, lineWidth / 2, 0, Math.PI * 2);
          ctx.fill();
        } else if (isEraser) {
          ctx.globalAlpha = 1;
          ctx.lineWidth = lineWidth;
          traceSmoothStroke(stroke.points);
        } else {
          // Authentic 3-pass wax colored-pencil stroke matching Android CustomSketchIconCanvas
          ctx.globalAlpha = 0.24;
          ctx.lineWidth = lineWidth * 1.18;
          traceSmoothStroke(stroke.points);

          ctx.globalAlpha = 0.92;
          ctx.lineWidth = lineWidth;
          traceSmoothStroke(stroke.points);

          ctx.globalAlpha = 0.16;
          ctx.lineWidth = Math.max(1, lineWidth * 0.42);
          traceSmoothStroke(stroke.points, 0.7, -0.7);
          ctx.globalAlpha = 1;
        }
      }
      ctx.globalAlpha = 1;
    },
    []
  );

  const ensureCanvasReady = useCallback(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const rect = canvas.getBoundingClientRect();
    const wrapRect = canvasWrapRef.current?.getBoundingClientRect();
    const measured =
      rect.width > 0 && rect.height > 0
        ? Math.min(rect.width, rect.height)
        : wrapRect && wrapRect.width > 0 && wrapRect.height > 0
          ? Math.min(wrapRect.width, wrapRect.height)
          : FALLBACK_CANVAS_SIZE;

    const dpr = Math.max(1, window.devicePixelRatio || 1);
    const targetPx = Math.max(1, Math.round(measured * dpr));

    if (canvas.width !== targetPx || canvas.height !== targetPx || cssSizeRef.current !== measured) {
      canvas.width = targetPx;
      canvas.height = targetPx;
      cssSizeRef.current = measured;
    }
    drawCanvas(strokesRef.current, activeStrokeRef.current);
  }, [drawCanvas]);

  // Redraw canvas whenever strokes change.
  useEffect(() => {
    if (!isOpen) return;
    drawCanvas(strokes, activeStrokeRef.current);
  }, [isOpen, strokes, drawCanvas]);

  // Keep canvas sized via ResizeObserver without tearing down on every stroke.
  useEffect(() => {
    if (!isOpen) return;
    ensureCanvasReady();

    const target = canvasWrapRef.current;
    let resizeObserver: ResizeObserver | null = null;

    if (target && typeof ResizeObserver !== "undefined") {
      resizeObserver = new ResizeObserver(() => {
        if (rafIdRef.current !== null) {
          cancelAnimationFrame(rafIdRef.current);
        }
        rafIdRef.current = requestAnimationFrame(() => {
          rafIdRef.current = null;
          ensureCanvasReady();
        });
      });
      resizeObserver.observe(target);
    }

    return () => {
      resizeObserver?.disconnect();
      if (rafIdRef.current !== null) {
        cancelAnimationFrame(rafIdRef.current);
        rafIdRef.current = null;
      }
    };
  }, [isOpen, ensureCanvasReady]);

  const encodedCurrent = useMemo(() => SketchStrokeCodec.encode(strokes), [strokes]);
  const isDirty = useMemo(() => {
    return (
      encodedCurrent !== initialSnapshot.encoded ||
      label.trim() !== initialSnapshot.label.trim()
    );
  }, [encodedCurrent, initialSnapshot, label]);

  const toNormalizedPoint = (event: ReactPointerEvent<HTMLCanvasElement>): SketchPoint => {
    const canvas = event.currentTarget;
    const rect = canvas.getBoundingClientRect();
    const width = rect.width > 0 ? rect.width : FALLBACK_CANVAS_SIZE;
    const height = rect.height > 0 ? rect.height : FALLBACK_CANVAS_SIZE;
    const left = rect.width > 0 ? rect.left : 0;
    const top = rect.height > 0 ? rect.top : 0;
    return {
      x: clamp01((event.clientX - left) / width),
      y: clamp01((event.clientY - top) / height)
    };
  };

  const handlePointerDown = (event: ReactPointerEvent<HTMLCanvasElement>) => {
    if (event.pointerType === "mouse" && event.button !== 0 && event.button !== undefined) {
      return;
    }
    const pointerId = event.pointerId ?? 0;
    // Single-pointer isolation: ignore palm/second-finger touches while drawing.
    if (activePointerIdRef.current !== null) {
      return;
    }
    if (strokes.length >= SketchStrokeCodec.MAX_STROKES) {
      setErrorMessage(
        `You reached the maximum of ${SketchStrokeCodec.MAX_STROKES} strokes. Undo or clear to draw more.`
      );
      return;
    }
    ensureCanvasReady();
    activePointerIdRef.current = pointerId;
    try {
      event.currentTarget.setPointerCapture?.(pointerId);
    } catch {
      // Ignore synthetic events where pointer capture is unavailable (e.g. jsdom).
    }
    const pt = toNormalizedPoint(event);
    const nextStroke: CustomSketchStroke = {
      colorKey: selectedColor,
      widthCode: selectedWidth,
      points: [pt]
    };
    activeStrokeRef.current = nextStroke;
    setErrorMessage(null);
    drawCanvas(strokes, nextStroke);
  };

  const handlePointerMove = (event: ReactPointerEvent<HTMLCanvasElement>) => {
    const pointerId = event.pointerId ?? 0;
    if (activePointerIdRef.current === null || pointerId !== activePointerIdRef.current) {
      return;
    }
    const active = activeStrokeRef.current;
    if (!active) return;
    const pt = toNormalizedPoint(event);
    const prev = active.points[active.points.length - 1];
    if (prev && Math.hypot(pt.x - prev.x, pt.y - prev.y) < 0.008) {
      return;
    }
    active.points.push(pt);
    drawCanvas(strokes, active);
  };

  const finishActiveStroke = (event: ReactPointerEvent<HTMLCanvasElement>) => {
    const pointerId = event.pointerId ?? 0;
    if (activePointerIdRef.current === null || pointerId !== activePointerIdRef.current) {
      return;
    }
    const active = activeStrokeRef.current;
    activeStrokeRef.current = null;
    activePointerIdRef.current = null;
    try {
      event.currentTarget.releasePointerCapture?.(pointerId);
    } catch {
      // Ignore when pointer capture was not active.
    }
    if (!active || active.points.length === 0) return;

    setUndoStack((prev) => [...prev, strokes]);
    setRedoStack([]);
    setStrokes((prev) => {
      if (prev.length >= SketchStrokeCodec.MAX_STROKES) return prev;
      return [...prev, active];
    });
  };

  const handlePointerCancel = (event: ReactPointerEvent<HTMLCanvasElement>) => {
    const pointerId = event.pointerId ?? 0;
    if (activePointerIdRef.current === null || pointerId !== activePointerIdRef.current) {
      return;
    }
    activeStrokeRef.current = null;
    activePointerIdRef.current = null;
    try {
      event.currentTarget.releasePointerCapture?.(pointerId);
    } catch {
      // Ignore when pointer capture was not active.
    }
    drawCanvas(strokes, null);
  };

  const canUndo = undoStack.length > 0 || strokes.length > 0;

  const handleUndo = () => {
    if (undoStack.length > 0) {
      const previous = undoStack[undoStack.length - 1];
      if (!previous) return;
      setUndoStack((prev) => prev.slice(0, -1));
      setRedoStack((prev) => [...prev, strokes]);
      setStrokes(previous);
      setErrorMessage(null);
      return;
    }
    if (strokes.length > 0) {
      // Allow undoing pre-existing saved strokes when editing an existing drawing
      setRedoStack((prev) => [...prev, strokes]);
      setStrokes((prev) => prev.slice(0, -1));
      setErrorMessage(null);
    }
  };

  const handleRedo = () => {
    if (redoStack.length === 0) return;
    const next = redoStack[redoStack.length - 1];
    if (!next) return;
    setRedoStack((prev) => prev.slice(0, -1));
    setUndoStack((prev) => [...prev, strokes]);
    setStrokes(next);
    setErrorMessage(null);
  };

  const handleClear = () => {
    if (strokes.length === 0) return;
    setUndoStack((prev) => [...prev, strokes]);
    setRedoStack([]);
    setStrokes([]);
    setErrorMessage(null);
  };

  const handleRequestClose = () => {
    if (isSaving) return;
    if (!isDirty) {
      onClose();
      return;
    }
    setShowDiscardConfirm(true);
  };

  const handleSave = async (asCopy: boolean) => {
    const encoded = SketchStrokeCodec.encode(strokes);
    if (strokes.length === 0 || encoded.length === 0) {
      setErrorMessage("Draw at least one stroke before saving.");
      return;
    }
    const decodedCount = SketchStrokeCodec.decode(encoded).length;
    const nonEmptyCount = strokes.filter((s) => s.points.length > 0).length;
    if (encoded.length > SketchStrokeCodec.MAX_ENCODED_LENGTH || decodedCount < nonEmptyCount) {
      setErrorMessage(
        "This drawing is too detailed to save without losing strokes. Undo a few strokes and try again."
      );
      return;
    }

    const rawTrimmed = label.trim() || DEFAULT_DRAWING_LABEL;
    const labelWithCopy =
      asCopy && editingIcon && rawTrimmed.toLowerCase() === editingIcon.label.trim().toLowerCase()
        ? `${rawTrimmed.slice(0, MAX_LABEL_LENGTH - 7).trim()} (Copy)`
        : rawTrimmed;
    const trimmedLabel = labelWithCopy.slice(0, MAX_LABEL_LENGTH) || DEFAULT_DRAWING_LABEL;
    const preserveId = !asCopy && editingIcon !== null;
    const iconToSave: CustomSketchIcon = {
      id: preserveId ? editingIcon.id : createSketchUuid(),
      householdId: preserveId ? editingIcon.householdId : householdId,
      createdByUserId: preserveId ? editingIcon.createdByUserId : userId,
      label: trimmedLabel,
      iconType: "vector",
      strokesData: encoded
    };

    setIsSaving(true);
    setErrorMessage(null);
    try {
      await onSave(iconToSave, asCopy);
    } catch (err) {
      setErrorMessage(
        err instanceof Error ? err.message : "Could not save your drawing. Please try again."
      );
    } finally {
      setIsSaving(false);
    }
  };

  return (
    <ModalSheet
      isOpen={isOpen}
      title={editingIcon ? "Edit Drawing" : "New Drawing"}
      onClose={handleRequestClose}
      testId="sketch-canvas-modal"
      footer={
        showDiscardConfirm ? (
          <div
            className="sketch-discard-box"
            role="alertdialog"
            aria-labelledby={discardTitleId}
          >
            <h3 id={discardTitleId} className="sketch-discard-title">
              Discard changes?
            </h3>
            <p className="card-copy">
              You have unsaved edits to this drawing. Keep drawing to save them, or discard your
              changes.
            </p>
            <div className="sketch-discard-actions">
              <button
                type="button"
                className="secondary-button"
                onClick={() => setShowDiscardConfirm(false)}
              >
                Keep Drawing
              </button>
              <button
                type="button"
                className="danger-button"
                onClick={() => {
                  setShowDiscardConfirm(false);
                  onClose();
                }}
              >
                Discard Changes
              </button>
            </div>
          </div>
        ) : (
          <div className="modal-footer-stack">
            {errorMessage && (
              <div className="inline-alert inline-alert--error" role="alert">
                {errorMessage}
              </div>
            )}
            <div className="drawing-modal-actions">
              {editingIcon !== null ? (
                <button
                  type="button"
                  className="secondary-button"
                  onClick={() => void handleSave(true)}
                  disabled={isSaving}
                >
                  Save as Copy
                </button>
              ) : (
                <button
                  type="button"
                  className="secondary-button"
                  onClick={handleRequestClose}
                  disabled={isSaving}
                >
                  Cancel
                </button>
              )}
              <button
                type="button"
                className="primary-button"
                onClick={() => void handleSave(false)}
                disabled={isSaving}
              >
                {isSaving ? "Saving…" : "Save"}
              </button>
            </div>
          </div>
        )
      }
    >
      <p id={canvasHintId} className="form-hint">
        Draw inside the circle using touch, mouse, or pen. Use Undo, Redo, or Clear below.
      </p>

      <div ref={canvasWrapRef} className="sketch-canvas-wrap" data-canvas-shape="circle">
        <canvas
          ref={canvasRef}
          className="sketch-canvas"
          aria-label="Drawing canvas"
          aria-describedby={canvasHintId}
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={finishActiveStroke}
          onPointerCancel={handlePointerCancel}
        />
        {strokes.length === 0 && (
          <span className="sketch-empty-prompt" aria-hidden="true">
            Draw here with your finger!
          </span>
        )}
      </div>

      <div className="sketch-status-bar">
        <p className="sketch-stroke-count">
          Strokes: {strokes.length} / {SketchStrokeCodec.MAX_STROKES}
        </p>
        <button
          type="button"
          className="choice-pill sketch-tools-toggle"
          aria-expanded={!toolsCollapsed}
          onClick={() => setToolsCollapsed((prev) => !prev)}
        >
          {toolsCollapsed ? "Show Tools" : "Hide Tools"}
        </button>
      </div>

      <div className="sketch-actions" role="group" aria-label="Canvas actions">
        <button
          type="button"
          className="secondary-button"
          onClick={handleUndo}
          disabled={!canUndo || isSaving}
        >
          Undo
        </button>
        <button
          type="button"
          className="secondary-button"
          onClick={handleRedo}
          disabled={redoStack.length === 0 || isSaving}
        >
          Redo
        </button>
        <button
          type="button"
          className="secondary-button"
          onClick={handleClear}
          disabled={strokes.length === 0 || isSaving}
        >
          Clear
        </button>
      </div>

      {!toolsCollapsed && (
        <>
          <div className="sketch-tool-section">
            <h3 className="sketch-section-label">
              Colors and eraser ·{" "}
              {PALETTE_ORDER.find((p) => p.key === selectedColor)?.label ?? "Coral"}
            </h3>
            <div className="sketch-palette" role="group" aria-label="Color palette">
              {PALETTE_ORDER.map((swatch) => {
                const isSelected = selectedColor === swatch.key;
                const dotStyle =
                  swatch.key === "eraser"
                    ? undefined
                    : {
                        backgroundColor:
                          swatch.key === "ink"
                            ? SKETCH_INK_HEX
                            : (SKETCH_COLOR_HEX[swatch.key] ?? SKETCH_INK_HEX)
                      };
                return (
                  <button
                    key={swatch.key}
                    type="button"
                    className="sketch-swatch"
                    aria-label={swatch.ariaLabel}
                    aria-pressed={isSelected}
                    title={swatch.label}
                    onClick={() => setSelectedColor(swatch.key)}
                  >
                    <span
                      aria-hidden="true"
                      className={
                        swatch.key === "eraser"
                          ? "sketch-swatch-dot sketch-swatch-dot--eraser"
                          : "sketch-swatch-dot"
                      }
                      style={dotStyle}
                    />
                    <span className="visually-hidden">{swatch.label}</span>
                    {isSelected && (
                      <>
                        <span aria-hidden="true" className="sketch-swatch-check">
                          ✓
                        </span>
                        <span className="visually-hidden"> (selected)</span>
                      </>
                    )}
                  </button>
                );
              })}
            </div>
          </div>

          <div className="sketch-tool-section">
            <h3 className="sketch-section-label">Brush size</h3>
            <div className="sketch-brush-row" role="group" aria-label="Brush sizes">
              {BRUSH_SIZES.map((brush) => {
                const isSelected = selectedWidth === brush.code;
                const activeDotColor =
                  selectedColor === "eraser"
                    ? undefined
                    : resolveStrokeColor(selectedColor);
                return (
                  <button
                    key={brush.code}
                    type="button"
                    className="choice-pill sketch-brush-btn"
                    aria-label={brush.ariaLabel}
                    aria-pressed={isSelected}
                    onClick={() => setSelectedWidth(brush.code)}
                  >
                    <span
                      aria-hidden="true"
                      className={`sketch-brush-dot sketch-brush-dot--${brush.code}`}
                      style={activeDotColor ? { backgroundColor: activeDotColor } : undefined}
                    />
                    <span>{brush.label}</span>
                    {isSelected && (
                      <>
                        <span aria-hidden="true">✓</span>
                        <span className="visually-hidden"> (selected)</span>
                      </>
                    )}
                  </button>
                );
              })}
            </div>
          </div>
        </>
      )}

      <div className="form-field">
        <label htmlFor={labelInputId} className="form-label">
          Drawing name
        </label>
        <input
          id={labelInputId}
          type="text"
          className="text-input"
          value={label}
          maxLength={MAX_LABEL_LENGTH}
          onChange={(e) => setLabel(e.target.value)}
          placeholder="My Drawing"
        />
      </div>
    </ModalSheet>
  );
}
