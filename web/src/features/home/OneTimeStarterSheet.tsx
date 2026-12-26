import { type Routine, type RoutineSegment, type RoutineThemeKey } from "@rootines/domain";
import { IconPreview } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";
import "./home.css";

export interface OneTimeStarterTemplate {
  readonly id: string;
  readonly title: string;
  readonly subtitle: string;
  readonly iconKey: string;
  readonly themeKey: RoutineThemeKey;
  readonly pencilColor: string;
  readonly segments: ReadonlyArray<{
    readonly title: string;
    readonly durationSeconds: number;
    readonly iconKey: string;
    readonly colorKey: string;
    readonly flexible?: boolean;
  }>;
}

export const ONE_TIME_STARTER_TEMPLATES: readonly OneTimeStarterTemplate[] = [
  {
    id: "baking_cookies",
    title: "Baking Cookies",
    subtitle: "4 steps · 25 min · Mixing, scooping & kitchen tidy",
    iconKey: "cookie",
    themeKey: "sunrise",
    pencilColor: "tangerine",
    segments: [
      { title: "Wash Hands & Apron", durationSeconds: 180, iconKey: "wash", colorKey: "sky" },
      { title: "Mix Dough", durationSeconds: 480, iconKey: "bowl", colorKey: "tangerine" },
      { title: "Scoop & Bake", durationSeconds: 600, iconKey: "cookie", colorKey: "gold" },
      { title: "Wipe Counter", durationSeconds: 240, iconKey: "sparkles", colorKey: "mint", flexible: true }
    ]
  },
  {
    id: "art_crafts",
    title: "Art & Crafts",
    subtitle: "3 steps · 20 min · Setup, create & clean brushes",
    iconKey: "palette",
    themeKey: "berry",
    pencilColor: "berry",
    segments: [
      { title: "Set Up Supplies", durationSeconds: 180, iconKey: "palette", colorKey: "berry" },
      { title: "Create Masterpiece", durationSeconds: 780, iconKey: "brush", colorKey: "lavender" },
      { title: "Clean Up & Dry", durationSeconds: 240, iconKey: "wash", colorKey: "mint", flexible: true }
    ]
  },
  {
    id: "tidy_up_blitz",
    title: "Tidy Up Blitz",
    subtitle: "3 steps · 10 min · Toys away, books & celebration",
    iconKey: "sparkles",
    themeKey: "meadow",
    pencilColor: "mint",
    segments: [
      { title: "Pick Up Toys", durationSeconds: 300, iconKey: "toys", colorKey: "mint" },
      { title: "Shelf Books", durationSeconds: 180, iconKey: "book", colorKey: "sky" },
      { title: "Final Room Check", durationSeconds: 120, iconKey: "star", colorKey: "gold", flexible: true }
    ]
  },
  {
    id: "blank_adventure",
    title: "Blank One-Time Adventure",
    subtitle: "Start fresh with your own custom steps",
    iconKey: "sparkles",
    themeKey: "sunshine",
    pencilColor: "gold",
    segments: [
      { title: "First Activity", durationSeconds: 300, iconKey: "star", colorKey: "gold" }
    ]
  }
];

export function buildOneTimeDraftFromTemplate(
  template: OneTimeStarterTemplate,
  householdId: string,
  userId: string
): Routine {
  const segments: RoutineSegment[] = template.segments.map((seg, idx) => ({
    segmentId: `seg_draft_${idx + 1}_${Math.random().toString(36).slice(2, 6)}`,
    title: seg.title,
    durationSeconds: seg.durationSeconds,
    iconKey: seg.iconKey,
    colorKey: seg.colorKey,
    soundCue: "chime",
    flexible: Boolean(seg.flexible),
    flexUnitCount: 1,
    flexUnitSeconds: 0
  }));

  return {
    id: "",
    householdId,
    createdByUserId: userId,
    title: template.id === "blank_adventure" ? "" : template.title,
    iconKey: template.iconKey,
    themeKey: template.themeKey,
    oneTime: true,
    targetTimeEnabled: false,
    targetHour: 17,
    targetMinute: 0,
    targetDays: [],
    startReminderEnabled: false,
    startReminderMinutesBefore: -1,
    assignedChildIds: [],
    sortOrder: 999,
    onTimeCompletions: 0,
    totalCompletions: 0,
    lastCompletedOnTime: false,
    childOnTimeCounts: {},
    childTotalCounts: {},
    segments
  };
}

export interface OneTimeStarterSheetProps {
  isOpen: boolean;
  onClose: () => void;
  onSelectTemplate: (template: OneTimeStarterTemplate) => void;
}

/**
 * Android-parity One-Time Adventure starter template sheet
 * (Baking Cookies, Art & Crafts, Tidy Up Blitz, Blank).
 */
export function OneTimeStarterSheet({
  isOpen,
  onClose,
  onSelectTemplate
}: OneTimeStarterSheetProps) {
  return (
    <ModalSheet
      isOpen={isOpen}
      onClose={onClose}
      title="Start a One-Time Adventure"
      testId="one-time-starter-sheet"
      footer={
        <button type="button" className="secondary-button" onClick={onClose}>
          Cancel
        </button>
      }
    >
      <p className="card-copy">
        Pick a quick template or start blank. One-time adventures auto-clear when finished unless
        you choose to keep them!
      </p>
      <div className="onetime-template-list">
        {ONE_TIME_STARTER_TEMPLATES.map((template) => (
          <button
            key={template.id}
            type="button"
            className="onetime-template-card"
            data-pencil-color={template.pencilColor}
            onClick={() => onSelectTemplate(template)}
          >
            <span className="onetime-template-icon" aria-hidden="true">
              <IconPreview iconKey={template.iconKey} customIcons={[]} size={28} decorative />
            </span>
            <span className="onetime-template-text">
              <span className="onetime-template-title">{template.title}</span>
              <span className="onetime-template-sub">{template.subtitle}</span>
            </span>
            <span className="onetime-template-arrow" aria-hidden="true">
              ›
            </span>
          </button>
        ))}
      </div>
    </ModalSheet>
  );
}
