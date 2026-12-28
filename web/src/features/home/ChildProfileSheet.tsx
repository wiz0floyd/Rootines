import { useEffect, useState } from "react";
import { PENCIL_BOX, type ChildProfile } from "@rootines/domain";
import { IconPickerModal } from "../../components/IconPickerModal";
import { IconPreview } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import { useRoutineStore } from "../../data/routineStore";
import "../../components/shared.css";
import "./home.css";

export interface ChildProfileSheetProps {
  isOpen: boolean;
  editingChild: ChildProfile | null;
  onClose: () => void;
  onEditCustomIcon?: (iconId: string) => void;
}

/**
 * Android-parity Child Profile create/edit sheet accessible directly from
 * Home's ChildProfileSwitcherStrip (+ Add Child or tapping the selected child).
 */
export function ChildProfileSheet({
  isOpen,
  editingChild,
  onClose,
  onEditCustomIcon
}: ChildProfileSheetProps) {
  const { children, customIcons, createChild, updateChild, deleteChild, updateParentSettings } =
    useRoutineStore();

  const [name, setName] = useState("");
  const [colorKey, setColorKey] = useState("mint");
  const [avatarIconKey, setAvatarIconKey] = useState("face");
  const [showIconPicker, setShowIconPicker] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);

  useEffect(() => {
    if (!isOpen) return;
    setName(editingChild?.name ?? "");
    setColorKey(editingChild?.colorKey ?? PENCIL_BOX[children.length % PENCIL_BOX.length]?.key ?? "mint");
    setAvatarIconKey(editingChild?.avatarIconKey ?? "face");
    setConfirmDelete(false);
    setError(null);
  }, [isOpen, editingChild, children.length]);

  const handleSave = async () => {
    const trimmed = name.trim();
    if (!trimmed) {
      setError("Please enter a name for this child.");
      return;
    }
    setIsSaving(true);
    setError(null);
    try {
      if (editingChild) {
        await updateChild({
          ...editingChild,
          name: trimmed,
          colorKey,
          avatarIconKey
        });
      } else {
        const created = await createChild({
          name: trimmed,
          colorKey,
          avatarIconKey
        });
        await updateParentSettings({ selectedChildId: created.id });
      }
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not save child profile.");
    } finally {
      setIsSaving(false);
    }
  };

  const handleDelete = async () => {
    if (!editingChild || children.length <= 1) return;
    setIsSaving(true);
    try {
      await deleteChild(editingChild.id);
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not remove child profile.");
    } finally {
      setIsSaving(false);
    }
  };

  return (
    <>
      <ModalSheet
        isOpen={isOpen}
        onClose={onClose}
        title={editingChild ? `Edit ${editingChild.name}` : "Add Child"}
        testId="child-profile-sheet"
        footer={
          <div className="editor-footer-actions">
            <button type="button" className="secondary-button" onClick={onClose}>
              Cancel
            </button>
            <button
              type="button"
              className="primary-button"
              disabled={isSaving}
              onClick={() => void handleSave()}
            >
              {editingChild ? "Save Profile" : "Add Child"}
            </button>
          </div>
        }
      >
        <div className="form-stack">
          <div className="child-sheet-avatar-row">
            <span
              className="child-sheet-avatar-medallion"
              data-pencil-color={colorKey}
              aria-hidden="true"
            >
              <IconPreview
                iconKey={avatarIconKey}
                customIcons={customIcons}
                size={44}
                decorative
              />
            </span>
            <button
              type="button"
              className="secondary-button"
              onClick={() => setShowIconPicker(true)}
            >
              Choose Avatar Icon
            </button>
          </div>

          <div className="form-field">
            <label htmlFor="child-profile-name-input" className="form-label">
              Child Name
            </label>
            <input
              id="child-profile-name-input"
              type="text"
              className="text-input"
              maxLength={32}
              value={name}
              onChange={(event) => {
                setName(event.target.value);
                if (error) setError(null);
              }}
              placeholder="e.g. Maya"
            />
          </div>

          <div className="form-field">
            <span className="form-label">Profile Color</span>
            <div className="pencil-swatch-row" role="group" aria-label="Choose profile color">
              {PENCIL_BOX.map((swatch) => {
                const selected = colorKey === swatch.key;
                return (
                  <button
                    key={swatch.key}
                    type="button"
                    className="pencil-swatch-circle"
                    data-pencil-color={swatch.key}
                    aria-pressed={selected}
                    aria-label={swatch.label}
                    onClick={() => setColorKey(swatch.key)}
                  >
                    {selected ? (
                      <span className="pencil-swatch-check" aria-hidden="true">
                        ✓
                      </span>
                    ) : null}
                  </button>
                );
              })}
            </div>
          </div>

          {error && (
            <p className="form-error" role="alert">
              {error}
            </p>
          )}

          {editingChild && children.length > 1 && (
            <div className="child-sheet-danger">
              {confirmDelete ? (
                <div className="editor-delete-confirm" role="alertdialog" aria-label="Confirm remove child">
                  <p className="card-copy">
                    Remove <strong>{editingChild.name}</strong> and their tree progress?
                  </p>
                  <div className="editor-delete-actions">
                    <button
                      type="button"
                      className="secondary-button"
                      onClick={() => setConfirmDelete(false)}
                    >
                      Keep Profile
                    </button>
                    <button
                      type="button"
                      className="danger-button"
                      disabled={isSaving}
                      onClick={() => void handleDelete()}
                    >
                      Remove {editingChild.name}
                    </button>
                  </div>
                </div>
              ) : (
                <button
                  type="button"
                  className="danger-button"
                  onClick={() => setConfirmDelete(true)}
                >
                  Remove {editingChild.name}
                </button>
              )}
            </div>
          )}
        </div>
      </ModalSheet>

      <IconPickerModal
        isOpen={showIconPicker}
        selectedIconKey={avatarIconKey}
        customIcons={customIcons}
        tintColorKey={colorKey}
        onSelect={(key) => {
          setAvatarIconKey(key);
          setShowIconPicker(false);
        }}
        onClose={() => setShowIconPicker(false)}
        onEditCustomIcon={onEditCustomIcon}
      />
    </>
  );
}
