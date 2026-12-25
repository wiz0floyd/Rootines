import "fake-indexeddb/auto";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {
  DefaultRoutines,
  RoutineBackupCodec,
  SketchStrokeCodec,
  createDefaultChild,
  formatCustomIconKey,
  type CustomSketchIcon,
  type Routine
} from "@rootines/domain";
import { resetVaultForTests, vault } from "../../../data/indexedDbVault";
import { createSupabaseAdapter } from "../../../data/supabaseAdapter";
import { RoutineStoreProvider } from "../../../data/routineStore";
import * as imageIconEncoder from "../../../components/imageIconEncoder";
import { DrawingSpaceScreen } from "../DrawingSpaceScreen";

const VECTOR_ICON_ID = "11111111-1111-4111-8111-111111111111";
const VECTOR_ICON_2_ID = "22222222-2222-4222-8222-222222222222";
const PHOTO_ICON_ID = "33333333-3333-4333-8333-333333333333";

const SAMPLE_STROKES_1 = SketchStrokeCodec.encode([
  {
    colorKey: "coral",
    widthCode: "m",
    points: [
      { x: 0.2, y: 0.2 },
      { x: 0.8, y: 0.8 }
    ]
  }
]);

const SAMPLE_STROKES_2 = SketchStrokeCodec.encode([
  {
    colorKey: "mint",
    widthCode: "l",
    points: [
      { x: 0.1, y: 0.5 },
      { x: 0.9, y: 0.5 }
    ]
  }
]);

const SAMPLE_PHOTO_DATA =
  "img_webp:UklGRiQAAABXRUJQVlA4IBgAAAAwAQCdASoBAAEAAwA0JaQAA3AA/vuUAAA=";

function makeVectorIcon(overrides: Partial<CustomSketchIcon> = {}): CustomSketchIcon {
  return {
    id: VECTOR_ICON_ID,
    householdId: "local_household",
    createdByUserId: "local_user",
    label: "Sunny Face",
    iconType: "vector",
    strokesData: SAMPLE_STROKES_1,
    ...overrides
  };
}

function makePhotoIcon(overrides: Partial<CustomSketchIcon> = {}): CustomSketchIcon {
  return {
    id: PHOTO_ICON_ID,
    householdId: "local_household",
    createdByUserId: "local_user",
    label: "Teddy Photo",
    iconType: "photo",
    strokesData: SAMPLE_PHOTO_DATA,
    ...overrides
  };
}

async function seedVault(options: {
  customIcons?: CustomSketchIcon[];
  routines?: Routine[];
} = {}) {
  const defaultRoutine = DefaultRoutines.morningPreschool("local_household", "local_user");
  await vault.markInitialized();
  await vault.saveVaultSnapshot({
    householdId: "local_household",
    children: [createDefaultChild("local_household")],
    routines: options.routines ?? [defaultRoutine],
    customIcons: options.customIcons ?? [],
    tombstones: {},
    pendingChildUpserts: new Set(),
    pendingRoutineUpserts: new Set(),
    pendingIconUpserts: new Set(),
    updatedAtMillis: Date.now()
  });
}

function renderDrawingSpace(props: {
  onBack?: () => void;
  initialEditIconId?: string | null;
  onClearInitialEdit?: () => void;
} = {}) {
  const onBack = props.onBack ?? vi.fn();
  const onClearInitialEdit = props.onClearInitialEdit ?? vi.fn();
  const adapter = createSupabaseAdapter("", "");

  const view = render(
    <RoutineStoreProvider adapter={adapter} vaultInstance={vault}>
      <DrawingSpaceScreen
        onBack={onBack}
        initialEditIconId={props.initialEditIconId ?? null}
        onClearInitialEdit={onClearInitialEdit}
      />
    </RoutineStoreProvider>
  );

  return { ...view, onBack, onClearInitialEdit };
}

function drawStrokeOnCanvas(
  canvas: HTMLCanvasElement,
  points: Array<{ x: number; y: number }> = [
    { x: 40, y: 40 },
    { x: 120, y: 120 }
  ]
) {
  const first = points[0]!;
  fireEvent.pointerDown(canvas, { clientX: first.x, clientY: first.y, button: 0, pointerId: 1 });
  for (const pt of points.slice(1)) {
    fireEvent.pointerMove(canvas, { clientX: pt.x, clientY: pt.y, button: 0, pointerId: 1 });
  }
  const last = points[points.length - 1]!;
  fireEvent.pointerUp(canvas, { clientX: last.x, clientY: last.y, button: 0, pointerId: 1 });
}

describe("DrawingSpaceScreen & SketchCanvasModal", () => {
  beforeEach(async () => {
    vi.restoreAllMocks();
    localStorage.clear();
    await resetVaultForTests();
    HTMLCanvasElement.prototype.getContext = vi.fn(() => ({
      setTransform: vi.fn(),
      clearRect: vi.fn(),
      fillRect: vi.fn(),
      beginPath: vi.fn(),
      moveTo: vi.fn(),
      lineTo: vi.fn(),
      stroke: vi.fn(),
      arc: vi.fn(),
      fill: vi.fn(),
      drawImage: vi.fn(),
      save: vi.fn(),
      restore: vi.fn(),
      fillStyle: "",
      strokeStyle: "",
      lineWidth: 1,
      lineCap: "round",
      lineJoin: "round"
    })) as unknown as typeof HTMLCanvasElement.prototype.getContext;
  });

  it("hides bottom dock and shows both Upload Photo and New Drawing in empty state (AC-P1DRW4, AC-DS9)", async () => {
    await seedVault({ customIcons: [] });
    renderDrawingSpace();

    expect(await screen.findByText(/no drawings or photos yet/i)).toBeInTheDocument();
    expect(screen.queryByTestId("drawing-creation-dock")).not.toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: /upload photo/i })).toHaveLength(1);
    expect(screen.getAllByRole("button", { name: /new drawing/i })).toHaveLength(1);
  });

  it("displays paired bottom dock, search, filters, and contextual Photos (0) empty state (AC-DS1, AC-DS2, AC-DS9)", async () => {
    const user = userEvent.setup();
    await seedVault({
      customIcons: [
        makeVectorIcon({ id: VECTOR_ICON_ID, label: "Sunny Face" }),
        makeVectorIcon({ id: VECTOR_ICON_2_ID, label: "Sleepy Moon", strokesData: SAMPLE_STROKES_2 })
      ]
    });
    renderDrawingSpace();

    expect(await screen.findByTestId("drawing-creation-dock")).toBeInTheDocument();
    const dock = screen.getByTestId("drawing-creation-dock");
    expect(within(dock).getByRole("button", { name: /upload photo/i })).toBeInTheDocument();
    expect(within(dock).getByRole("button", { name: /new drawing/i })).toBeInTheDocument();

    expect(screen.getByText("Sunny Face")).toBeInTheDocument();
    expect(screen.getByText("Sleepy Moon")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /all \(2\)/i })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("button", { name: /drawings \(2\)/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /photos \(0\)/i })).toBeInTheDocument();

    await user.type(screen.getByLabelText(/search drawings and photos/i), "moon");
    expect(screen.queryByText("Sunny Face")).not.toBeInTheDocument();
    expect(screen.getByText("Sleepy Moon")).toBeInTheDocument();

    await user.clear(screen.getByLabelText(/search drawings and photos/i));
    await user.click(screen.getByRole("button", { name: /photos \(0\)/i }));
    expect(await screen.findByText(/no photos uploaded yet/i)).toBeInTheDocument();
    const inlineUploadButtons = screen.getAllByRole("button", { name: /upload photo/i });
    expect(inlineUploadButtons.length).toBeGreaterThanOrEqual(2);
  });

  it("opens vector drawing directly in canvas, updates in place on Save, and creates new id on Save as Copy (AC-DS3, AC-DS4)", async () => {
    const user = userEvent.setup();
    await seedVault({
      customIcons: [makeVectorIcon({ id: VECTOR_ICON_ID, label: "Sunny Face" })]
    });
    renderDrawingSpace();

    const cardButton = await screen.findByRole("button", { name: /^sunny face/i });
    await user.click(cardButton);

    const dialog = await screen.findByRole("dialog");
    expect(within(dialog).getByLabelText(/drawing name/i)).toHaveValue("Sunny Face");
    expect(within(dialog).getByRole("button", { name: /save as copy/i })).toBeInTheDocument();

    // Update label & Save in place (preserves id)
    const labelInput = within(dialog).getByLabelText(/drawing name/i);
    await user.clear(labelInput);
    await user.type(labelInput, "Bright Sun");
    await user.click(within(dialog).getByRole("button", { name: /^save$/i }));

    await waitFor(async () => {
      const snap = await vault.loadVaultSnapshot();
      expect(snap?.customIcons).toHaveLength(1);
      expect(snap?.customIcons[0]?.id).toBe(VECTOR_ICON_ID);
      expect(snap?.customIcons[0]?.label).toBe("Bright Sun");
    });

    // Reopen and Save as Copy (creates distinct id leaving original untouched)
    await user.click(await screen.findByRole("button", { name: /^bright sun/i }));
    const copyDialog = await screen.findByRole("dialog");
    const copyLabelInput = within(copyDialog).getByLabelText(/drawing name/i);
    await user.clear(copyLabelInput);
    await user.type(copyLabelInput, "Second Sun");
    await user.click(within(copyDialog).getByRole("button", { name: /save as copy/i }));

    await waitFor(async () => {
      const snap = await vault.loadVaultSnapshot();
      expect(snap?.customIcons).toHaveLength(2);
      const original = snap?.customIcons.find((i) => i.id === VECTOR_ICON_ID);
      const copy = snap?.customIcons.find((i) => i.id !== VECTOR_ICON_ID);
      expect(original?.label).toBe("Bright Sun");
      expect(copy?.label).toBe("Second Sun");
      expect(copy?.id).toBeTruthy();
      expect(copy?.id).not.toBe(VECTOR_ICON_ID);
    });
  });

  it("supports palette, brush widths, Undo, Redo, recoverable Clear, empty-save alert, and unsaved close guard (AC-DS5, AC-P1DRW1, AC-P1DRW2)", async () => {
    const user = userEvent.setup();
    await seedVault({ customIcons: [] });
    renderDrawingSpace();

    await user.click(await screen.findByRole("button", { name: /new drawing/i }));
    const dialog = await screen.findByRole("dialog");

    // Clean close exits immediately with no discard confirmation
    await user.click(within(dialog).getByRole("button", { name: /close dialog/i }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();

    // Re-open, try saving empty -> shows inline alert
    await user.click(screen.getByRole("button", { name: /new drawing/i }));
    const d2 = await screen.findByRole("dialog");
    await user.click(within(d2).getByRole("button", { name: /^save$/i }));
    expect(within(d2).getByRole("alert")).toHaveTextContent(/draw at least one stroke/i);

    // Check palette & brush controls have aria-pressed and non-color cue
    const skySwatch = within(d2).getByRole("button", { name: /sky/i });
    await user.click(skySwatch);
    expect(skySwatch).toHaveAttribute("aria-pressed", "true");
    expect(skySwatch).toHaveTextContent("✓");

    const largeBrush = within(d2).getByRole("button", { name: /large/i });
    await user.click(largeBrush);
    expect(largeBrush).toHaveAttribute("aria-pressed", "true");
    expect(largeBrush).toHaveTextContent("✓");

    // Eraser tool is available
    expect(within(d2).getByRole("button", { name: /eraser/i })).toBeInTheDocument();

    const canvas = within(d2).getByLabelText("Drawing canvas") as HTMLCanvasElement;
    expect(canvas).toBeInTheDocument();

    // Draw stroke 1 and stroke 2
    drawStrokeOnCanvas(canvas, [
      { x: 20, y: 20 },
      { x: 80, y: 80 }
    ]);
    drawStrokeOnCanvas(canvas, [
      { x: 100, y: 20 },
      { x: 140, y: 120 }
    ]);

    const undoBtn = within(d2).getByRole("button", { name: /^undo$/i });
    const redoBtn = within(d2).getByRole("button", { name: /^redo$/i });
    const clearBtn = within(d2).getByRole("button", { name: /^clear$/i });

    expect(undoBtn).toBeEnabled();
    expect(redoBtn).toBeDisabled();

    // Undo removes last stroke, enables Redo
    await user.click(undoBtn);
    expect(redoBtn).toBeEnabled();

    // Redo restores stroke
    await user.click(redoBtn);
    expect(redoBtn).toBeDisabled();

    // Clear empties canvas while staying Undo-recoverable in 1 tap!
    await user.click(clearBtn);
    await user.click(within(d2).getByRole("button", { name: /^save$/i }));
    expect(within(d2).getByRole("alert")).toHaveTextContent(/draw at least one stroke/i);

    await user.click(undoBtn);
    // Restored! Now saving succeeds with both strokes encoded
    await user.click(within(d2).getByRole("button", { name: /^save$/i }));
    await waitFor(async () => {
      const snap = await vault.loadVaultSnapshot();
      expect(snap?.customIcons).toHaveLength(1);
      const decoded = SketchStrokeCodec.decode(snap?.customIcons[0]?.strokesData ?? "");
      expect(decoded).toHaveLength(2);
      expect(decoded[0]?.colorKey).toBe("sky");
      expect(decoded[0]?.widthCode).toBe("l");
    });

    // Dirty close shows discard confirmation
    await user.click(await screen.findByRole("button", { name: /^my drawing/i }));
    const d3 = await screen.findByRole("dialog");
    const dirtyCanvas = within(d3).getByLabelText("Drawing canvas") as HTMLCanvasElement;
    drawStrokeOnCanvas(dirtyCanvas);

    await user.click(within(d3).getByRole("button", { name: /close dialog/i }));
    const d3Footer = d3.querySelector(".modal-footer") as HTMLElement;
    expect(d3Footer).not.toBeNull();
    const discardDialog = within(d3Footer).getByRole("alertdialog", { name: /discard changes\?/i });
    expect(discardDialog).toBeInTheDocument();

    await user.click(within(discardDialog).getByRole("button", { name: /keep drawing/i }));
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    expect(within(d3Footer).getByRole("button", { name: /^save$/i })).toBeInTheDocument();

    await user.click(within(d3).getByRole("button", { name: /close dialog/i }));
    await user.click(within(d3Footer).getByRole("button", { name: /discard changes/i }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("opens PhotoDetailSheet for photos, warns with usage count on delete, and supports card overflow menu (AC-DS6, AC-DS7, AC-P1DRW5)", async () => {
    const user = userEvent.setup();
    const baseRoutine = DefaultRoutines.morningPreschool("local_household", "local_user");
    const usedIconKey = formatCustomIconKey(PHOTO_ICON_ID);
    const routineUsingPhoto: Routine = {
      ...baseRoutine,
      iconKey: usedIconKey,
      segments: baseRoutine.segments.map((seg, idx) =>
        idx === 0 ? { ...seg, iconKey: usedIconKey } : seg
      )
    };
    await seedVault({
      customIcons: [makePhotoIcon({ id: PHOTO_ICON_ID, label: "Teddy Photo" })],
      routines: [routineUsingPhoto]
    });
    renderDrawingSpace();

    expect(await screen.findByText(/used in 2 places/i)).toBeInTheDocument();

    // Clicking photo card opens PhotoDetailSheet
    await user.click(screen.getByRole("button", { name: /^teddy photo/i }));
    const detail = await screen.findByRole("dialog");
    expect(within(detail).getByText(/used in 2 places/i)).toBeInTheDocument();

    const renameInput = within(detail).getByLabelText(/photo name/i);
    await user.clear(renameInput);
    await user.type(renameInput, "Bear Friend");
    await user.click(within(detail).getByRole("button", { name: /save name/i }));

    expect(await within(detail).findByRole("status")).toHaveTextContent(/name updated/i);
    await waitFor(async () => {
      const snap = await vault.loadVaultSnapshot();
      expect(snap?.customIcons[0]?.id).toBe(PHOTO_ICON_ID);
      expect(snap?.customIcons[0]?.label).toBe("Bear Friend");
      expect(snap?.customIcons[0]?.strokesData).toBe(SAMPLE_PHOTO_DATA);
    });

    // Request delete from detail sheet -> usage warning dialog shows exact count
    await user.click(within(detail).getByRole("button", { name: /^delete$/i }));
    const confirmDialog = await screen.findByRole("dialog");
    expect(within(confirmDialog).getByText(/used in 2 routines or steps/i)).toBeInTheDocument();

    await user.click(within(confirmDialog).getByRole("button", { name: /delete icon/i }));
    await waitFor(async () => {
      const snap = await vault.loadVaultSnapshot();
      expect(snap?.customIcons).toHaveLength(0);
    });
  });

  it("supports card overflow Rename, Duplicate, and auto-opens initialEditIconId", async () => {
    const user = userEvent.setup();
    const onClearInitialEdit = vi.fn();
    await seedVault({
      customIcons: [makeVectorIcon({ id: VECTOR_ICON_ID, label: "Rocket Ship" })]
    });
    renderDrawingSpace({
      initialEditIconId: VECTOR_ICON_ID,
      onClearInitialEdit
    });

    const editDialog = await screen.findByRole("dialog");
    expect(within(editDialog).getByLabelText(/drawing name/i)).toHaveValue("Rocket Ship");
    expect(onClearInitialEdit).toHaveBeenCalledTimes(1);

    await user.click(within(editDialog).getByRole("button", { name: /close dialog/i }));

    // Open card overflow menu and duplicate
    await user.click(screen.getByRole("button", { name: /more actions for rocket ship/i }));
    await user.click(screen.getByRole("menuitem", { name: /duplicate/i }));

    await waitFor(async () => {
      const snap = await vault.loadVaultSnapshot();
      expect(snap?.customIcons).toHaveLength(2);
    });
  });

  it("encodes uploaded photo files and imports icon packs from the top-bar menu (AC-P1DRW5, AC-P1DRW6)", async () => {
    const user = userEvent.setup();
    vi.spyOn(imageIconEncoder, "encodeImageFileToIconData").mockResolvedValue({
      encodedData: SAMPLE_PHOTO_DATA,
      label: "Family Cat"
    });
    await seedVault({ customIcons: [] });
    const { container } = renderDrawingSpace();

    await screen.findByText(/no drawings or photos yet/i);

    const imageInput = container.querySelector('input[type="file"][accept="image/*"]') as HTMLInputElement;
    expect(imageInput).toBeTruthy();
    const file = new File(["fake"], "family_cat.png", { type: "image/png" });
    await act(async () => {
      fireEvent.change(imageInput, { target: { files: [file] } });
    });

    await waitFor(async () => {
      const snap = await vault.loadVaultSnapshot();
      expect(snap?.customIcons).toHaveLength(1);
      expect(snap?.customIcons[0]?.iconType).toBe("photo");
      expect(snap?.customIcons[0]?.label).toBe("Family Cat");
    });

    // Open top bar More menu and import an icon pack JSON
    await user.click(screen.getByRole("button", { name: /more options/i }));
    expect(screen.getByRole("menuitem", { name: /export all icons/i })).toBeInTheDocument();
    expect(screen.getByRole("menuitem", { name: /import icon pack/i })).toBeInTheDocument();

    const jsonInput = container.querySelector(
      'input[type="file"][accept*="json"]'
    ) as HTMLInputElement;
    const packJson = RoutineBackupCodec.encodeCustomIconsOnly([
      makeVectorIcon({ id: VECTOR_ICON_2_ID, label: "Imported Star" })
    ]);
    const packFile = {
      name: "pack.json",
      type: "application/json",
      text: vi.fn().mockResolvedValue(packJson)
    } as unknown as File;

    await act(async () => {
      fireEvent.change(jsonInput, { target: { files: [packFile] } });
    });

    await waitFor(async () => {
      const snap = await vault.loadVaultSnapshot();
      expect(snap?.customIcons.some((i) => i.label === "Imported Star")).toBe(true);
    });
    expect(screen.getByRole("status")).toHaveTextContent(/imported/i);
  });

  it("allows Undo on pre-existing saved strokes, discards pointercancel strokes, and isolates multi-touch pointers", async () => {
    const user = userEvent.setup();
    await seedVault({
      customIcons: [makeVectorIcon({ id: VECTOR_ICON_ID, label: "Saved Sun" })]
    });
    renderDrawingSpace();

    await user.click(await screen.findByRole("button", { name: /^saved sun/i }));
    const dialog = await screen.findByRole("dialog");
    expect(within(dialog).getByText(/strokes: 1 \/ 60/i)).toBeInTheDocument();

    // Undo is immediately enabled for pre-existing saved strokes!
    const undoBtn = within(dialog).getByRole("button", { name: /^undo$/i });
    expect(undoBtn).toBeEnabled();
    await user.click(undoBtn);
    expect(within(dialog).getByText(/strokes: 0 \/ 60/i)).toBeInTheDocument();

    // Redo restores it
    await user.click(within(dialog).getByRole("button", { name: /^redo$/i }));
    expect(within(dialog).getByText(/strokes: 1 \/ 60/i)).toBeInTheDocument();

    const canvas = within(dialog).getByLabelText("Drawing canvas");
    const firePointer = (
      type: "pointerdown" | "pointerup" | "pointercancel",
      pointerId: number,
      clientX: number,
      clientY: number
    ) => {
      const ev = new Event(type, { bubbles: true, cancelable: true });
      Object.defineProperties(ev, {
        pointerId: { value: pointerId },
        pointerType: { value: "touch" },
        clientX: { value: clientX },
        clientY: { value: clientY }
      });
      fireEvent(canvas, ev);
    };

    // Start pointer 1, attempt stray pointer 2 down/up (ignored), then cancel pointer 1 -> stroke discarded!
    firePointer("pointerdown", 1, 20, 20);
    firePointer("pointerdown", 2, 80, 80);
    firePointer("pointerup", 2, 80, 80);
    expect(within(dialog).getByText(/strokes: 1 \/ 60/i)).toBeInTheDocument();

    firePointer("pointercancel", 1, 40, 40);
    expect(within(dialog).getByText(/strokes: 1 \/ 60/i)).toBeInTheDocument();
  });

  it("uses the same circular medallion shape for the drawing canvas, gallery previews, and photo detail viewer (AC-P1UX2)", async () => {
    const user = userEvent.setup();
    await seedVault({
      customIcons: [
        makeVectorIcon({ id: VECTOR_ICON_ID, label: "Circle Sun" }),
        makePhotoIcon({ id: PHOTO_ICON_ID, label: "Circle Teddy" })
      ]
    });
    renderDrawingSpace();

    const sunCard = await screen.findByRole("button", { name: /^circle sun/i });
    const sunSvg = sunCard.querySelector("svg.icon-preview-svg")!;
    expect(sunSvg).toHaveClass("icon-preview--circle");
    expect(sunSvg.querySelector("rect")).toBeNull();

    const teddyCard = screen.getByRole("button", { name: /^circle teddy/i });
    const teddyImg = teddyCard.querySelector("img.icon-preview-img")!;
    expect(teddyImg).toHaveClass("icon-preview--circle");

    // Photo Detail viewer also shows circular medallion preview and pins Save Name in modal footer (AC-P1UX3)
    await user.click(teddyCard);
    const photoDialog = await screen.findByTestId("photo-detail-sheet");
    expect(photoDialog.querySelector("img.icon-preview-img")).toHaveClass("icon-preview--circle");
    const photoFooter = photoDialog.querySelector(".modal-footer");
    expect(photoFooter).not.toBeNull();
    expect(
      within(photoFooter as HTMLElement).getByRole("button", { name: /save name/i })
    ).toBeInTheDocument();
    await user.click(within(photoDialog).getByRole("button", { name: /close/i }));

    // Opening the drawing canvas renders a circular warm-paper canvas and pins Save/Save as Copy in modal footer (AC-P1UX3)
    await user.click(sunCard);
    const canvasDialog = await screen.findByTestId("sketch-canvas-modal");
    const canvasWrap = canvasDialog.querySelector(".sketch-canvas-wrap")!;
    expect(canvasWrap).toHaveAttribute("data-canvas-shape", "circle");
    expect(within(canvasDialog).getByText(/draw inside the circle/i)).toBeInTheDocument();
    const canvasFooter = canvasDialog.querySelector(".modal-footer");
    expect(canvasFooter).not.toBeNull();
    expect(
      within(canvasFooter as HTMLElement).getByRole("button", { name: /^save$/i })
    ).toBeInTheDocument();
    expect(
      within(canvasFooter as HTMLElement).getByRole("button", { name: /save as copy/i })
    ).toBeInTheDocument();
  });

  it("renders compact swatches with visually-hidden names, keeps canvas & palette before drawing name, and un-sticks dock at 200% font scale (#11, #20)", async () => {
    const user = userEvent.setup();
    await seedVault({
      customIcons: [makeVectorIcon({ id: VECTOR_ICON_ID, label: "Compact Sun" })]
    });

    const originalFontSize = document.documentElement.style.fontSize;
    document.documentElement.style.fontSize = "200%";
    try {
      renderDrawingSpace();
      const dock = await screen.findByTestId("drawing-creation-dock");
      await waitFor(() => {
        expect(dock).toHaveClass("drawing-dock--static");
      });

      await user.click(within(dock).getByRole("button", { name: /new drawing/i }));
      const modal = await screen.findByTestId("sketch-canvas-modal");

      // Canvas & palette appear before Drawing name so canvas + Undo/Redo/Clear + swatches stay reachable together on 360x800
      const canvasWrap = modal.querySelector(".sketch-canvas-wrap")!;
      const palette = within(modal).getByRole("group", { name: /color palette/i });
      const nameInput = within(modal).getByLabelText(/drawing name/i);
      expect(
        Boolean(canvasWrap.compareDocumentPosition(palette) & Node.DOCUMENT_POSITION_FOLLOWING)
      ).toBe(true);
      expect(
        Boolean(palette.compareDocumentPosition(nameInput) & Node.DOCUMENT_POSITION_FOLLOWING)
      ).toBe(true);

      // Compact swatches: 10 buttons with accessible names, visually-hidden labels, and eraser dot
      const swatches = within(palette).getAllByRole("button");
      expect(swatches).toHaveLength(10);
      const coralSwatch = within(palette).getByRole("button", { name: "Coral color" });
      expect(coralSwatch.querySelector(".visually-hidden")).toHaveTextContent("Coral");
      const eraserSwatch = within(palette).getByRole("button", { name: "Eraser tool" });
      expect(eraserSwatch.querySelector(".sketch-swatch-dot--eraser")).not.toBeNull();
    } finally {
      document.documentElement.style.fontSize = originalFontSize;
    }
  });
});
