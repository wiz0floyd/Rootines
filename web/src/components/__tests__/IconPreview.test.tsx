import fs from "node:fs";
import path from "node:path";
import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import {
  BUILTIN_ICONS,
  SketchStrokeCodec,
  contrastRatio,
  type CustomSketchIcon
} from "@rootines/domain";
import {
  IconPreview,
  SKETCH_COLOR_HEX,
  hasResolvedCustomIcon
} from "../IconPreview";
import { IconPickerModal } from "../IconPickerModal";
import {
  MAX_IMAGE_ICON_CHARS,
  encodeCanvasToImageIconData
} from "../imageIconEncoder";

const SAMPLE_VECTOR_DATA = SketchStrokeCodec.encode([
  {
    colorKey: "coral",
    widthCode: "m",
    points: [
      { x: 0.2, y: 0.2 },
      { x: 0.8, y: 0.8 }
    ]
  },
  {
    colorKey: "eraser",
    widthCode: "s",
    points: [{ x: 0.5, y: 0.5 }]
  }
]);

const SAMPLE_CUSTOM_ICONS: CustomSketchIcon[] = [
  {
    id: "dino_1",
    householdId: "hh_1",
    createdByUserId: "u_1",
    label: "Green Dino",
    iconType: "vector",
    strokesData: SAMPLE_VECTOR_DATA
  },
  {
    id: "mug_2",
    householdId: "hh_1",
    createdByUserId: "u_1",
    label: "Cocoa Mug",
    iconType: "photo",
    strokesData: "img_webp:UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA="
  },
  {
    id: "legacy_3",
    householdId: "hh_1",
    createdByUserId: "u_1",
    label: "Legacy Rocket",
    iconType: "vector",
    strokesData: SAMPLE_VECTOR_DATA
  },
  {
    id: "jpeg_4",
    householdId: "hh_1",
    createdByUserId: "u_1",
    label: "Puppy Photo",
    iconType: "photo",
    strokesData: "img_jpeg:/9j/4AAQSkZJRgABAQAAAQABAAD/"
  }
];

describe("IconPreview", () => {
  it("exports the 10-entry SKETCH_COLOR_HEX palette matching SketchStrokeCodec", () => {
    expect(Object.keys(SKETCH_COLOR_HEX).sort()).toEqual(
      [
        "berry",
        "coral",
        "eraser",
        "gold",
        "ink",
        "lavender",
        "mint",
        "periwinkle",
        "sky",
        "tangerine"
      ].sort()
    );
  });

  it("renders every built-in icon as a one-color vector shape with its label (AC-ICC1)", () => {
    for (const icon of BUILTIN_ICONS) {
      const { unmount } = render(<IconPreview iconKey={icon.key} />);
      const el = screen.getByRole("img", { name: icon.label });
      expect(el, icon.key).toHaveClass("icon-preview-tinted");
      expect(el.textContent, icon.key).toBe("");
      const shape = el.querySelector("svg path");
      expect(shape?.getAttribute("d"), icon.key).toMatch(/^M[\d\s.-]+/);
      expect(shape, icon.key).not.toHaveAttribute("fill");
      unmount();
    }
  });

  it("tints a built-in icon with an explicit pencil color outside a colored card (AC-ICC2)", () => {
    render(<IconPreview iconKey="star" colorKey="berry" />);
    expect(screen.getByRole("img", { name: "Star" })).toHaveAttribute("data-pencil-color", "berry");
  });

  it("renders Card Color emoji as a one-color shape that follows the card, and keeps Original emoji (AC-ICC4, AC-ICC5)", () => {
    const { rerender } = render(<IconPreview iconKey="emojic_card:🦕" />);
    const card = screen.getByRole("img", { name: "Dino" });
    expect(card).toHaveClass("icon-preview-silhouette", "icon-preview-tinted");
    expect(card.style.color).toBe("");

    rerender(<IconPreview iconKey="emojic_coral:🦕" />);
    expect(screen.getByRole("img", { name: "Dino" })).toHaveClass("icon-preview-silhouette");

    rerender(<IconPreview iconKey="emoji_🦕" />);
    const original = screen.getByRole("img", { name: "Dino" });
    expect(original).not.toHaveClass("icon-preview-silhouette");
    expect(original).not.toHaveClass("icon-preview-tinted");
  });

  it("renders decorative icons as aria-hidden", () => {
    const { container } = render(<IconPreview iconKey="star" decorative />);
    const el = container.firstElementChild;
    expect(el).toHaveAttribute("aria-hidden", "true");
    expect(screen.queryByRole("img")).toBeNull();
  });

  it("decodes vector sketch_<id> and legacy custom:<id> custom icons onto 1:1 circular warm #FFFDF7 medallions with 1.45x eraser and no square rect (AC-P1UX2)", () => {
    const { rerender } = render(
      <IconPreview iconKey="sketch_dino_1" customIcons={SAMPLE_CUSTOM_ICONS} size={48} />
    );
    let svg = screen.getByRole("img", { name: "Green Dino" });
    expect(svg.tagName.toLowerCase()).toBe("svg");
    expect(svg).toHaveAttribute("viewBox", "0 0 100 100");
    expect(svg).toHaveClass("icon-preview-svg", "icon-preview--circle");
    expect(svg.querySelector("rect")).toBeNull();
    const paper = svg.querySelector('[data-sketch-paper="true"]');
    expect(paper?.tagName.toLowerCase()).toBe("circle");
    expect(paper).toHaveAttribute("fill", "#FFFDF7");
    expect(svg.querySelector("g")).toBeNull();
    expect(svg.querySelector("path")).toHaveAttribute("stroke", SKETCH_COLOR_HEX.coral);
    const strokeCircles = Array.from(svg.querySelectorAll('circle:not([data-sketch-paper="true"])'));
    expect(strokeCircles).toHaveLength(1);
    expect(strokeCircles[0]).toHaveAttribute("fill", "#FFFDF7");
    expect(Number(strokeCircles[0]?.getAttribute("r"))).toBeCloseTo((4 * 1.45) / 2, 1);

    rerender(
      <IconPreview iconKey="custom:legacy_3" customIcons={SAMPLE_CUSTOM_ICONS} size={48} />
    );
    svg = screen.getByRole("img", { name: "Legacy Rocket" });
    expect(svg.querySelector("rect")).toBeNull();
    expect(svg.querySelector("path")).not.toBeNull();
  });

  it("supports shape='rounded' full-bleed #FFFDF7 paper cards for Drawing Space and frameless mode for parent circular medallions (AC-P1UX2)", () => {
    const { rerender } = render(
      <IconPreview
        iconKey="sketch_dino_1"
        customIcons={SAMPLE_CUSTOM_ICONS}
        size={72}
        shape="rounded"
      />
    );
    let svg = screen.getByRole("img", { name: "Green Dino" });
    expect(svg).toHaveClass("icon-preview-svg", "icon-preview--rounded");
    const rectPaper = svg.querySelector('rect[data-sketch-paper="true"]');
    expect(rectPaper).toHaveAttribute("fill", "#FFFDF7");
    expect(rectPaper).not.toHaveAttribute("rx");
    expect(svg.querySelector("g")).toBeNull();

    rerender(
      <IconPreview
        iconKey="sketch_dino_1"
        customIcons={SAMPLE_CUSTOM_ICONS}
        size={48}
        shape="circle"
        frameless
      />
    );
    svg = screen.getByRole("img", { name: "Green Dino" });
    expect(svg).toHaveClass("icon-preview-svg", "icon-preview--circle", "icon-preview--frameless");
    expect(svg.querySelector("rect")).toBeNull();

    rerender(
      <IconPreview
        iconKey="sketch_mug_2"
        customIcons={SAMPLE_CUSTOM_ICONS}
        size={48}
        shape="circle"
        frameless
      />
    );
    const img = screen.getByRole("img", { name: "Cocoa Mug" });
    expect(img).toHaveClass("icon-preview-img", "icon-preview--circle", "icon-preview--frameless");
  });

  it("identifies resolved custom icon keys via hasResolvedCustomIcon", () => {
    expect(hasResolvedCustomIcon("sketch_dino_1", SAMPLE_CUSTOM_ICONS)).toBe(true);
    expect(hasResolvedCustomIcon("custom:legacy_3", SAMPLE_CUSTOM_ICONS)).toBe(true);
    expect(hasResolvedCustomIcon("sketch_missing", SAMPLE_CUSTOM_ICONS)).toBe(false);
    expect(hasResolvedCustomIcon("brush_teeth", SAMPLE_CUSTOM_ICONS)).toBe(false);
    expect(hasResolvedCustomIcon("emoji_🦕", SAMPLE_CUSTOM_ICONS)).toBe(false);
  });

  it("renders native emoji_, tinted emojic_ with theme-aware CSS vars, and pyjamas/pajamas alias icons (#9)", () => {
    const { rerender } = render(<IconPreview iconKey="emoji_🦕" />);
    expect(screen.getByRole("img", { name: "Dino" })).toHaveTextContent("🦕");

    const tintKeys = [
      "coral",
      "tangerine",
      "gold",
      "mint",
      "sky",
      "periwinkle",
      "berry",
      "lavender"
    ] as const;

    for (const key of tintKeys) {
      rerender(<IconPreview iconKey={`emojic_${key}:★`} />);
      const tinted = screen.getByRole("img", { name: "Star Symbol" });
      expect(tinted).toHaveTextContent("★");
      expect(tinted.style.color).toBe(`var(--emoji-tint-${key})`);
    }

    rerender(<IconPreview iconKey="pyjamas" />);
    const canonicalShape = screen
      .getByRole("img", { name: "Pyjamas" })
      .querySelector("path")
      ?.getAttribute("d");
    expect(canonicalShape).toBeTruthy();

    rerender(<IconPreview iconKey="pajamas" />);
    expect(
      screen.getByRole("img", { name: "Pyjamas" }).querySelector("path")?.getAttribute("d")
    ).toBe(canonicalShape);
  });

  it("achieves >= 4.5:1 WCAG AA contrast for all 8 --emoji-tint-* tokens on dark and light card surfaces (#9)", () => {
    const tokensCss = fs.readFileSync(
      path.resolve(process.cwd(), "src/styles/tokens.css"),
      "utf-8"
    );

    const extractThemeBlock = (themeSelector: string): string => {
      const idx = tokensCss.indexOf(themeSelector);
      expect(idx, `Missing theme block ${themeSelector}`).toBeGreaterThanOrEqual(0);
      const braceStart = tokensCss.indexOf("{", idx);
      const braceEnd = tokensCss.indexOf("}", braceStart);
      return tokensCss.slice(braceStart + 1, braceEnd);
    };

    const tintKeys = [
      "coral",
      "tangerine",
      "gold",
      "mint",
      "sky",
      "periwinkle",
      "berry",
      "lavender"
    ] as const;

    const themeSurfaces: ReadonlyArray<{ selector: string; bgHex: string }> = [
      { selector: ':root[data-theme="daylight"]', bgHex: "#fffdf7" },
      { selector: ':root[data-theme="bedtime-dark"]', bgHex: "#232636" },
      { selector: ':root[data-theme="christmas-daylight"]', bgHex: "#fffdf9" },
      { selector: ':root[data-theme="christmas-dark"]', bgHex: "#1a2a25" }
    ];

    for (const { selector, bgHex } of themeSurfaces) {
      const block = extractThemeBlock(selector);
      for (const key of tintKeys) {
        const match = new RegExp(`--emoji-tint-${key}:\\s*(#[0-9a-fA-F]{6})`).exec(block);
        expect(match, `Missing --emoji-tint-${key} in ${selector}`).not.toBeNull();
        const hex = match![1]!;
        expect(
          contrastRatio(hex, bgHex),
          `${selector} --emoji-tint-${key} (${hex}) on ${bgHex}`
        ).toBeGreaterThanOrEqual(4.5);
      }
    }
  });

  it("renders photo custom icons as data URI <img> elements matching their mime prefix", () => {
    const { rerender } = render(
      <IconPreview iconKey="sketch_mug_2" customIcons={SAMPLE_CUSTOM_ICONS} size={48} />
    );
    let img = screen.getByRole("img", { name: "Cocoa Mug" });
    expect(img.tagName.toLowerCase()).toBe("img");
    expect(img).toHaveClass("icon-preview-img", "icon-preview--circle");
    expect(img.getAttribute("src")).toMatch(/^data:image\/webp;base64,/);

    rerender(
      <IconPreview iconKey="sketch_jpeg_4" customIcons={SAMPLE_CUSTOM_ICONS} size={48} />
    );
    img = screen.getByRole("img", { name: "Puppy Photo" });
    expect(img.getAttribute("src")).toMatch(/^data:image\/jpeg;base64,/);
  });

  it("falls back to the star shape for unknown icon keys", () => {
    const { rerender } = render(<IconPreview iconKey="star" />);
    const starShape = screen.getByRole("img", { name: "Star" }).querySelector("path")?.getAttribute("d");
    expect(starShape).toBeTruthy();
    rerender(<IconPreview iconKey="does_not_exist" customIcons={SAMPLE_CUSTOM_ICONS} />);
    expect(
      screen.getByRole("img", { name: "Star" }).querySelector("path")?.getAttribute("d")
    ).toBe(starShape);
  });
});

describe("IconPickerModal", () => {
  it("previews icons in the color of the step, routine, or child being edited (AC-ICC3)", () => {
    const base = {
      isOpen: true,
      selectedIconKey: "brush_teeth",
      customIcons: [],
      onSelect: vi.fn(),
      onClose: vi.fn()
    };
    const { rerender } = render(<IconPickerModal {...base} tintColorKey="coral" />);
    const tile = () => screen.getByRole("button", { name: /^Bath/ });
    expect(tile().closest("[data-pencil-color]")).toHaveAttribute("data-pencil-color", "coral");

    rerender(<IconPickerModal {...base} tintThemeKey="ocean" />);
    expect(tile().closest("[data-routine-theme]")).toHaveAttribute("data-routine-theme", "ocean");
  });

  it("switches between Storybook Icons and My Icons tabs with checkmark cues and inline Edit button on vector icons (AC-DS8)", () => {
    const onSelect = vi.fn();
    const onClose = vi.fn();
    const onEditCustomIcon = vi.fn();

    render(
      <IconPickerModal
        isOpen={true}
        selectedIconKey="brush_teeth"
        customIcons={SAMPLE_CUSTOM_ICONS}
        onSelect={onSelect}
        onClose={onClose}
        onEditCustomIcon={onEditCustomIcon}
      />
    );

    const storybookTab = screen.getByRole("tab", { name: "Storybook Icons" });
    const myIconsTab = screen.getByRole("tab", { name: /My Icons \(4\)/i });
    expect(storybookTab).toHaveAttribute("aria-selected", "true");
    expect(myIconsTab).toHaveAttribute("aria-selected", "false");

    const selectedBtn = screen.getByRole("button", { name: /Brush Teeth/i });
    expect(selectedBtn).toHaveAttribute("aria-pressed", "true");
    expect(selectedBtn).toHaveTextContent("✓");

    fireEvent.click(screen.getByRole("button", { name: /Potty/i }));
    expect(onSelect).toHaveBeenCalledWith("potty", "Potty");

    fireEvent.click(myIconsTab);
    expect(myIconsTab).toHaveAttribute("aria-selected", "true");

    // Vector icon gets an Edit button; photo icon does NOT.
    const editDino = screen.getByRole("button", { name: "Edit Green Dino" });
    expect(editDino).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Edit Cocoa Mug" })).toBeNull();

    fireEvent.click(editDino);
    expect(onEditCustomIcon).toHaveBeenCalledWith("dino_1");

    fireEvent.click(screen.getByRole("button", { name: /Cocoa Mug/i }));
    expect(onSelect).toHaveBeenCalledWith("sketch_mug_2", "Cocoa Mug");
  });

  it("renders category filter chips in a compact horizontally scrollable strip (#21)", () => {
    render(
      <IconPickerModal
        isOpen={true}
        selectedIconKey="brush_teeth"
        customIcons={SAMPLE_CUSTOM_ICONS}
        onSelect={vi.fn()}
        onClose={vi.fn()}
      />
    );

    const categoryGroup = screen.getByRole("group", { name: "Icon categories" });
    expect(categoryGroup).toHaveClass("icon-picker-categories");
    const chips = Array.from(categoryGroup.querySelectorAll("button"));
    expect(chips.length).toBeGreaterThan(1);
    for (const chip of chips) {
      expect(chip).toHaveClass("choice-pill", "icon-picker-category-chip");
    }

    const sharedCss = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/shared.css"),
      "utf-8"
    );
    const categoriesMatch = /\.icon-picker-categories\s*\{([^}]*)\}/.exec(sharedCss);
    expect(categoriesMatch).not.toBeNull();
    const categoriesBody = categoriesMatch![1]!;
    expect(categoriesBody).toContain("overflow-x: auto;");
    expect(categoriesBody).toContain("flex-wrap: nowrap;");
    expect(categoriesBody).toContain("scrollbar-width: thin;");
    expect(sharedCss).toMatch(/\.icon-picker-category-chip\s*\{[^}]*flex-shrink:\s*0;/);
  });

  it("shows empty state in My Icons when no custom icons exist", () => {
    render(
      <IconPickerModal
        isOpen={true}
        selectedIconKey="star"
        customIcons={[]}
        onSelect={vi.fn()}
        onClose={vi.fn()}
      />
    );

    fireEvent.click(screen.getByRole("tab", { name: /My Icons \(0\)/i }));
    expect(screen.getByText(/no custom icons yet/i)).toBeInTheDocument();
  });

  it("supports Emoji Font Color tinting and live starter emoji search (Loop 6 parity)", () => {
    const onSelect = vi.fn();
    render(
      <IconPickerModal
        isOpen={true}
        selectedIconKey="star"
        customIcons={[]}
        onSelect={onSelect}
        onClose={vi.fn()}
      />
    );

    fireEvent.click(screen.getByRole("tab", { name: "Emoji" }));
    fireEvent.click(screen.getByRole("button", { name: "Strawberry" }));
    fireEvent.change(screen.getByPlaceholderText(/Search emojis/i), { target: { value: "dino" } });
    fireEvent.click(screen.getByRole("button", { name: /Dino/i }));
    expect(onSelect).toHaveBeenCalledWith("emojic_coral:🦕", "Dino");
  });
});

describe("imageIconEncoder", () => {
  it("encodes canvas data URLs below MAX_IMAGE_ICON_CHARS and falls back to jpeg if webp yields png", () => {
    const fakeCanvas = {
      toDataURL: vi.fn((type: string) => {
        if (type === "image/webp") {
          return "data:image/png;base64," + "A".repeat(20_000);
        }
        if (type === "image/jpeg") {
          return "data:image/jpeg;base64," + "B".repeat(500);
        }
        return "data:image/png;base64," + "A".repeat(20_000);
      }),
      getContext: vi.fn(() => null)
    } as unknown as HTMLCanvasElement;

    const result = encodeCanvasToImageIconData(fakeCanvas, "My_Photo-01.png");
    expect(result.encodedData.startsWith("img_jpeg:")).toBe(true);
    expect(result.encodedData.length).toBeLessThanOrEqual(MAX_IMAGE_ICON_CHARS);
    expect(result.label).toBe("My Photo 01");
  });
});
