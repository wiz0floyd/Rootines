import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import {
  BUILTIN_ICONS,
  SketchStrokeCodec,
  type CustomSketchIcon
} from "@rootines/domain";
import { IconPreview, SKETCH_COLOR_HEX } from "../IconPreview";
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

  it("renders built-in icon glyph with accessible role and label", () => {
    render(<IconPreview iconKey="brush_teeth" />);
    const el = screen.getByRole("img", { name: "Brush Teeth" });
    expect(el).toHaveTextContent("🪥");
  });

  it("renders decorative icons as aria-hidden", () => {
    const { container } = render(<IconPreview iconKey="star" decorative />);
    const el = container.firstElementChild;
    expect(el).toHaveAttribute("aria-hidden", "true");
    expect(screen.queryByRole("img")).toBeNull();
  });

  it("decodes vector sketch_<id> and legacy custom:<id> custom icons onto warm #FFFDF7 paper with 1.45x eraser", () => {
    const { rerender } = render(
      <IconPreview iconKey="sketch_dino_1" customIcons={SAMPLE_CUSTOM_ICONS} size={48} />
    );
    let svg = screen.getByRole("img", { name: "Green Dino" });
    expect(svg.tagName.toLowerCase()).toBe("svg");
    expect(svg).toHaveAttribute("viewBox", "0 0 100 100");
    expect(svg.querySelector("rect")).toHaveAttribute("fill", "#FFFDF7");
    expect(svg.querySelector("path")).toHaveAttribute("stroke", SKETCH_COLOR_HEX.coral);
    expect(svg.querySelector("circle")).toHaveAttribute("fill", "#FFFDF7");
    expect(Number(svg.querySelector("circle")?.getAttribute("r"))).toBeCloseTo((4 * 1.45) / 2, 1);

    rerender(
      <IconPreview iconKey="custom:legacy_3" customIcons={SAMPLE_CUSTOM_ICONS} size={48} />
    );
    svg = screen.getByRole("img", { name: "Legacy Rocket" });
    expect(svg.querySelector("path")).not.toBeNull();
  });

  it("renders native emoji_, tinted emojic_, and pyjamas/pajamas alias icons", () => {
    const { rerender } = render(<IconPreview iconKey="emoji_🦕" />);
    expect(screen.getByRole("img", { name: "Dino" })).toHaveTextContent("🦕");

    rerender(<IconPreview iconKey="emojic_coral:★" />);
    const tinted = screen.getByRole("img", { name: "Star Symbol" });
    expect(tinted).toHaveTextContent("★");

    rerender(<IconPreview iconKey="pyjamas" />);
    expect(screen.getByRole("img", { name: "Pyjamas" })).toHaveTextContent("🩳");

    rerender(<IconPreview iconKey="pajamas" />);
    expect(screen.getByRole("img", { name: "Pyjamas" })).toHaveTextContent("🩳");
  });

  it("renders photo custom icons as data URI <img> elements matching their mime prefix", () => {
    const { rerender } = render(
      <IconPreview iconKey="sketch_mug_2" customIcons={SAMPLE_CUSTOM_ICONS} size={48} />
    );
    let img = screen.getByRole("img", { name: "Cocoa Mug" });
    expect(img.tagName.toLowerCase()).toBe("img");
    expect(img.getAttribute("src")).toMatch(/^data:image\/webp;base64,/);

    rerender(
      <IconPreview iconKey="sketch_jpeg_4" customIcons={SAMPLE_CUSTOM_ICONS} size={48} />
    );
    img = screen.getByRole("img", { name: "Puppy Photo" });
    expect(img.getAttribute("src")).toMatch(/^data:image\/jpeg;base64,/);
  });

  it("falls back to star glyph for unknown icon keys", () => {
    render(<IconPreview iconKey="does_not_exist" customIcons={SAMPLE_CUSTOM_ICONS} />);
    const star = BUILTIN_ICONS.find((i) => i.key === "star")!;
    expect(screen.getByRole("img", { name: star.label })).toHaveTextContent(star.glyph);
  });
});

describe("IconPickerModal", () => {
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
    const myIconsTab = screen.getByRole("tab", { name: "My Icons" });
    expect(storybookTab).toHaveAttribute("aria-selected", "true");
    expect(myIconsTab).toHaveAttribute("aria-selected", "false");

    const selectedBtn = screen.getByRole("button", { name: /Brush Teeth/i });
    expect(selectedBtn).toHaveAttribute("aria-pressed", "true");
    expect(selectedBtn).toHaveTextContent("✓");

    fireEvent.click(screen.getByRole("button", { name: /Potty/i }));
    expect(onSelect).toHaveBeenCalledWith("potty");

    fireEvent.click(myIconsTab);
    expect(myIconsTab).toHaveAttribute("aria-selected", "true");

    // Vector icon gets an Edit button; photo icon does NOT.
    const editDino = screen.getByRole("button", { name: "Edit Green Dino" });
    expect(editDino).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Edit Cocoa Mug" })).toBeNull();

    fireEvent.click(editDino);
    expect(onEditCustomIcon).toHaveBeenCalledWith("dino_1");

    fireEvent.click(screen.getByRole("button", { name: /Cocoa Mug/i }));
    expect(onSelect).toHaveBeenCalledWith("sketch_mug_2");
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

    fireEvent.click(screen.getByRole("tab", { name: "My Icons" }));
    expect(screen.getByText(/no custom icons yet/i)).toBeInTheDocument();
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
