import { useEffect, useId, useRef, useState, type KeyboardEvent } from "react";
import {
  BUILTIN_ICONS,
  extractCustomIconId,
  formatCustomIconKey,
  isPhotoIconData,
  type CustomSketchIcon
} from "@rootines/domain";
import { IconPreview } from "./IconPreview";
import { ModalSheet } from "./ModalSheet";
import "./shared.css";

export interface IconPickerModalProps {
  isOpen: boolean;
  selectedIconKey: string;
  customIcons: readonly CustomSketchIcon[];
  onSelect: (iconKey: string) => void;
  onClose: () => void;
  onEditCustomIcon?: (iconId: string) => void;
}

type IconPickerTab = "storybook" | "custom";

/**
 * Two-tab accessible Icon Picker modal built on ModalSheet.
 * - Storybook Icons: built-in emoji/storybook icon grid
 * - My Icons: custom vector sketches and photo icons, with a separate
 *   >= 48px Edit button on vector icons (AC-DS8)
 */
export function IconPickerModal({
  isOpen,
  selectedIconKey,
  customIcons,
  onSelect,
  onClose,
  onEditCustomIcon
}: IconPickerModalProps) {
  const baseId = useId();
  const storybookTabId = `${baseId}-tab-storybook`;
  const customTabId = `${baseId}-tab-custom`;
  const storybookPanelId = `${baseId}-panel-storybook`;
  const customPanelId = `${baseId}-panel-custom`;

  const storybookTabRef = useRef<HTMLButtonElement | null>(null);
  const customTabRef = useRef<HTMLButtonElement | null>(null);

  const selectedCustomId = extractCustomIconId(selectedIconKey);
  const [activeTab, setActiveTab] = useState<IconPickerTab>("storybook");

  useEffect(() => {
    if (!isOpen) return;
    const hasMatchingCustom =
      selectedCustomId !== null && customIcons.some((icon) => icon.id === selectedCustomId);
    setActiveTab(hasMatchingCustom ? "custom" : "storybook");
  }, [isOpen, selectedCustomId, customIcons]);

  const handleTabKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (event.key === "ArrowRight" || event.key === "ArrowLeft") {
      event.preventDefault();
      const next: IconPickerTab = activeTab === "storybook" ? "custom" : "storybook";
      setActiveTab(next);
      if (next === "storybook") {
        storybookTabRef.current?.focus();
      } else {
        customTabRef.current?.focus();
      }
    }
  };

  return (
    <ModalSheet isOpen={isOpen} title="Choose an icon" onClose={onClose} testId="icon-picker-modal">
      <div
        role="tablist"
        aria-label="Icon collections"
        className="icon-picker-tabs"
        onKeyDown={handleTabKeyDown}
      >
        <button
          ref={storybookTabRef}
          id={storybookTabId}
          type="button"
          role="tab"
          aria-selected={activeTab === "storybook"}
          aria-controls={storybookPanelId}
          tabIndex={activeTab === "storybook" ? 0 : -1}
          className="icon-picker-tab"
          onClick={() => setActiveTab("storybook")}
        >
          {activeTab === "storybook" && <span aria-hidden="true">✓</span>}
          <span>Storybook Icons</span>
        </button>
        <button
          ref={customTabRef}
          id={customTabId}
          type="button"
          role="tab"
          aria-selected={activeTab === "custom"}
          aria-controls={customPanelId}
          tabIndex={activeTab === "custom" ? 0 : -1}
          className="icon-picker-tab"
          onClick={() => setActiveTab("custom")}
        >
          {activeTab === "custom" && <span aria-hidden="true">✓</span>}
          <span>My Icons</span>
        </button>
      </div>

      {activeTab === "storybook" ? (
        <div
          id={storybookPanelId}
          role="tabpanel"
          aria-labelledby={storybookTabId}
          className="icon-picker-grid"
        >
          {BUILTIN_ICONS.map((icon) => {
            const isSelected = selectedIconKey.trim() === icon.key;
            return (
              <button
                key={icon.key}
                type="button"
                className="choice-pill icon-picker-select"
                aria-pressed={isSelected}
                onClick={() => onSelect(icon.key)}
              >
                <IconPreview iconKey={icon.key} size={36} decorative />
                <span className="icon-picker-label">{icon.label}</span>
                {isSelected && (
                  <>
                    <span className="icon-picker-check" aria-hidden="true">
                      ✓
                    </span>
                    <span className="visually-hidden"> (selected)</span>
                  </>
                )}
              </button>
            );
          })}
        </div>
      ) : (
        <div id={customPanelId} role="tabpanel" aria-labelledby={customTabId}>
          {customIcons.length === 0 ? (
            <div className="empty-state">
              <p className="card-copy">
                No custom icons yet. Create a drawing or upload a photo in Drawing Space to see
                it here.
              </p>
            </div>
          ) : (
            <div className="icon-picker-grid">
              {customIcons.map((icon) => {
                const iconKey = formatCustomIconKey(icon.id);
                const isSelected = selectedCustomId === icon.id;
                const isVector =
                  icon.iconType === "vector" && !isPhotoIconData(icon.strokesData);

                return (
                  <div key={icon.id} className="icon-picker-tile-wrap">
                    <button
                      type="button"
                      className="choice-pill icon-picker-select"
                      aria-pressed={isSelected}
                      onClick={() => onSelect(iconKey)}
                    >
                      <IconPreview
                        iconKey={iconKey}
                        customIcons={customIcons}
                        size={40}
                        decorative
                      />
                      <span className="icon-picker-label">{icon.label}</span>
                      {isSelected && (
                        <>
                          <span className="icon-picker-check" aria-hidden="true">
                            ✓
                          </span>
                          <span className="visually-hidden"> (selected)</span>
                        </>
                      )}
                    </button>
                    {isVector && onEditCustomIcon && (
                      <button
                        type="button"
                        className="secondary-button icon-picker-edit"
                        aria-label={`Edit ${icon.label}`}
                        onClick={() => onEditCustomIcon(icon.id)}
                      >
                        Edit
                      </button>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}
    </ModalSheet>
  );
}
