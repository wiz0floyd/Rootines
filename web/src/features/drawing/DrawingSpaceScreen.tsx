import { useEffect, useId, useMemo, useRef, useState, type ChangeEvent } from "react";
import {
  RoutineBackupCodec,
  formatCustomIconKey,
  isPhotoIconData,
  type CustomSketchIcon
} from "@rootines/domain";
import { IconPreview } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import { encodeImageFileToIconData } from "../../components/imageIconEncoder";
import { useRoutineStore } from "../../data/routineStore";
import { PhotoDetailSheet } from "./PhotoDetailSheet";
import { SketchCanvasModal } from "./SketchCanvasModal";
import "../../components/shared.css";
import "./drawing.css";

export interface DrawingSpaceScreenProps {
  onBack: () => void;
  initialEditIconId?: string | null;
  onClearInitialEdit?: () => void;
}

type FilterMode = "all" | "drawing" | "photo";

const MAX_LABEL_LENGTH = 30;

function isPhotoIcon(icon: CustomSketchIcon): boolean {
  return icon.iconType === "photo" || isPhotoIconData(icon.strokesData);
}

function createIconUuid(): string {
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

function formatUsageLabel(count: number): string {
  if (count <= 0) return "Unused";
  if (count === 1) return "Used in 1 place";
  return `Used in ${count} places`;
}

function makeCopyLabel(rawLabel: string): string {
  const suffix = " Copy";
  const base = rawLabel.trim();
  const maxBase = MAX_LABEL_LENGTH - suffix.length;
  return `${base.slice(0, maxBase).trim() || "Icon"}${suffix}`;
}

function makeSafeFilename(label: string): string {
  const slug = label
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "");
  return `rootines-icon-${slug || "custom"}.json`;
}

function triggerJsonDownload(filename: string, jsonContent: string): void {
  if (typeof document === "undefined" || typeof URL === "undefined") return;
  if (typeof URL.createObjectURL !== "function") return;
  const blob = new Blob([jsonContent], { type: "application/json" });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = filename;
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  if (typeof URL.revokeObjectURL === "function") {
    URL.revokeObjectURL(url);
  }
}

export function DrawingSpaceScreen({
  onBack,
  initialEditIconId = null,
  onClearInitialEdit
}: DrawingSpaceScreenProps) {
  const {
    customIcons,
    householdId,
    authUser,
    saveCustomIcon,
    deleteCustomIcon,
    countIconUsages,
    exportCustomIconsJson,
    importCustomIconsJson
  } = useRoutineStore();

  const userId = authUser?.id ?? "local_user";
  const searchInputId = useId();
  const renameInputId = useId();

  const photoInputRef = useRef<HTMLInputElement | null>(null);
  const importInputRef = useRef<HTMLInputElement | null>(null);
  const dockRef = useRef<HTMLDivElement | null>(null);

  const [dockStatic, setDockStatic] = useState(false);

  const [filterMode, setFilterMode] = useState<FilterMode>("all");
  const [searchQuery, setSearchQuery] = useState("");
  const [topMenuOpen, setTopMenuOpen] = useState(false);
  const [openCardMenuId, setOpenCardMenuId] = useState<string | null>(null);

  const [isCanvasOpen, setIsCanvasOpen] = useState(false);
  const [editingIcon, setEditingIcon] = useState<CustomSketchIcon | null>(null);

  const [viewingPhotoId, setViewingPhotoId] = useState<string | null>(null);
  const [renameTarget, setRenameTarget] = useState<CustomSketchIcon | null>(null);
  const [renameValue, setRenameValue] = useState("");
  const [renameError, setRenameError] = useState<string | null>(null);

  const [pendingDeleteIcon, setPendingDeleteIcon] = useState<CustomSketchIcon | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [isBusy, setIsBusy] = useState(false);

  // Un-stick the bottom creation dock when root font scale or stacked height exceeds 20% of the viewport (#20).
  useEffect(() => {
    if (customIcons.length === 0 || typeof window === "undefined") {
      setDockStatic(false);
      return;
    }

    const evaluateDockSticky = () => {
      const rootEl = document.documentElement;
      const inlineFontSize = rootEl.style.fontSize.trim();
      const computedFontPx = Number.parseFloat(window.getComputedStyle(rootEl).fontSize) || 16;
      const scaledByPercent =
        inlineFontSize.endsWith("%") && Number.parseFloat(inlineFontSize) >= 150;
      const scaledByPx = computedFontPx >= 24;
      const viewportHeight = window.innerHeight || 800;
      const dockHeight = dockRef.current?.getBoundingClientRect().height ?? 0;
      const exceedsViewportShare = dockHeight > 0 && dockHeight > viewportHeight * 0.2;
      setDockStatic(scaledByPercent || scaledByPx || viewportHeight <= 700 || exceedsViewportShare);
    };

    evaluateDockSticky();
    window.addEventListener("resize", evaluateDockSticky);

    let resizeObserver: ResizeObserver | null = null;
    if (dockRef.current && typeof ResizeObserver !== "undefined") {
      resizeObserver = new ResizeObserver(evaluateDockSticky);
      resizeObserver.observe(dockRef.current);
    }

    return () => {
      window.removeEventListener("resize", evaluateDockSticky);
      resizeObserver?.disconnect();
    };
  }, [customIcons.length]);

  // Auto-open sketch canvas when launched with an existing vector icon ID (AC-DS8).
  useEffect(() => {
    if (!initialEditIconId) return;
    const match = customIcons.find((icon) => icon.id === initialEditIconId);
    if (match && !isPhotoIcon(match)) {
      setEditingIcon(match);
      setIsCanvasOpen(true);
      onClearInitialEdit?.();
    }
  }, [initialEditIconId, customIcons, onClearInitialEdit]);

  const drawingCount = useMemo(
    () => customIcons.filter((icon) => !isPhotoIcon(icon)).length,
    [customIcons]
  );
  const photoCount = customIcons.length - drawingCount;

  const filteredIcons = useMemo(() => {
    const query = searchQuery.trim().toLowerCase();
    return customIcons.filter((icon) => {
      const photo = isPhotoIcon(icon);
      if (filterMode === "drawing" && photo) return false;
      if (filterMode === "photo" && !photo) return false;
      if (query.length > 0 && !icon.label.toLowerCase().includes(query)) return false;
      return true;
    });
  }, [customIcons, filterMode, searchQuery]);

  const viewingPhotoIcon = useMemo(
    () => (viewingPhotoId ? (customIcons.find((i) => i.id === viewingPhotoId) ?? null) : null),
    [customIcons, viewingPhotoId]
  );

  const clearFeedback = () => {
    setStatusMessage(null);
    setErrorMessage(null);
  };

  const openNewDrawing = () => {
    clearFeedback();
    setTopMenuOpen(false);
    setOpenCardMenuId(null);
    setEditingIcon(null);
    setIsCanvasOpen(true);
  };

  const openEditDrawing = (icon: CustomSketchIcon) => {
    clearFeedback();
    setTopMenuOpen(false);
    setOpenCardMenuId(null);
    setEditingIcon(icon);
    setIsCanvasOpen(true);
  };

  const triggerPhotoUpload = () => {
    clearFeedback();
    setTopMenuOpen(false);
    setOpenCardMenuId(null);
    photoInputRef.current?.click();
  };

  const triggerIconPackImport = () => {
    clearFeedback();
    setTopMenuOpen(false);
    importInputRef.current?.click();
  };

  const handlePhotoFileChange = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;

    setIsBusy(true);
    clearFeedback();
    try {
      const encoded = await encodeImageFileToIconData(file);
      const saved = await saveCustomIcon({
        id: createIconUuid(),
        householdId,
        createdByUserId: userId,
        label: encoded.label,
        iconType: "photo",
        strokesData: encoded.encodedData
      });
      setStatusMessage(`Uploaded photo "${saved.label}".`);
    } catch (err) {
      setErrorMessage(
        err instanceof Error ? err.message : "Could not upload that photo. Please try another file."
      );
    } finally {
      setIsBusy(false);
    }
  };

  const handleImportPackChange = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;

    setIsBusy(true);
    clearFeedback();
    try {
      const rawText = await file.text();
      const addedCount = await importCustomIconsJson(rawText);
      setStatusMessage(
        addedCount === 1
          ? "Imported 1 new custom icon."
          : addedCount > 1
            ? `Imported ${addedCount} new custom icons.`
            : "Imported icon pack. Existing icons were updated."
      );
    } catch (err) {
      setErrorMessage(
        err instanceof Error ? err.message : "Could not import icon pack JSON file."
      );
    } finally {
      setIsBusy(false);
    }
  };

  const handleExportAllIcons = () => {
    setTopMenuOpen(false);
    clearFeedback();
    if (customIcons.length === 0) {
      setErrorMessage("There are no custom icons to export yet.");
      return;
    }
    const json = exportCustomIconsJson();
    triggerJsonDownload("rootines-icons-pack.json", json);
    setStatusMessage(`Exported ${customIcons.length} custom icons.`);
  };

  const handleExportSingleIcon = (icon: CustomSketchIcon) => {
    setOpenCardMenuId(null);
    clearFeedback();
    const json = RoutineBackupCodec.encodeCustomIconsOnly([icon]);
    triggerJsonDownload(makeSafeFilename(icon.label), json);
    setStatusMessage(`Exported "${icon.label}".`);
  };

  const handleSaveFromCanvas = async (icon: CustomSketchIcon, asCopy: boolean) => {
    const wasEditing = editingIcon !== null;
    const saved = await saveCustomIcon(icon);
    setIsCanvasOpen(false);
    setEditingIcon(null);
    setStatusMessage(
      asCopy
        ? `Saved copy "${saved.label}".`
        : wasEditing
          ? `Updated "${saved.label}".`
          : `Saved "${saved.label}".`
    );
  };

  const handleRenameIcon = async (icon: CustomSketchIcon, newLabel: string) => {
    const saved = await saveCustomIcon({
      ...icon,
      label: newLabel.trim().slice(0, MAX_LABEL_LENGTH) || icon.label
    });
    setStatusMessage(`Renamed to "${saved.label}".`);
  };

  const openRenameDialog = (icon: CustomSketchIcon) => {
    setOpenCardMenuId(null);
    setRenameTarget(icon);
    setRenameValue(icon.label);
    setRenameError(null);
  };

  const handleConfirmRename = async () => {
    if (!renameTarget) return;
    const trimmed = renameValue.trim().slice(0, MAX_LABEL_LENGTH);
    if (trimmed.length === 0) {
      setRenameError("Please enter a name.");
      return;
    }
    setIsBusy(true);
    setRenameError(null);
    try {
      await handleRenameIcon(renameTarget, trimmed);
      setRenameTarget(null);
    } catch (err) {
      setRenameError(err instanceof Error ? err.message : "Could not rename icon.");
    } finally {
      setIsBusy(false);
    }
  };

  const handleDuplicateIcon = async (icon: CustomSketchIcon) => {
    setOpenCardMenuId(null);
    clearFeedback();
    setIsBusy(true);
    try {
      const saved = await saveCustomIcon({
        ...icon,
        id: createIconUuid(),
        label: makeCopyLabel(icon.label)
      });
      setStatusMessage(`Duplicated "${saved.label}".`);
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : "Could not duplicate icon.");
    } finally {
      setIsBusy(false);
    }
  };

  const handleRequestDelete = (icon: CustomSketchIcon) => {
    setOpenCardMenuId(null);
    setViewingPhotoId(null);
    setPendingDeleteIcon(icon);
  };

  const handleConfirmDelete = async () => {
    if (!pendingDeleteIcon) return;
    const targetLabel = pendingDeleteIcon.label;
    setIsBusy(true);
    clearFeedback();
    try {
      await deleteCustomIcon(pendingDeleteIcon.id);
      setPendingDeleteIcon(null);
      setStatusMessage(`Deleted "${targetLabel}".`);
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : "Could not delete icon.");
    } finally {
      setIsBusy(false);
    }
  };

  const pendingDeleteUsageCount = pendingDeleteIcon
    ? countIconUsages(pendingDeleteIcon.id)
    : 0;

  return (
    <section className="drawing-screen" aria-label="Drawing Space">
      {/* Hidden file pickers triggered exclusively by labeled >= 48px buttons */}
      <input
        ref={photoInputRef}
        type="file"
        accept="image/*"
        className="drawing-file-input"
        tabIndex={-1}
        aria-hidden="true"
        onChange={(e) => void handlePhotoFileChange(e)}
      />
      <input
        ref={importInputRef}
        type="file"
        accept="application/json,.json"
        className="drawing-file-input"
        tabIndex={-1}
        aria-hidden="true"
        onChange={(e) => void handleImportPackChange(e)}
      />

      <header className="drawing-topbar">
        <button type="button" className="secondary-button" onClick={onBack} aria-label="Back" data-testid="drawing-back-button">
          <span aria-hidden="true">←</span>
          <span>Back</span>
        </button>
        <h1 className="drawing-topbar-title">Drawing Space</h1>
        <button
          type="button"
          className="sketch-icon-button"
          aria-label="More options"
          aria-expanded={topMenuOpen}
          aria-haspopup="menu"
          onClick={() => setTopMenuOpen((open) => !open)}
        >
          <span aria-hidden="true">⋮</span>
        </button>
      </header>

      {topMenuOpen && (
        <div className="drawing-top-menu" role="menu" aria-label="Icon pack options">
          <button
            type="button"
            role="menuitem"
            className="secondary-button"
            onClick={triggerIconPackImport}
            disabled={isBusy}
          >
            Import Icon Pack (.json)
          </button>
          <button
            type="button"
            role="menuitem"
            className="secondary-button"
            onClick={handleExportAllIcons}
            disabled={isBusy}
          >
            Export All Icons (.json)
          </button>
        </div>
      )}

      {statusMessage && (
        <div className="inline-alert inline-alert--success" role="status">
          {statusMessage}
        </div>
      )}

      {errorMessage && (
        <div className="inline-alert inline-alert--error" role="alert">
          {errorMessage}
        </div>
      )}

      {customIcons.length === 0 ? (
        <div className="story-card drawing-empty-card">
          <div className="empty-state">
            <span className="drawing-empty-icon" aria-hidden="true">
              🎨
            </span>
            <h2 className="card-heading">No drawings or photos yet</h2>
            <p className="card-copy">
              Draw your own routine icons or upload a favorite family photo to bring routines to
              life.
            </p>
          </div>
          <div className="drawing-pair-actions">
            <button
              type="button"
              className="secondary-button"
              onClick={triggerPhotoUpload}
              disabled={isBusy}
            >
              Upload Photo
            </button>
            <button
              type="button"
              className="primary-button"
              data-testid="new-drawing-button"
              onClick={openNewDrawing}
              disabled={isBusy}
            >
              New Drawing
            </button>
          </div>
        </div>
      ) : (
        <>
          <div className="drawing-controls-bar">
            <div className="drawing-search-row">
              <div className="form-field drawing-search-field">
                <label htmlFor={searchInputId} className="form-label visually-hidden">
                  Search drawings and photos
                </label>
                <input
                  id={searchInputId}
                  type="search"
                  className="text-input"
                  value={searchQuery}
                  aria-label="Search drawings and photos"
                  placeholder="Search drawings and photos"
                  onChange={(e) => setSearchQuery(e.target.value)}
                />
              </div>
              {searchQuery.trim().length > 0 && (
                <button
                  type="button"
                  className="secondary-button"
                  onClick={() => setSearchQuery("")}
                >
                  Clear
                </button>
              )}
            </div>

            <div className="drawing-filter-group" role="group" aria-label="Filter icons">
              <button
                type="button"
                className="choice-pill drawing-filter-chip"
                aria-pressed={filterMode === "all"}
                onClick={() => setFilterMode("all")}
              >
                {filterMode === "all" && <span aria-hidden="true">✓</span>}
                <span>All ({customIcons.length})</span>
              </button>
              <button
                type="button"
                className="choice-pill drawing-filter-chip"
                aria-pressed={filterMode === "drawing"}
                onClick={() => setFilterMode("drawing")}
              >
                {filterMode === "drawing" && <span aria-hidden="true">✓</span>}
                <span>Drawings ({drawingCount})</span>
              </button>
              <button
                type="button"
                className="choice-pill drawing-filter-chip"
                aria-pressed={filterMode === "photo"}
                onClick={() => setFilterMode("photo")}
              >
                {filterMode === "photo" && <span aria-hidden="true">✓</span>}
                <span>Photos ({photoCount})</span>
              </button>
            </div>
          </div>

          {filteredIcons.length === 0 ? (
            <div className="story-card">
              {filterMode === "photo" && photoCount === 0 ? (
                <div className="empty-state">
                  <h2 className="card-heading">No photos uploaded yet</h2>
                  <p className="card-copy">
                    Add a favorite family picture or toy photo to use as a routine icon.
                  </p>
                  <button
                    type="button"
                    className="secondary-button"
                    onClick={triggerPhotoUpload}
                    disabled={isBusy}
                  >
                    Upload Photo
                  </button>
                </div>
              ) : filterMode === "drawing" && drawingCount === 0 ? (
                <div className="empty-state">
                  <h2 className="card-heading">No drawings saved yet</h2>
                  <p className="card-copy">Sketch your own colorful icon right on screen.</p>
                  <button
                    type="button"
                    className="primary-button"
                    data-testid="new-drawing-button"
                    onClick={openNewDrawing}
                    disabled={isBusy}
                  >
                    New Drawing
                  </button>
                </div>
              ) : (
                <div className="empty-state">
                  <h2 className="card-heading">No matching icons</h2>
                  <p className="card-copy">Try another search word or clear your search.</p>
                  <button
                    type="button"
                    className="secondary-button"
                    onClick={() => {
                      setSearchQuery("");
                      setFilterMode("all");
                    }}
                  >
                    Clear Search
                  </button>
                </div>
              )}
            </div>
          ) : (
            <ul className="drawing-grid" aria-label="Saved drawings and photos">
              {filteredIcons.map((icon) => {
                const photo = isPhotoIcon(icon);
                const usageCount = countIconUsages(icon.id);
                const menuOpen = openCardMenuId === icon.id;

                return (
                  <li key={icon.id} className="drawing-card">
                    <button
                      type="button"
                      className="drawing-card-main"
                      onClick={() => {
                        if (photo) {
                          setOpenCardMenuId(null);
                          setViewingPhotoId(icon.id);
                        } else {
                          openEditDrawing(icon);
                        }
                      }}
                    >
                      <span className="drawing-card-canvas-wrap">
                        <IconPreview
                          iconKey={formatCustomIconKey(icon.id)}
                          customIcons={customIcons}
                          size={96}
                          decorative
                        />
                      </span>
                      <span className="drawing-card-label">{icon.label}</span>
                      <span
                        className={`drawing-card-type-pill ${photo ? "badge-pill badge-pill--muted" : "badge-pill"}`}
                      >
                        {photo ? "Photo" : "Drawing"}
                      </span>
                      <span className="drawing-card-usage">{formatUsageLabel(usageCount)}</span>
                    </button>

                    <div className="drawing-card-footer">
                      <button
                        type="button"
                        className="icon-button drawing-card-more"
                        aria-label={`More actions for ${icon.label}`}
                        aria-expanded={menuOpen}
                        aria-haspopup="menu"
                        onClick={() =>
                          setOpenCardMenuId((prev) => (prev === icon.id ? null : icon.id))
                        }
                      >
                        <span aria-hidden="true">⋮</span>
                        <span>More</span>
                      </button>
                    </div>

                    {menuOpen && (
                      <div
                        className="drawing-card-menu"
                        role="menu"
                        aria-label={`Actions for ${icon.label}`}
                      >
                        {!photo && (
                          <button
                            type="button"
                            role="menuitem"
                            className="secondary-button"
                            onClick={() => openEditDrawing(icon)}
                          >
                            Edit Strokes
                          </button>
                        )}
                        <button
                          type="button"
                          role="menuitem"
                          className="secondary-button"
                          onClick={() => openRenameDialog(icon)}
                        >
                          Rename
                        </button>
                        <button
                          type="button"
                          role="menuitem"
                          className="secondary-button"
                          onClick={() => void handleDuplicateIcon(icon)}
                        >
                          Duplicate
                        </button>
                        <button
                          type="button"
                          role="menuitem"
                          className="secondary-button"
                          onClick={() => handleExportSingleIcon(icon)}
                        >
                          Export JSON
                        </button>
                        <button
                          type="button"
                          role="menuitem"
                          className="danger-button"
                          onClick={() => handleRequestDelete(icon)}
                        >
                          Delete
                        </button>
                      </div>
                    )}
                  </li>
                );
              })}
            </ul>
          )}

          {/* Paired bottom creation dock — rendered only when gallery has >= 1 icon (AC-DS9) */}
          <div
            ref={dockRef}
            className={
              dockStatic
                ? "drawing-dock drawing-dock--static drawing-pair-actions"
                : "drawing-dock drawing-pair-actions"
            }
            data-testid="drawing-creation-dock"
          >
            <button
              type="button"
              className="secondary-button"
              onClick={triggerPhotoUpload}
              disabled={isBusy}
            >
              Upload Photo
            </button>
            <button
              type="button"
              className="primary-button"
              data-testid="new-drawing-button"
              onClick={openNewDrawing}
              disabled={isBusy}
            >
              New Drawing
            </button>
          </div>
        </>
      )}

      <SketchCanvasModal
        key={isCanvasOpen ? (editingIcon?.id ?? "new-drawing") : "closed"}
        isOpen={isCanvasOpen}
        editingIcon={editingIcon}
        householdId={householdId}
        userId={userId}
        onClose={() => {
          setIsCanvasOpen(false);
          setEditingIcon(null);
        }}
        onSave={handleSaveFromCanvas}
      />

      <PhotoDetailSheet
        isOpen={viewingPhotoIcon !== null}
        icon={viewingPhotoIcon}
        usageCount={viewingPhotoIcon ? countIconUsages(viewingPhotoIcon.id) : 0}
        onClose={() => setViewingPhotoId(null)}
        onRename={handleRenameIcon}
        onExport={handleExportSingleIcon}
        onRequestDelete={handleRequestDelete}
      />

      <ModalSheet
        isOpen={renameTarget !== null}
        title="Rename icon"
        onClose={() => setRenameTarget(null)}
        testId="rename-icon-modal"
        footer={
          <div className="drawing-modal-actions">
            <button
              type="button"
              className="secondary-button"
              onClick={() => setRenameTarget(null)}
            >
              Cancel
            </button>
            <button
              type="button"
              className="primary-button"
              onClick={() => void handleConfirmRename()}
              disabled={isBusy}
            >
              Save Name
            </button>
          </div>
        }
      >
        <div className="form-field">
          <label htmlFor={renameInputId} className="form-label">
            Icon name
          </label>
          <input
            id={renameInputId}
            type="text"
            className="text-input"
            value={renameValue}
            maxLength={MAX_LABEL_LENGTH}
            onChange={(e) => {
              setRenameValue(e.target.value);
              setRenameError(null);
            }}
          />
        </div>
        {renameError && (
          <div className="inline-alert inline-alert--error" role="alert">
            {renameError}
          </div>
        )}
      </ModalSheet>

      <ModalSheet
        isOpen={pendingDeleteIcon !== null}
        title="Delete custom icon?"
        onClose={() => setPendingDeleteIcon(null)}
        testId="delete-icon-modal"
        footer={
          <div className="drawing-modal-actions">
            <button
              type="button"
              className="secondary-button"
              onClick={() => setPendingDeleteIcon(null)}
            >
              Cancel
            </button>
            <button
              type="button"
              className="danger-button"
              onClick={() => void handleConfirmDelete()}
              disabled={isBusy}
            >
              Delete Icon
            </button>
          </div>
        }
      >
        <p className="card-copy">
          Are you sure you want to delete <strong>{pendingDeleteIcon?.label}</strong>?
        </p>
        {pendingDeleteUsageCount > 0 && (
          <div className="inline-alert inline-alert--error" role="alert">
            Used in {pendingDeleteUsageCount}{" "}
            {pendingDeleteUsageCount === 1 ? "routine or step" : "routines or steps"}. Deleting it
            will replace those references with a fallback icon.
          </div>
        )}
      </ModalSheet>
    </section>
  );
}
