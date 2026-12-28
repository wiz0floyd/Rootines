import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from "react";
import {
  BUILTIN_ICONS,
  BUILTIN_ICON_CATEGORIES,
  EmojiIconCodec,
  PENCIL_BOX,
  extractCustomIconId,
  formatCustomIconKey,
  isPhotoIconData,
  resolveBuiltinIcon,
  type BuiltinIconCategory,
  type CustomSketchIcon
} from "@rootines/domain";
import { IconPreview } from "./IconPreview";
import { ModalSheet } from "./ModalSheet";
import "./shared.css";

export interface IconPickerModalProps {
  isOpen: boolean;
  selectedIconKey: string;
  customIcons: readonly CustomSketchIcon[];
  onSelect: (iconKey: string, suggestedLabel?: string) => void;
  onClose: () => void;
  onEditCustomIcon?: (iconId: string) => void;
  /** Previews icons in this step or child pencil color. */
  tintColorKey?: string;
  /** Previews icons in this routine theme color. */
  tintThemeKey?: string;
}

type IconPickerTab = "storybook" | "emoji" | "custom";

/**
 * Three-tab accessible Icon Picker modal built on ModalSheet.
 * - Storybook Icons: 101+ built-in catalog icons with search & category filter chips
 * - Emoji: curated family emojis + custom emoji input (`emoji_` / `emojic_`)
 * - My Icons: custom vector sketches and photo icons, with a separate
 *   >= 48px Edit button on vector icons (AC-DS8)
 */
export function IconPickerModal({
  isOpen,
  selectedIconKey,
  customIcons,
  onSelect,
  onClose,
  onEditCustomIcon,
  tintColorKey,
  tintThemeKey
}: IconPickerModalProps) {
  const baseId = useId();
  const storybookTabId = `${baseId}-tab-storybook`;
  const emojiTabId = `${baseId}-tab-emoji`;
  const customTabId = `${baseId}-tab-custom`;
  const storybookPanelId = `${baseId}-panel-storybook`;
  const emojiPanelId = `${baseId}-panel-emoji`;
  const customPanelId = `${baseId}-panel-custom`;
  const searchInputId = `${baseId}-icon-search`;
  const customEmojiInputId = `${baseId}-custom-emoji`;

  const storybookTabRef = useRef<HTMLButtonElement | null>(null);
  const emojiTabRef = useRef<HTMLButtonElement | null>(null);
  const customTabRef = useRef<HTMLButtonElement | null>(null);

  const selectedCustomId = extractCustomIconId(selectedIconKey);
  const isSelectedEmoji = EmojiIconCodec.isEmojiIconKey(selectedIconKey);
  const [activeTab, setActiveTab] = useState<IconPickerTab>("storybook");
  const [searchQuery, setSearchQuery] = useState("");
  const [selectedCategory, setSelectedCategory] = useState<BuiltinIconCategory | "all">("all");
  const [customEmojiInput, setCustomEmojiInput] = useState("");
  const [emojiSearch, setEmojiSearch] = useState("");
  const [emojiColorKey, setEmojiColorKey] = useState<string>("original");

  useEffect(() => {
    if (!isOpen) return;
    setSearchQuery("");
    setSelectedCategory("all");
    setCustomEmojiInput("");
    setEmojiSearch("");
    const parsedEmoji = EmojiIconCodec.parse(selectedIconKey);
    setEmojiColorKey(parsedEmoji?.fontColorKey ?? "original");
    const hasMatchingCustom =
      selectedCustomId !== null && customIcons.some((icon) => icon.id === selectedCustomId);
    if (hasMatchingCustom) {
      setActiveTab("custom");
    } else if (isSelectedEmoji) {
      setActiveTab("emoji");
    } else {
      setActiveTab("storybook");
    }
    // Intentionally reset only when opening the modal (not when customIcons updates mid-browse)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isOpen]);

  const filteredStarterEmojis = useMemo(() => {
    const q = emojiSearch.trim().toLowerCase();
    if (!q) return EmojiIconCodec.starterEmojis;
    return EmojiIconCodec.starterEmojis.filter(
      (opt) => opt.label.toLowerCase().includes(q) || opt.emoji.includes(q)
    );
  }, [emojiSearch]);

  const canonicalSelectedBuiltinKey = resolveBuiltinIcon(selectedIconKey)?.key ?? selectedIconKey.trim();

  const filteredBuiltinIcons = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return BUILTIN_ICONS.filter((icon) => {
      if (selectedCategory !== "all" && icon.category !== selectedCategory) return false;
      if (!q) return true;
      return (
        icon.label.toLowerCase().includes(q) ||
        icon.key.toLowerCase().includes(q) ||
        icon.glyph.includes(q)
      );
    });
  }, [searchQuery, selectedCategory]);

  const handleTabKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    const order: IconPickerTab[] = ["storybook", "emoji", "custom"];
    if (event.key === "ArrowRight" || event.key === "ArrowLeft") {
      event.preventDefault();
      const idx = order.indexOf(activeTab);
      const nextIdx =
        event.key === "ArrowRight"
          ? (idx + 1) % order.length
          : (idx - 1 + order.length) % order.length;
      const next = order[nextIdx]!;
      setActiveTab(next);
      if (next === "storybook") storybookTabRef.current?.focus();
      else if (next === "emoji") emojiTabRef.current?.focus();
      else customTabRef.current?.focus();
    }
  };

  const handleApplyCustomEmoji = () => {
    const colorArg = emojiColorKey === "original" ? null : emojiColorKey;
    const encoded = EmojiIconCodec.encode(customEmojiInput, colorArg);
    if (encoded) {
      onSelect(encoded);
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
          ref={emojiTabRef}
          id={emojiTabId}
          type="button"
          role="tab"
          aria-selected={activeTab === "emoji"}
          aria-controls={emojiPanelId}
          tabIndex={activeTab === "emoji" ? 0 : -1}
          className="icon-picker-tab"
          onClick={() => setActiveTab("emoji")}
        >
          {activeTab === "emoji" && <span aria-hidden="true">✓</span>}
          <span>Emoji</span>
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
          <span>My Icons ({customIcons.length})</span>
        </button>
      </div>

      {activeTab === "storybook" ? (
        <div
          id={storybookPanelId}
          role="tabpanel"
          aria-labelledby={storybookTabId}
          className="form-stack"
        >
          <div className="form-field">
            <label htmlFor={searchInputId} className="visually-hidden">
              Search storybook icons
            </label>
            <input
              id={searchInputId}
              type="search"
              className="text-input"
              placeholder="Search icons (e.g., bath, book, bus)..."
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
            />
          </div>

          <div
            className="icon-picker-categories"
            role="group"
            aria-label="Icon categories"
          >
            <button
              type="button"
              className="choice-pill icon-picker-category-chip"
              aria-pressed={selectedCategory === "all"}
              onClick={() => setSelectedCategory("all")}
            >
              {selectedCategory === "all" && <span aria-hidden="true">✓ </span>}
              All
            </button>
            {BUILTIN_ICON_CATEGORIES.map((cat) => (
              <button
                key={cat.id}
                type="button"
                className="choice-pill icon-picker-category-chip"
                aria-pressed={selectedCategory === cat.id}
                onClick={() => setSelectedCategory(cat.id)}
              >
                {selectedCategory === cat.id && <span aria-hidden="true">✓ </span>}
                {cat.label}
              </button>
            ))}
          </div>

          {filteredBuiltinIcons.length === 0 ? (
            <p className="card-copy">No icons matched &ldquo;{searchQuery.trim()}&rdquo;.</p>
          ) : (
            <div
              className="icon-picker-grid"
              data-pencil-color={tintColorKey}
              data-routine-theme={tintThemeKey}
            >
              {filteredBuiltinIcons.map((icon) => {
                const isSelected = canonicalSelectedBuiltinKey === icon.key;
                return (
                  <button
                    key={icon.key}
                    type="button"
                    className="choice-pill icon-picker-select"
                    aria-pressed={isSelected}
                    onClick={() => onSelect(icon.key, icon.label)}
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
          )}
        </div>
      ) : activeTab === "emoji" ? (
        <div
          id={emojiPanelId}
          role="tabpanel"
          aria-labelledby={emojiTabId}
          className="form-stack"
        >
          <div className="form-field">
            <label htmlFor={customEmojiInputId} className="form-label">
              Type any emoji
            </label>
            <div className="action-row">
              <input
                id={customEmojiInputId}
                type="text"
                className="text-input"
                placeholder="e.g. 🦕 or 🌈"
                value={customEmojiInput}
                onChange={(e) => setCustomEmojiInput(e.target.value)}
              />
              <button
                type="button"
                className="primary-button"
                disabled={!EmojiIconCodec.encode(customEmojiInput)}
                onClick={handleApplyCustomEmoji}
              >
                Use Emoji
              </button>
            </div>
          </div>

          <div className="form-field">
            <span className="form-label">Emoji Font Color</span>
            <div className="choice-grid" role="group" aria-label="Emoji font color">
              {[
                { key: "original", label: "Original" },
                { key: "ink", label: "Graphite" },
                ...PENCIL_BOX.map((s) => ({ key: s.key, label: s.label }))
              ].map((opt) => (
                <button
                  key={opt.key}
                  type="button"
                  className="choice-pill"
                  data-pencil-color={
                    opt.key !== "original" && opt.key !== "ink" ? opt.key : undefined
                  }
                  aria-pressed={emojiColorKey === opt.key}
                  onClick={() => setEmojiColorKey(opt.key)}
                >
                  {emojiColorKey === opt.key && <span aria-hidden="true">✓</span>}
                  <span>{opt.label}</span>
                </button>
              ))}
            </div>
          </div>

          <div className="form-field">
            <label htmlFor={`${baseId}-emoji-search`} className="visually-hidden">
              Search starter emojis
            </label>
            <input
              id={`${baseId}-emoji-search`}
              type="search"
              className="text-input"
              placeholder="Search emojis (e.g., dino, bath, book)..."
              value={emojiSearch}
              onChange={(e) => setEmojiSearch(e.target.value)}
            />
          </div>

          <div className="icon-picker-grid">
            {filteredStarterEmojis.map((option) => {
              const colorArg = emojiColorKey === "original" ? null : emojiColorKey;
              const encoded = EmojiIconCodec.encode(option.emoji, colorArg)!;
              const isSelected = selectedIconKey.trim() === encoded;
              return (
                <button
                  key={encoded}
                  type="button"
                  className="choice-pill icon-picker-select"
                  aria-pressed={isSelected}
                  onClick={() => onSelect(encoded, option.label)}
                >
                  <IconPreview iconKey={encoded} size={36} decorative />
                  <span className="icon-picker-label">{option.label}</span>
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
                      onClick={() => onSelect(iconKey, icon.label)}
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
