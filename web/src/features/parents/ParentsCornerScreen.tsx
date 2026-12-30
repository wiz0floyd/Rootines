import { useEffect, useId, useMemo, useRef, useState, type ChangeEvent } from "react";
import {
  ALL_THEME_KEYS,
  DEFAULT_TREE_INCENTIVE_TARGET_STARS,
  StarAdjustmentCodec,
  StarAdjustmentMath,
  StarAdjustmentReason,
  THEME_TOKENS,
  TREE_INCENTIVE_PRESETS,
  TreeGroveCodec,
  TreeGrowthEngine,
  type ChildProfile,
  type ThemeKey
} from "@rootines/domain";
import { playCue } from "../../audio/chimeAudioEngine";
import { AccessibleSwitchRow } from "../../components/AccessibleSwitchRow";
import { GrowingTreeIllustration } from "../../components/GrowingTreeIllustration";
import { IconPickerModal } from "../../components/IconPickerModal";
import { IconPreview } from "../../components/IconPreview";
import { APP_VERSION } from "../../appVersion";
import { UnsentChangesError, useRoutineStore, type CloudSyncState } from "../../data/routineStore";
import { PlantNewTreeModal } from "../home/PlantNewTreeModal";
import { UnsentWarning } from "./UnsentWarning";
import {
  SOCIAL_AUTH_PROVIDER_LABELS,
  type SocialAuthProvider,
  type SyncCheckReport,
  type SyncProbeStep
} from "../../data/supabaseAdapter";
import "../../components/shared.css";
import "./parents.css";

export interface ParentsCornerScreenProps {
  themeKey: ThemeKey;
  isDark: boolean;
  isChristmas: boolean;
  onSelectTheme: (key: ThemeKey) => void;
  onToggleDark: () => void;
  onToggleChristmas: () => void;
  onBack: () => void;
}

const RECENT_HISTORY_PREVIEW_COUNT = 3;

const CHILD_COLOR_OPTIONS = [
  { key: "mint", label: "Mint" },
  { key: "coral", label: "Coral" },
  { key: "sky", label: "Sky" },
  { key: "gold", label: "Gold" },
  { key: "tangerine", label: "Tangerine" },
  { key: "lavender", label: "Lavender" },
  { key: "berry", label: "Berry" },
  { key: "periwinkle", label: "Periwinkle" }
] as const;

const REMINDER_LEAD_OPTIONS = [
  { minutes: 0, label: "At start", ariaLabel: "At start — default reminder" },
  { minutes: 5, label: "5 min", ariaLabel: "5 min — default reminder 5 minutes before start" },
  { minutes: 10, label: "10 min", ariaLabel: "10 min — default reminder 10 minutes before start" },
  { minutes: 15, label: "15 min", ariaLabel: "15 min — default reminder 15 minutes before start" },
  { minutes: 30, label: "30 min", ariaLabel: "30 min — default reminder 30 minutes before start" }
] as const;

function formatIsoDate(date: Date = new Date()): string {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

function formatAdjustmentTimestamp(epochMillis: number): string {
  try {
    return new Date(epochMillis).toLocaleString(undefined, {
      month: "short",
      day: "numeric",
      hour: "numeric",
      minute: "2-digit"
    });
  } catch {
    return String(epochMillis);
  }
}

function formatDeltaLabel(delta: number): string {
  if (delta > 0) return `+${delta} ★`;
  if (delta < 0) return `−${Math.abs(delta)} ★`;
  return "0 ★";
}

function syncBadgeMeta(state: CloudSyncState): {
  symbol: string;
  label: string;
  variantClass: string;
} {
  switch (state) {
    case "synced":
      return { symbol: "✓", label: "Synced", variantClass: "" };
    case "syncing":
      return { symbol: "↻", label: "Syncing…", variantClass: "badge-pill--muted" };
    case "offline":
      return { symbol: "!", label: "Offline", variantClass: "badge-pill--muted" };
    case "error":
      return { symbol: "✕", label: "Sync Error", variantClass: "badge-pill--alert" };
    case "local":
    default:
      return { symbol: "○", label: "On-Device Only", variantClass: "badge-pill--muted" };
  }
}

function probeStatusMeta(status: SyncProbeStep["status"]): {
  symbol: string;
  label: string;
  variantClass: string;
} {
  switch (status) {
    case "pass":
      return { symbol: "✓", label: "Pass", variantClass: "" };
    case "fail":
      return { symbol: "✕", label: "Fail", variantClass: "badge-pill--alert" };
    case "warn":
    default:
      return { symbol: "!", label: "Warn", variantClass: "badge-pill--muted" };
  }
}

async function readFileAsText(file: File): Promise<string> {
  if (typeof file.text === "function") {
    return file.text();
  }
  return new Promise<string>((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(typeof reader.result === "string" ? reader.result : "");
    reader.onerror = () => reject(reader.error ?? new Error("Could not read selected file."));
    reader.readAsText(file);
  });
}

function triggerJsonDownload(filename: string, contents: string): void {
  if (typeof document === "undefined") return;
  const hasObjectUrl =
    typeof URL !== "undefined" &&
    typeof URL.createObjectURL === "function" &&
    typeof URL.revokeObjectURL === "function";

  const blob = new Blob([contents], { type: "application/json" });
  const link = document.createElement("a");
  link.download = filename;

  if (hasObjectUrl) {
    const objectUrl = URL.createObjectURL(blob);
    link.href = objectUrl;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(objectUrl);
    return;
  }

  link.href = `data:application/json;charset=utf-8,${encodeURIComponent(contents)}`;
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
}

function pluralize(count: number, singular: string, plural: string): string {
  return `${count} ${count === 1 ? singular : plural}`;
}

function SocialProviderMark({ provider }: { provider: SocialAuthProvider }) {
  switch (provider) {
    case "google":
      return (
        <svg className="parents-oauth-icon" viewBox="0 0 24 24" aria-hidden="true">
          <path
            fill="currentColor"
            d="M21.8 12.23c0-.72-.06-1.41-.19-2.08H12v3.94h5.49a4.7 4.7 0 0 1-2.04 3.08v2.56h3.3c1.93-1.78 3.05-4.4 3.05-7.5Z"
          />
          <path
            fill="currentColor"
            d="M12 22.2c2.76 0 5.07-.91 6.76-2.47l-3.3-2.56c-.91.61-2.08.98-3.46.98-2.66 0-4.91-1.8-5.71-4.21H2.88v2.64A10.2 10.2 0 0 0 12 22.2Z"
          />
          <path
            fill="currentColor"
            d="M6.29 13.94a6.12 6.12 0 0 1 0-3.88V7.42H2.88a10.2 10.2 0 0 0 0 9.16l3.41-2.64Z"
          />
          <path
            fill="currentColor"
            d="M12 5.85c1.5 0 2.85.52 3.91 1.53l2.93-2.93C17.06 2.8 14.75 1.8 12 1.8A10.2 10.2 0 0 0 2.88 7.42l3.41 2.64C7.09 7.65 9.34 5.85 12 5.85Z"
          />
        </svg>
      );
    case "apple":
      return (
        <svg className="parents-oauth-icon" viewBox="0 0 24 24" aria-hidden="true">
          <path
            fill="currentColor"
            d="M16.37 12.7c-.02-2.25 1.84-3.34 1.92-3.39-1.05-1.53-2.68-1.74-3.26-1.76-1.38-.14-2.71.82-3.41.82-.71 0-1.79-.8-2.95-.78-1.51.02-2.91.88-3.69 2.24-1.58 2.74-.4 6.79 1.13 9.01.75 1.09 1.64 2.31 2.82 2.27 1.13-.05 1.56-.73 2.93-.73 1.37 0 1.75.73 2.95.71 1.22-.02 1.99-1.11 2.73-2.2.86-1.26 1.22-2.49 1.24-2.55-.03-.01-2.38-.91-2.41-3.64ZM14.12 5.95c.62-.76 1.04-1.81.93-2.86-.9.04-1.99.6-2.63 1.36-.57.66-1.08 1.73-.94 2.75 1 .08 2.02-.5 2.64-1.25Z"
          />
        </svg>
      );
    case "facebook":
      return (
        <svg className="parents-oauth-icon" viewBox="0 0 24 24" aria-hidden="true">
          <path
            fill="currentColor"
            d="M13.5 21.5v-8.2h2.76l.41-3.2H13.5V8.06c0-.93.26-1.56 1.59-1.56h1.7V3.64c-.3-.04-1.31-.14-2.49-.14-2.47 0-4.16 1.51-4.16 4.28v2.32H7.34v3.2h2.8v8.2h3.36Z"
          />
        </svg>
      );
  }
}

function readOAuthCallbackError(): string | null {
  if (typeof window === "undefined") return null;
  const searchParams = new URLSearchParams(window.location.search);
  const hashRaw = window.location.hash.replace(/^#/, "");
  const hashParams = new URLSearchParams(hashRaw.includes("=") ? hashRaw : "");
  const message =
    searchParams.get("error_description") ??
    hashParams.get("error_description") ??
    searchParams.get("error") ??
    hashParams.get("error");
  if (!message || message.trim().length === 0) return null;

  try {
    const cleanUrl = `${window.location.pathname || "/"}${
      hashRaw && !hashRaw.includes("error") ? `#${hashRaw}` : ""
    }`;
    window.history.replaceState(window.history.state, "", cleanUrl);
  } catch {
    // Ignore history restrictions in sandboxed/iframe contexts
  }
  return message.trim();
}

export function ParentsCornerScreen({
  themeKey,
  isChristmas,
  onSelectTheme,
  onBack
}: ParentsCornerScreenProps) {
  const store = useRoutineStore();
  const {
    children,
    customIcons,
    parentSettings,
    selectedChild,
    syncStatus,
    authUser,
    household,
    isSupabaseConfigured
  } = store;

  const baseId = useId();
  const moreOptionsId = `${baseId}-more-star-options`;
  const backupInputRef = useRef<HTMLInputElement | null>(null);
  const iconsInputRef = useRef<HTMLInputElement | null>(null);

  // Active child selection inside Parents Corner
  const [editedChildId, setEditedChildId] = useState<string>(
    () => selectedChild?.id ?? children[0]?.id ?? ""
  );

  const activeChild: ChildProfile | null = useMemo(() => {
    return (
      children.find((child) => child.id === editedChildId) ??
      selectedChild ??
      children[0] ??
      null
    );
  }, [children, editedChildId, selectedChild]);

  useEffect(() => {
    if (activeChild && activeChild.id !== editedChildId) {
      setEditedChildId(activeChild.id);
    }
  }, [activeChild, editedChildId]);

  const savedOnTime = activeChild?.onTimeCompletions ?? 0;
  const savedTotal = activeChild?.totalCompletions ?? savedOnTime;

  // Manual star adjustment state
  const [previewOnTime, setPreviewOnTime] = useState<number>(savedOnTime);
  const [previewIsReset, setPreviewIsReset] = useState(false);
  const [selectedReason, setSelectedReason] = useState<StarAdjustmentReason>(
    StarAdjustmentReason.OUTSIDE_FACTOR
  );
  const [showMoreStarOptions, setShowMoreStarOptions] = useState(false);
  const [exactCountInput, setExactCountInput] = useState(String(savedOnTime));
  const [exactCountError, setExactCountError] = useState<string | null>(null);
  const [confirmResetTree, setConfirmResetTree] = useState(false);
  const [showAllHistory, setShowAllHistory] = useState(false);
  const [starStatus, setStarStatus] = useState<string | null>(null);
  const [starError, setStarError] = useState<string | null>(null);
  const [savingStars, setSavingStars] = useState(false);

  // Tree Incentive & Grove Goal state
  const savedIncentiveTitle = TreeGroveCodec.sanitizeIncentiveTitle(
    activeChild?.treeIncentiveTitle
  );
  const savedIncentiveTarget = TreeGroveCodec.clampTargetStars(
    activeChild?.treeIncentiveTargetStars ?? DEFAULT_TREE_INCENTIVE_TARGET_STARS
  );
  const savedGroveCount = (activeChild?.treeGroveHistory ?? []).length;

  const [incentiveTitleInput, setIncentiveTitleInput] = useState<string>(savedIncentiveTitle);
  const [incentiveTargetInput, setIncentiveTargetInput] = useState<string>(
    String(savedIncentiveTarget)
  );
  const [incentiveStatus, setIncentiveStatus] = useState<string | null>(null);
  const [incentiveError, setIncentiveError] = useState<string | null>(null);
  const [savingIncentive, setSavingIncentive] = useState(false);
  const [plantModalOpen, setPlantModalOpen] = useState(false);
  const [plantingTree, setPlantingTree] = useState(false);

  useEffect(() => {
    setPreviewOnTime(savedOnTime);
    setPreviewIsReset(false);
    setExactCountInput(String(savedOnTime));
    setExactCountError(null);
    setConfirmResetTree(false);
    setShowAllHistory(false);
  }, [activeChild?.id, savedOnTime, savedTotal]);

  useEffect(() => {
    setIncentiveTitleInput(savedIncentiveTitle);
    setIncentiveTargetInput(String(savedIncentiveTarget));
    setIncentiveError(null);
    setPlantModalOpen(false);
  }, [activeChild?.id, savedIncentiveTitle, savedIncentiveTarget]);

  const previewCounts = useMemo(
    () =>
      StarAdjustmentMath.computeNextCounts(
        savedOnTime,
        savedTotal,
        previewOnTime,
        previewIsReset
      ),
    [savedOnTime, savedTotal, previewOnTime, previewIsReset]
  );

  const savedTree = useMemo(
    () => TreeGrowthEngine.evaluate(savedOnTime, savedTotal),
    [savedOnTime, savedTotal]
  );
  const previewTree = useMemo(
    () =>
      TreeGrowthEngine.evaluate(
        previewCounts.onTimeCompletions,
        previewCounts.totalCompletions
      ),
    [previewCounts.onTimeCompletions, previewCounts.totalCompletions]
  );

  const hasPendingStarChange =
    previewCounts.onTimeCompletions !== savedOnTime ||
    previewCounts.totalCompletions !== savedTotal;
  const previewDelta = previewCounts.onTimeCompletions - savedOnTime;
  const leveledUp = previewTree.stage.minOnTimeCompletions > savedTree.stage.minOnTimeCompletions;
  const progressPercent = Math.round(previewTree.progressToNextStage * 100);

  const decodedHistory = useMemo(() => {
    if (!activeChild) return [];
    const items = [];
    for (const rawEntry of activeChild.starAdjustmentHistory.slice(
      0,
      StarAdjustmentCodec.MAX_HISTORY_ENTRIES
    )) {
      const decoded = StarAdjustmentCodec.decode(rawEntry);
      if (decoded) items.push(decoded);
    }
    return items;
  }, [activeChild]);

  const visibleHistory = showAllHistory
    ? decodedHistory
    : decodedHistory.slice(0, RECENT_HISTORY_PREVIEW_COUNT);
  const hasMoreHistory = decodedHistory.length > RECENT_HISTORY_PREVIEW_COUNT;

  // Child Profiles CRUD state
  const [showAddChildForm, setShowAddChildForm] = useState(false);
  const [newChildName, setNewChildName] = useState("");
  const [newChildAvatar, setNewChildAvatar] = useState("star");
  const [newChildColor, setNewChildColor] = useState("mint");

  const [editingProfileId, setEditingProfileId] = useState<string | null>(null);
  const [editProfileName, setEditProfileName] = useState("");
  const [editProfileAvatar, setEditProfileAvatar] = useState("star");
  const [editProfileColor, setEditProfileColor] = useState("mint");
  const [avatarPickerTarget, setAvatarPickerTarget] = useState<"new" | "edit" | null>(null);

  const [pendingDeleteChildId, setPendingDeleteChildId] = useState<string | null>(null);
  const [childFeedback, setChildFeedback] = useState<string | null>(null);
  const [childError, setChildError] = useState<string | null>(null);

  // Cloud sync, Auth, Household & Diagnostics state
  const [diagnosticsReport, setDiagnosticsReport] = useState<SyncCheckReport | null>(null);
  const [runningDiagnostics, setRunningDiagnostics] = useState(false);
  const [authEmail, setAuthEmail] = useState("");
  const [authPassword, setAuthPassword] = useState("");
  const [authDisplayName, setAuthDisplayName] = useState("");
  const [authStatus, setAuthStatus] = useState<string | null>(null);
  const [authError, setAuthError] = useState<string | null>(() => readOAuthCallbackError());
  const [pendingOAuthProvider, setPendingOAuthProvider] = useState<SocialAuthProvider | null>(null);
  const [joinCodeInput, setJoinCodeInput] = useState("");
  const [newHouseholdName, setNewHouseholdName] = useState("");
  const [confirmLeaveHousehold, setConfirmLeaveHousehold] = useState(false);
  const [unsentOnLeave, setUnsentOnLeave] = useState(0);
  const [unsentOnSwitch, setUnsentOnSwitch] = useState<{
    count: number;
    to: "join" | "create";
  } | null>(null);
  const [confirmDeleteAccount, setConfirmDeleteAccount] = useState(false);

  // Backup & Restore state
  const [backupStatus, setBackupStatus] = useState<string | null>(null);
  const [backupError, setBackupError] = useState<string | null>(null);

  // Handlers: Child Switcher
  const handleSelectChild = (childId: string) => {
    setEditedChildId(childId);
    setStarStatus(null);
    setStarError(null);
    void store.updateParentSettings({ selectedChildId: childId });
  };

  // Handlers: Manual Star Adjustments
  const handleStepStar = (delta: number) => {
    setStarStatus(null);
    setStarError(null);
    setExactCountError(null);
    setConfirmResetTree(false);
    setPreviewIsReset(false);
    setPreviewOnTime((current) => {
      const base = previewIsReset ? 0 : current;
      return Math.min(Math.max(base + delta, 0), StarAdjustmentMath.MAX_STARS);
    });
  };

  const handleSaveStars = async () => {
    if (!activeChild || !hasPendingStarChange || savingStars) return;
    setSavingStars(true);
    setStarError(null);
    setStarStatus(null);
    try {
      const reason = previewIsReset ? StarAdjustmentReason.TREE_RESET : selectedReason;
      await store.adjustChildStars(
        activeChild.id,
        previewCounts.onTimeCompletions,
        previewCounts.totalCompletions,
        reason
      );
      setStarStatus(
        `Saved ${previewCounts.onTimeCompletions} ★ for ${activeChild.name}.`
      );
    } catch (err) {
      setStarError(err instanceof Error ? err.message : "Could not save star adjustment.");
    } finally {
      setSavingStars(false);
    }
  };

  const handleSaveIncentive = async () => {
    if (!activeChild || savingIncentive) return;
    const cleanedTitle = TreeGroveCodec.sanitizeIncentiveTitle(incentiveTitleInput);
    if (cleanedTitle.length === 0) {
      setIncentiveError("Enter an incentive or reward name before saving.");
      setIncentiveStatus(null);
      return;
    }
    const trimmedTarget = incentiveTargetInput.trim();
    if (!/^\d+$/.test(trimmedTarget)) {
      setIncentiveError(
        `Enter a whole number between ${TreeGroveCodec.MIN_TARGET_STARS} and ${TreeGroveCodec.MAX_TARGET_STARS}.`
      );
      setIncentiveStatus(null);
      return;
    }
    const parsedTarget = Number.parseInt(trimmedTarget, 10);
    if (
      !Number.isInteger(parsedTarget) ||
      parsedTarget < TreeGroveCodec.MIN_TARGET_STARS ||
      parsedTarget > TreeGroveCodec.MAX_TARGET_STARS
    ) {
      setIncentiveError(
        `Enter a whole number between ${TreeGroveCodec.MIN_TARGET_STARS} and ${TreeGroveCodec.MAX_TARGET_STARS}.`
      );
      setIncentiveStatus(null);
      return;
    }

    setSavingIncentive(true);
    setIncentiveError(null);
    setIncentiveStatus(null);
    try {
      await store.updateChildTreeIncentive(activeChild.id, cleanedTitle, parsedTarget);
      setIncentiveStatus(
        `Saved incentive goal "${cleanedTitle}" (${parsedTarget} ★) for ${activeChild.name}.`
      );
    } catch (err) {
      setIncentiveError(err instanceof Error ? err.message : "Could not save incentive goal.");
    } finally {
      setSavingIncentive(false);
    }
  };

  const handleClearIncentive = async () => {
    if (!activeChild || savingIncentive) return;
    setSavingIncentive(true);
    setIncentiveError(null);
    setIncentiveStatus(null);
    try {
      await store.updateChildTreeIncentive(
        activeChild.id,
        "",
        DEFAULT_TREE_INCENTIVE_TARGET_STARS
      );
      setIncentiveTitleInput("");
      setIncentiveTargetInput(String(DEFAULT_TREE_INCENTIVE_TARGET_STARS));
      setIncentiveStatus(`Cleared active tree incentive for ${activeChild.name}.`);
    } catch (err) {
      setIncentiveError(err instanceof Error ? err.message : "Could not clear incentive.");
    } finally {
      setSavingIncentive(false);
    }
  };

  const handleConfirmPlantNewTree = async (keepIncentive: boolean) => {
    if (!activeChild || plantingTree) return;
    setPlantingTree(true);
    setIncentiveError(null);
    setIncentiveStatus(null);
    try {
      await store.redeemTreeIncentive(activeChild.id, { keepIncentive });
      if (parentSettings.chimesEnabled) {
        playCue("fanfare");
      }
      setPlantModalOpen(false);
      setIncentiveStatus(
        `Planted a fresh Tiny Sprout for ${activeChild.name} and saved their grown tree to the Grove!`
      );
    } catch (err) {
      setIncentiveError(err instanceof Error ? err.message : "Could not plant a new tree.");
    } finally {
      setPlantingTree(false);
    }
  };

  const handleApplyExactCount = () => {
    const trimmed = exactCountInput.trim();
    if (!/^\d+$/.test(trimmed)) {
      setExactCountError(`Enter a whole number between 0 and ${StarAdjustmentMath.MAX_STARS}.`);
      return;
    }
    const parsed = Number.parseInt(trimmed, 10);
    if (!Number.isInteger(parsed) || parsed < 0 || parsed > StarAdjustmentMath.MAX_STARS) {
      setExactCountError(`Enter a whole number between 0 and ${StarAdjustmentMath.MAX_STARS}.`);
      return;
    }
    setExactCountError(null);
    setStarStatus(null);
    setConfirmResetTree(false);
    setPreviewIsReset(false);
    setPreviewOnTime(parsed);
  };

  const handleConfirmResetTree = async () => {
    if (!activeChild || savingStars) return;
    setSavingStars(true);
    setStarError(null);
    setStarStatus(null);
    try {
      await store.adjustChildStars(activeChild.id, 0, 0, StarAdjustmentReason.TREE_RESET);
      setConfirmResetTree(false);
      setStarStatus(`Reset ${activeChild.name}'s Growing Tree to 0 ★.`);
    } catch (err) {
      setStarError(err instanceof Error ? err.message : "Could not reset tree.");
    } finally {
      setSavingStars(false);
    }
  };

  // Handlers: Child Profiles CRUD
  const handleAddChild = async () => {
    const trimmed = newChildName.trim();
    if (!trimmed) {
      setChildError("Enter a name for the child profile.");
      return;
    }
    setChildError(null);
    setChildFeedback(null);
    try {
      const created = await store.createChild({
        name: trimmed,
        avatarIconKey: newChildAvatar,
        colorKey: newChildColor
      });
      await store.updateParentSettings({ selectedChildId: created.id });
      setNewChildName("");
      setNewChildAvatar("star");
      setNewChildColor("mint");
      setShowAddChildForm(false);
      setChildFeedback(`Added profile for ${created.name}.`);
    } catch (err) {
      setChildError(err instanceof Error ? err.message : "Could not add child profile.");
    }
  };

  const startEditChild = (child: ChildProfile) => {
    setShowAddChildForm(false);
    setEditingProfileId(child.id);
    setEditProfileName(child.name);
    setEditProfileAvatar(child.avatarIconKey);
    setEditProfileColor(child.colorKey);
    setChildError(null);
    setChildFeedback(null);
    setPendingDeleteChildId(null);
  };

  const handleSaveEditChild = async () => {
    const target = children.find((c) => c.id === editingProfileId);
    if (!target) return;
    const trimmed = editProfileName.trim();
    if (!trimmed) {
      setChildError("Child name cannot be empty.");
      return;
    }
    setChildError(null);
    setChildFeedback(null);
    try {
      await store.updateChild({
        ...target,
        name: trimmed,
        avatarIconKey: editProfileAvatar,
        colorKey: editProfileColor
      });
      setEditingProfileId(null);
      setChildFeedback(`Updated profile for ${trimmed}.`);
    } catch (err) {
      setChildError(err instanceof Error ? err.message : "Could not update child profile.");
    }
  };

  const handleMoveChild = async (index: number, delta: -1 | 1) => {
    const targetIdx = index + delta;
    if (targetIdx < 0 || targetIdx >= children.length) return;
    const nextIds = children.map((child) => child.id);
    const moved = nextIds[index];
    const displaced = nextIds[targetIdx];
    if (!moved || !displaced) return;
    nextIds[index] = displaced;
    nextIds[targetIdx] = moved;
    setChildError(null);
    try {
      await store.reorderChildren(nextIds);
    } catch (err) {
      setChildError(err instanceof Error ? err.message : "Could not reorder children.");
    }
  };

  const handleConfirmDeleteChild = async (childId: string) => {
    setChildError(null);
    setChildFeedback(null);
    try {
      const target = children.find((c) => c.id === childId);
      await store.deleteChild(childId);
      setPendingDeleteChildId(null);
      setChildFeedback(`Removed profile for ${target?.name ?? "child"}.`);
    } catch (err) {
      setChildError(err instanceof Error ? err.message : "Could not delete child profile.");
    }
  };

  // Handlers: Cloud Sync, Diagnostics & Household
  const handleRunDiagnostics = async () => {
    setRunningDiagnostics(true);
    setAuthError(null);
    try {
      const report = await store.runSyncDiagnostics();
      setDiagnosticsReport(report);
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : "Diagnostics failed.");
    } finally {
      setRunningDiagnostics(false);
    }
  };

  const handleSignIn = async () => {
    setAuthError(null);
    setAuthStatus(null);
    try {
      await store.signInWithPassword(authEmail, authPassword);
      setAuthPassword("");
      setAuthStatus("Signed in to Family Cloud Sync.");
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : "Sign-in failed.");
    }
  };

  const handleSignUp = async () => {
    setAuthError(null);
    setAuthStatus(null);
    try {
      await store.signUpWithPassword(authEmail, authPassword, authDisplayName || undefined);
      setAuthPassword("");
      setAuthStatus("Account created! Check your email if confirmation is required.");
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : "Could not create account.");
    }
  };

  const handleMagicLink = async () => {
    setAuthError(null);
    setAuthStatus(null);
    try {
      await store.signInWithMagicLink(authEmail);
      setAuthStatus("Magic link sent — check your inbox.");
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : "Could not send magic link.");
    }
  };

  const handleOAuthSignIn = async (provider: SocialAuthProvider) => {
    if (pendingOAuthProvider) return;
    setPendingOAuthProvider(provider);
    setAuthError(null);
    setAuthStatus(null);
    try {
      await store.signInWithOAuth(provider);
    } catch (err) {
      setAuthError(
        err instanceof Error
          ? err.message
          : `Could not start ${SOCIAL_AUTH_PROVIDER_LABELS[provider]} sign-in.`
      );
    } finally {
      setPendingOAuthProvider(null);
    }
  };

  const handleRegenerateCode = async () => {
    setAuthError(null);
    setAuthStatus(null);
    try {
      const nextCode = await store.regenerateJoinCode();
      setAuthStatus(`Updated join code to ${nextCode}.`);
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : "Could not regenerate join code.");
    }
  };

  const handleJoinHousehold = async (leaveUnsent = false) => {
    setAuthError(null);
    setAuthStatus(null);
    setUnsentOnSwitch(null);
    try {
      const joined = await store.joinHouseholdByCode(joinCodeInput, undefined, { leaveUnsent });
      setJoinCodeInput("");
      setAuthStatus(`Joined household ${joined.name}.`);
    } catch (err) {
      if (err instanceof UnsentChangesError) {
        setUnsentOnSwitch({ count: err.count, to: "join" });
        return;
      }
      setAuthError(err instanceof Error ? err.message : "Could not join household.");
    }
  };

  const handleCreateHousehold = async (leaveUnsent = false) => {
    setAuthError(null);
    setAuthStatus(null);
    setUnsentOnSwitch(null);
    try {
      const created = await store.createHousehold(newHouseholdName || "Our Family", {
        leaveUnsent
      });
      setNewHouseholdName("");
      setAuthStatus(`Created household ${created.name}.`);
    } catch (err) {
      if (err instanceof UnsentChangesError) {
        setUnsentOnSwitch({ count: err.count, to: "create" });
        return;
      }
      setAuthError(err instanceof Error ? err.message : "Could not create household.");
    }
  };

  const handleLeaveHousehold = async (discardUnsent = false) => {
    setAuthError(null);
    setAuthStatus(null);
    setUnsentOnLeave(0);
    try {
      await store.leaveHousehold({ discardUnsent });
      setAuthStatus("Left household. Your device data remains saved locally.");
    } catch (err) {
      if (err instanceof UnsentChangesError) {
        setUnsentOnLeave(err.count);
        return;
      }
      setAuthError(err instanceof Error ? err.message : "Could not leave household.");
    }
  };

  const handleConfirmDeleteAccount = async () => {
    setAuthError(null);
    setAuthStatus(null);
    try {
      await store.deleteAccountAndCloudData();
      setConfirmDeleteAccount(false);
      setAuthStatus("Account and cloud data deleted. Device reset to defaults.");
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : "Could not delete account.");
    }
  };

  // Handlers: Backup & Restore
  const handleBackupFileSelected = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;

    setBackupStatus(null);
    setBackupError(null);
    try {
      const text = await readFileAsText(file);
      const summary = await store.importBackupJson(text);
      const remapNote =
        summary.remappedIdsCount > 0
          ? ` (${pluralize(summary.remappedIdsCount, "legacy ID", "legacy IDs")} remapped)`
          : "";
      setBackupStatus(
        `Imported ${pluralize(summary.childrenImported, "child", "children")}, ${pluralize(
          summary.routinesImported,
          "routine",
          "routines"
        )}, and ${pluralize(summary.iconsImported, "icon", "icons")}${remapNote}.`
      );
    } catch (err) {
      setBackupError(
        err instanceof Error ? err.message : "Could not import backup file."
      );
    }
  };

  const handleExportBackup = () => {
    setBackupStatus(null);
    setBackupError(null);
    try {
      const json = store.exportBackupJson();
      triggerJsonDownload(`rootines-backup-v3-${formatIsoDate()}.json`, json);
      setBackupStatus("Exported Android v3 backup file.");
    } catch (err) {
      setBackupError(err instanceof Error ? err.message : "Could not export backup.");
    }
  };

  const handleIconsFileSelected = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;

    setBackupStatus(null);
    setBackupError(null);
    try {
      const text = await readFileAsText(file);
      const addedCount = await store.importCustomIconsJson(text);
      setBackupStatus(
        `Imported ${pluralize(addedCount, "custom icon", "custom icons")}.`
      );
    } catch (err) {
      setBackupError(
        err instanceof Error ? err.message : "Could not import custom icons file."
      );
    }
  };

  const handleExportIcons = () => {
    setBackupStatus(null);
    setBackupError(null);
    try {
      const json = store.exportCustomIconsJson();
      triggerJsonDownload(`rootines-icons-v3-${formatIsoDate()}.json`, json);
      setBackupStatus("Exported custom icons pack.");
    } catch (err) {
      setBackupError(err instanceof Error ? err.message : "Could not export custom icons.");
    }
  };

  const syncBadge = syncBadgeMeta(syncStatus.state);

  return (
    <div className="parents-screen">
      <header className="parents-header">
        <div className="parents-header-row">
          <button
            type="button"
            className="secondary-button"
            onClick={onBack}
            aria-label="Back to Home"
          >
            <span aria-hidden="true">←</span>
            <span>Back</span>
          </button>
          <h1 className="parents-title">Parents Corner</h1>
        </div>
        <p className="parents-subtitle">
          Adjust stars, manage child profiles, customize themes and chimes, sync across devices,
          and import or export v3 backups.
        </p>
      </header>

      {/* Child Switcher (hidden when only 1 child exists, matching Android POC) */}
      {children.length > 1 ? (
        <section className="story-card" aria-labelledby={`${baseId}-switcher-heading`}>
          <h2 id={`${baseId}-switcher-heading`} className="card-heading">
            Active Child
          </h2>
          <div className="choice-grid" role="group" aria-label="Choose child profile to edit">
            {children.map((child) => {
              const isSelected = activeChild?.id === child.id;
              return (
                <button
                  key={child.id}
                  type="button"
                  className="choice-pill"
                  data-pencil-color={child.colorKey || "mint"}
                  aria-pressed={isSelected}
                  onClick={() => handleSelectChild(child.id)}
                >
                  {isSelected ? <span aria-hidden="true">✓</span> : null}
                  <span>{child.name}</span>
                  <span aria-hidden="true">·</span>
                  <span>{child.onTimeCompletions} ★</span>
                </button>
              );
            })}
          </div>
        </section>
      ) : null}

      {/* Manual Star Adjustments */}
      {activeChild ? (
        <section className="story-card" aria-labelledby={`${baseId}-stars-heading`}>
          <h2 id={`${baseId}-stars-heading`} className="card-heading">
            Manual Star Adjustments
          </h2>

          <div className="parents-tree-summary">
            <GrowingTreeIllustration
              onTimeCompletions={previewCounts.onTimeCompletions}
              totalCompletions={previewCounts.totalCompletions}
              isChristmas={isChristmas}
              size="thumb"
            />
            <div className="parents-tree-meta">
              <p className="parents-tree-stage">
                {activeChild.name}&apos;s Tree · {previewTree.stage.title}
              </p>
              <p className="parents-tree-counts">
                {previewCounts.onTimeCompletions} ★ earned · {previewCounts.totalCompletions} runs
                {previewTree.remainingToNextStage > 0
                  ? ` · ${previewTree.remainingToNextStage} more ★ to next stage`
                  : " · Top stage!"}
              </p>
              <div
                className="tree-progress-track"
                role="progressbar"
                aria-label={`Progress to next tree stage for ${activeChild.name}`}
                aria-valuemin={0}
                aria-valuemax={100}
                aria-valuenow={progressPercent}
              >
                <div
                  className="tree-progress-fill"
                  style={{
                    width: `${Math.max(progressPercent, previewTree.totalOnTimeCompletions > 0 ? 8 : 4)}%`
                  }}
                />
              </div>
            </div>
          </div>

          <div className="parents-stepper-row" role="group" aria-label="Adjust earned stars">
            <button
              type="button"
              className="secondary-button parents-stepper-btn"
              aria-label="Subtract 1 star"
              disabled={previewCounts.onTimeCompletions <= 0 && !previewIsReset}
              onClick={() => handleStepStar(-1)}
            >
              − 1 ★
            </button>

            <div className="parents-stepper-readout" aria-live="polite">
              <span className="parents-stepper-value">
                {previewCounts.onTimeCompletions} ★
              </span>
              {hasPendingStarChange ? (
                <span className="badge-pill">
                  {previewIsReset
                    ? "Reset to 0 ★"
                    : `${formatDeltaLabel(previewDelta)}${
                        leveledUp ? ` · Level up: ${previewTree.stage.title}!` : ""
                      }`}
                </span>
              ) : (
                <span className="form-hint">Saved</span>
              )}
            </div>

            <button
              type="button"
              className="primary-button parents-stepper-btn"
              aria-label="Add 1 star"
              disabled={previewOnTime >= StarAdjustmentMath.MAX_STARS}
              onClick={() => handleStepStar(1)}
            >
              + 1 ★
            </button>
          </div>

          <div className="parents-reason-group">
            <span className="form-label">Adjustment reason</span>
            <div className="choice-grid" role="group" aria-label="Star adjustment reason">
              {StarAdjustmentReason.QUICK_PICK_REASONS.map((reasonKey) => {
                const isActive = selectedReason === reasonKey;
                return (
                  <button
                    key={reasonKey}
                    type="button"
                    className="choice-pill"
                    aria-pressed={isActive}
                    onClick={() => setSelectedReason(reasonKey)}
                  >
                    {isActive ? <span aria-hidden="true">✓</span> : null}
                    <span>{StarAdjustmentReason.label(reasonKey)}</span>
                  </button>
                );
              })}
            </div>
          </div>

          {starStatus ? (
            <div className="inline-alert inline-alert--success" role="status" aria-live="polite">
              <span aria-hidden="true">✓</span>
              <span>{starStatus}</span>
            </div>
          ) : null}
          {starError ? (
            <div className="inline-alert inline-alert--error" role="alert">
              <span aria-hidden="true">!</span>
              <span>{starError}</span>
            </div>
          ) : null}

          <div className="parents-action-row">
            <button
              type="button"
              className="primary-button"
              disabled={!hasPendingStarChange || savingStars}
              onClick={() => void handleSaveStars()}
            >
              Save
            </button>
          </div>

          <button
            type="button"
            className="secondary-button parents-disclosure-toggle"
            aria-expanded={showMoreStarOptions}
            aria-controls={moreOptionsId}
            onClick={() => setShowMoreStarOptions((prev) => !prev)}
          >
            <span>More options: set exact count or reset tree</span>
            <span aria-hidden="true">{showMoreStarOptions ? "▲" : "▼"}</span>
          </button>

          {showMoreStarOptions ? (
            <div id={moreOptionsId} className="parents-disclosure-panel">
              <div className="parents-inline-form">
                <div className="form-field">
                  <label className="form-label" htmlFor={`${baseId}-exact-count`}>
                    Exact star count
                  </label>
                  <input
                    id={`${baseId}-exact-count`}
                    type="number"
                    className="text-input"
                    min={0}
                    max={StarAdjustmentMath.MAX_STARS}
                    value={exactCountInput}
                    onChange={(e) => setExactCountInput(e.target.value)}
                  />
                </div>
                <button
                  type="button"
                  className="secondary-button"
                  onClick={handleApplyExactCount}
                >
                  Apply
                </button>
              </div>
              {exactCountError ? (
                <div className="inline-alert inline-alert--error" role="alert">
                  <span aria-hidden="true">!</span>
                  <span>{exactCountError}</span>
                </div>
              ) : null}

              {confirmResetTree ? (
                <div
                  className="parents-confirm-box"
                  role="alertdialog"
                  aria-labelledby={`${baseId}-confirm-reset-tree`}
                >
                  <p id={`${baseId}-confirm-reset-tree`} className="parents-confirm-copy">
                    Reset {activeChild.name}&apos;s Growing Tree to 0 ★ and 0 runs? This logs a
                    fresh start entry.
                  </p>
                  <div className="parents-action-row">
                    <button
                      type="button"
                      className="secondary-button"
                      onClick={() => setConfirmResetTree(false)}
                    >
                      Cancel
                    </button>
                    <button
                      type="button"
                      className="danger-button"
                      disabled={savingStars}
                      onClick={() => void handleConfirmResetTree()}
                    >
                      Confirm Reset
                    </button>
                  </div>
                </div>
              ) : (
                <div className="parents-action-row">
                  <button
                    type="button"
                    className="danger-button"
                    disabled={savedOnTime === 0 && savedTotal === 0}
                    onClick={() => setConfirmResetTree(true)}
                  >
                    Reset Tree to 0 ★ (without saving to Grove)
                  </button>
                  {savedOnTime === 0 && savedTotal === 0 ? (
                    <span className="form-hint">Tree is already at 0 ★.</span>
                  ) : null}
                </div>
              )}
            </div>
          ) : null}
        </section>
      ) : null}

      {/* Tree Incentive & Grove Goal (AC-TG2, AC-TG4) */}
      {activeChild ? (
        <section className="story-card" aria-labelledby={`${baseId}-incentive-heading`}>
          <h2 id={`${baseId}-incentive-heading`} className="card-heading">
            <span aria-hidden="true">🎁 </span>
            <span>Tree Incentive &amp; Grove Goal</span>
          </h2>
          <p className="card-copy">
            Set a real-world reward for {activeChild.name} to work toward. When they reach the star
            goal, they can claim it, save this tree in their Grove, and plant a fresh sprout!
          </p>

          <div className="form-field">
            <label className="form-label" htmlFor={`${baseId}-incentive-title`}>
              Incentive / Reward
            </label>
            <input
              id={`${baseId}-incentive-title`}
              type="text"
              className="text-input"
              maxLength={TreeGroveCodec.MAX_INCENTIVE_TITLE_LENGTH}
              placeholder="e.g., Ice cream trip, New storybook"
              value={incentiveTitleInput}
              onChange={(e) => {
                setIncentiveTitleInput(e.target.value);
                setIncentiveError(null);
              }}
            />
          </div>

          <div className="parents-reason-group">
            <span className="form-label">Stars needed to plant a new tree</span>
            <div className="choice-grid" role="group" aria-label="Star goal presets">
              {TREE_INCENTIVE_PRESETS.map((preset) => {
                const isSelected = incentiveTargetInput.trim() === String(preset);
                return (
                  <button
                    key={preset}
                    type="button"
                    className="choice-pill"
                    aria-pressed={isSelected}
                    onClick={() => {
                      setIncentiveTargetInput(String(preset));
                      setIncentiveError(null);
                    }}
                  >
                    {isSelected ? <span aria-hidden="true">✓</span> : null}
                    <span>{preset}</span>
                    <span aria-hidden="true">★</span>
                    <span className="visually-hidden"> stars</span>
                  </button>
                );
              })}
            </div>
            <div className="parents-incentive-custom-row">
              <label className="form-label" htmlFor={`${baseId}-incentive-target`}>
                Custom star goal
              </label>
              <input
                id={`${baseId}-incentive-target`}
                type="number"
                inputMode="numeric"
                className="text-input parents-incentive-custom-input"
                min={TreeGroveCodec.MIN_TARGET_STARS}
                max={TreeGroveCodec.MAX_TARGET_STARS}
                value={incentiveTargetInput}
                onChange={(e) => {
                  setIncentiveTargetInput(e.target.value);
                  setIncentiveError(null);
                }}
              />
            </div>
          </div>

          {incentiveStatus ? (
            <div className="inline-alert inline-alert--success" role="status" aria-live="polite">
              <span aria-hidden="true">✓</span>
              <span>{incentiveStatus}</span>
            </div>
          ) : null}
          {incentiveError ? (
            <div className="inline-alert inline-alert--error" role="alert">
              <span aria-hidden="true">!</span>
              <span>{incentiveError}</span>
            </div>
          ) : null}

          <div className="parents-action-row">
            <button
              type="button"
              className="primary-button"
              disabled={savingIncentive}
              onClick={() => void handleSaveIncentive()}
            >
              Save Incentive
            </button>
            {savedIncentiveTitle.length > 0 ? (
              <button
                type="button"
                className="secondary-button"
                disabled={savingIncentive}
                onClick={() => void handleClearIncentive()}
              >
                Clear Goal
              </button>
            ) : null}
          </div>

          <div className="parents-grove-divider">
            <div className="parents-grove-summary-row">
              <span className="form-label">
                <span aria-hidden="true">🌳 </span>
                <span>{activeChild.name}&apos;s Grove</span>
              </span>
              <span className="badge-pill">
                {pluralize(savedGroveCount, "tree grown", "trees grown")}
              </span>
            </div>
            <button
              type="button"
              className="secondary-button"
              disabled={savedOnTime === 0 || plantingTree}
              onClick={() => setPlantModalOpen(true)}
            >
              <span aria-hidden="true">🌱</span>
              <span>Award &amp; Plant New Tree Now</span>
            </button>
            {savedOnTime === 0 ? (
              <span className="form-hint">Earn at least 1 ★ before planting a new tree.</span>
            ) : null}
          </div>

          <PlantNewTreeModal
            isOpen={plantModalOpen}
            child={activeChild}
            busy={plantingTree}
            onClose={() => setPlantModalOpen(false)}
            onConfirm={handleConfirmPlantNewTree}
          />
        </section>
      ) : null}

      {/* Recent Adjustments */}
      {activeChild ? (
        <section className="story-card" aria-labelledby={`${baseId}-history-heading`}>
          <h2 id={`${baseId}-history-heading`} className="card-heading">
            Recent Adjustments
          </h2>
          {decodedHistory.length === 0 ? (
            <div className="empty-state">
              <span>No manual star adjustments yet for {activeChild.name}.</span>
            </div>
          ) : (
            <>
              <ul className="parents-history-list">
                {visibleHistory.map((entry, idx) => (
                  <li
                    key={`${entry.timestampEpochMillis}-${entry.resultingStars}-${idx}`}
                    className="parents-history-item"
                  >
                    <div className="parents-history-top">
                      <span
                        className={`badge-pill ${
                          entry.deltaStars < 0
                            ? "badge-pill--alert"
                            : entry.deltaStars === 0
                              ? "badge-pill--muted"
                              : ""
                        }`.trim()}
                      >
                        {formatDeltaLabel(entry.deltaStars)}
                      </span>
                      <strong>{entry.resultingStars} ★ total</strong>
                      <span>{StarAdjustmentReason.label(entry.reasonKey)}</span>
                    </div>
                    <span className="parents-history-meta">
                      By {entry.actorName} · {formatAdjustmentTimestamp(entry.timestampEpochMillis)}
                    </span>
                  </li>
                ))}
              </ul>
              {hasMoreHistory ? (
                <div className="parents-action-row">
                  <button
                    type="button"
                    className="secondary-button"
                    aria-expanded={showAllHistory}
                    onClick={() => setShowAllHistory((prev) => !prev)}
                  >
                    {showAllHistory ? "Show fewer" : `Show all (${decodedHistory.length})`}
                  </button>
                </div>
              ) : null}
            </>
          )}
        </section>
      ) : null}

      {/* Child Profiles */}
      <section className="story-card" aria-labelledby={`${baseId}-children-heading`}>
        <div className="parents-header-row">
          <h2 id={`${baseId}-children-heading`} className="card-heading">
            Child Profiles
          </h2>
          <button
            type="button"
            className="secondary-button"
            onClick={() => {
              setShowAddChildForm((prev) => !prev);
              setEditingProfileId(null);
              setChildError(null);
            }}
          >
            {showAddChildForm ? "Close Form" : "+ Add Child"}
          </button>
        </div>

        {children.length <= 1 ? (
          <p className="form-hint">Keep at least one child profile.</p>
        ) : null}

        {childFeedback ? (
          <div className="inline-alert inline-alert--success" role="status" aria-live="polite">
            <span aria-hidden="true">✓</span>
            <span>{childFeedback}</span>
          </div>
        ) : null}
        {childError ? (
          <div className="inline-alert inline-alert--error" role="alert">
            <span aria-hidden="true">!</span>
            <span>{childError}</span>
          </div>
        ) : null}

        {showAddChildForm ? (
          <div className="parents-child-editor">
            <div className="form-field">
              <label className="form-label" htmlFor={`${baseId}-new-child-name`}>
                Child name
              </label>
              <input
                id={`${baseId}-new-child-name`}
                type="text"
                className="text-input"
                maxLength={30}
                value={newChildName}
                onChange={(e) => setNewChildName(e.target.value)}
                placeholder="e.g., Maya"
              />
            </div>

            <div className="parents-reason-group">
              <span className="form-label">Avatar icon</span>
              <button
                type="button"
                className="secondary-button"
                onClick={() => setAvatarPickerTarget("new")}
              >
                <IconPreview
                  iconKey={newChildAvatar}
                  customIcons={customIcons}
                  size={24}
                  colorKey={newChildColor}
                  decorative
                />
                <span>Choose Avatar Icon</span>
              </button>
            </div>

            <div className="parents-reason-group">
              <span className="form-label">Profile color</span>
              <div className="choice-grid" role="group" aria-label="New child color">
                {CHILD_COLOR_OPTIONS.map((opt) => {
                  const selected = newChildColor === opt.key;
                  return (
                    <button
                      key={opt.key}
                      type="button"
                      className="choice-pill"
                      aria-pressed={selected}
                      onClick={() => setNewChildColor(opt.key)}
                    >
                      {selected ? <span aria-hidden="true">✓</span> : null}
                      <span>{opt.label}</span>
                    </button>
                  );
                })}
              </div>
            </div>

            <div className="parents-action-row">
              <button
                type="button"
                className="primary-button"
                onClick={() => void handleAddChild()}
              >
                Add Profile
              </button>
              <button
                type="button"
                className="secondary-button"
                onClick={() => setShowAddChildForm(false)}
              >
                Cancel
              </button>
            </div>
          </div>
        ) : null}

        <ul className="parents-child-list">
          {children.map((child, index) => {
            const isEditing = editingProfileId === child.id;
            const isConfirmingDelete = pendingDeleteChildId === child.id;
            const isOnlyChild = children.length <= 1;

            return (
              <li
                key={child.id}
                className={`parents-child-card ${
                  activeChild?.id === child.id ? "parents-child-card--active" : ""
                }`.trim()}
              >
                <div className="parents-child-row">
                  <IconPreview
                    iconKey={child.avatarIconKey}
                    customIcons={customIcons}
                    size={40}
                    colorKey={child.colorKey || "mint"}
                    decorative
                  />
                  <div className="parents-child-info">
                    <span className="parents-child-name">{child.name}</span>
                    <span className="parents-child-stats">
                      {child.onTimeCompletions} ★ · {child.totalCompletions} runs
                    </span>
                  </div>
                  <div className="parents-action-row">
                    {children.length > 1 ? (
                      <>
                        <button
                          type="button"
                          className="icon-button"
                          aria-label={`Move ${child.name} up`}
                          disabled={index === 0}
                          onClick={() => void handleMoveChild(index, -1)}
                        >
                          <span aria-hidden="true">↑</span>
                        </button>
                        <button
                          type="button"
                          className="icon-button"
                          aria-label={`Move ${child.name} down`}
                          disabled={index === children.length - 1}
                          onClick={() => void handleMoveChild(index, 1)}
                        >
                          <span aria-hidden="true">↓</span>
                        </button>
                      </>
                    ) : null}
                    <button
                      type="button"
                      className="secondary-button"
                      aria-label={`Edit ${child.name}`}
                      onClick={() => startEditChild(child)}
                    >
                      Edit
                    </button>
                    <button
                      type="button"
                      className="danger-button"
                      aria-label={`Delete ${child.name}`}
                      disabled={isOnlyChild}
                      onClick={() => setPendingDeleteChildId(child.id)}
                    >
                      Delete
                    </button>
                  </div>
                </div>

                {isEditing ? (
                  <div className="parents-child-editor">
                    <div className="form-field">
                      <label className="form-label" htmlFor={`${baseId}-edit-name-${child.id}`}>
                        Edit child name
                      </label>
                      <input
                        id={`${baseId}-edit-name-${child.id}`}
                        type="text"
                        className="text-input"
                        maxLength={30}
                        value={editProfileName}
                        onChange={(e) => setEditProfileName(e.target.value)}
                      />
                    </div>

                    <div className="parents-reason-group">
                      <span className="form-label">Avatar icon</span>
                      <button
                        type="button"
                        className="secondary-button"
                        onClick={() => setAvatarPickerTarget("edit")}
                      >
                        <IconPreview
                          iconKey={editProfileAvatar}
                          customIcons={customIcons}
                          size={24}
                          colorKey={editProfileColor}
                          decorative
                        />
                        <span>Choose Avatar Icon</span>
                      </button>
                    </div>

                    <div className="parents-reason-group">
                      <span className="form-label">Profile color</span>
                      <div className="choice-grid" role="group" aria-label={`Color for ${child.name}`}>
                        {CHILD_COLOR_OPTIONS.map((opt) => {
                          const selected = editProfileColor === opt.key;
                          return (
                            <button
                              key={opt.key}
                              type="button"
                              className="choice-pill"
                              aria-pressed={selected}
                              onClick={() => setEditProfileColor(opt.key)}
                            >
                              {selected ? <span aria-hidden="true">✓</span> : null}
                              <span>{opt.label}</span>
                            </button>
                          );
                        })}
                      </div>
                    </div>

                    <div className="parents-action-row">
                      <button
                        type="button"
                        className="primary-button"
                        onClick={() => void handleSaveEditChild()}
                      >
                        Save Child
                      </button>
                      <button
                        type="button"
                        className="secondary-button"
                        onClick={() => setEditingProfileId(null)}
                      >
                        Cancel
                      </button>
                    </div>
                  </div>
                ) : null}

                {isConfirmingDelete ? (
                  <div
                    className="parents-confirm-box"
                    role="alertdialog"
                    aria-labelledby={`${baseId}-confirm-delete-child-${child.id}`}
                  >
                    <p
                      id={`${baseId}-confirm-delete-child-${child.id}`}
                      className="parents-confirm-copy"
                    >
                      Delete {child.name}&apos;s profile? This records a sync tombstone so it
                      won&apos;t reappear from other devices.
                    </p>
                    <div className="parents-action-row">
                      <button
                        type="button"
                        className="secondary-button"
                        onClick={() => setPendingDeleteChildId(null)}
                      >
                        Cancel
                      </button>
                      <button
                        type="button"
                        className="danger-button"
                        onClick={() => void handleConfirmDeleteChild(child.id)}
                      >
                        Confirm Delete
                      </button>
                    </div>
                  </div>
                ) : null}
              </li>
            );
          })}
        </ul>
      </section>

      {/* Parent Controls, Themes & Audio */}
      <section className="story-card" aria-labelledby={`${baseId}-settings-heading`}>
        <h2 id={`${baseId}-settings-heading`} className="card-heading">
          Parent Controls, Themes &amp; Audio
        </h2>

        <div className="switch-stack">
          <AccessibleSwitchRow
            title="Require Parent Gate"
            description="Show a quick math check before opening Parents Corner on this device."
            checked={parentSettings.requireParentGate}
            onToggle={() => {
              void store.updateParentSettings({
                requireParentGate: !parentSettings.requireParentGate
              });
            }}
          />

          <AccessibleSwitchRow
            title="Sound Chimes"
            description="Play gentle marimba chimes during routine steps and celebrations."
            checked={parentSettings.chimesEnabled}
            onToggle={() => {
              void store.updateParentSettings({
                chimesEnabled: !parentSettings.chimesEnabled
              });
            }}
          />

          <AccessibleSwitchRow
            title="Show Move Up / Down Buttons"
            description="Show single-tap up and down buttons alongside drag handles for accessibility."
            checked={parentSettings.showReorderButtons}
            onToggle={() => {
              void store.updateParentSettings({
                showReorderButtons: !parentSettings.showReorderButtons
              });
            }}
          />
        </div>

        <div className="parents-action-row">
          <button
            type="button"
            className="secondary-button"
            onClick={() => {
              void playCue("celebration", { isChristmas, enabled: true });
            }}
          >
            Test Chime
          </button>
        </div>

        <div className="parents-settings-group">
          <h3 className="parents-subheading">Color Theme</h3>
          <div className="choice-grid" role="group" aria-label="Color theme choices">
            {ALL_THEME_KEYS.map((key) => {
              const tokens = THEME_TOKENS[key];
              const isSelected = themeKey === key;
              return (
                <button
                  key={key}
                  type="button"
                  className="choice-pill"
                  aria-pressed={isSelected}
                  onClick={() => onSelectTheme(key)}
                >
                  {isSelected ? <span aria-hidden="true">✓</span> : null}
                  <span>{tokens.label}</span>
                  {isSelected ? <span className="active-tag">Active</span> : null}
                </button>
              );
            })}
          </div>
        </div>

        <div className="parents-settings-group">
          <h3 className="parents-subheading">Default Reminder Lead Time</h3>
          <div className="choice-grid" role="group" aria-label="Default reminder lead time">
            {REMINDER_LEAD_OPTIONS.map((opt) => {
              const isSelected = parentSettings.defaultReminderLeadMinutes === opt.minutes;
              return (
                <button
                  key={opt.minutes}
                  type="button"
                  className="choice-pill"
                  aria-pressed={isSelected}
                  aria-label={opt.ariaLabel}
                  onClick={() => {
                    void store.updateParentSettings({
                      defaultReminderLeadMinutes: opt.minutes
                    });
                  }}
                >
                  {isSelected ? <span aria-hidden="true">✓</span> : null}
                  <span>{opt.label}</span>
                </button>
              );
            })}
          </div>
        </div>
      </section>

      {/* Family Cloud Sync & Household */}
      <section className="story-card" aria-labelledby={`${baseId}-sync-heading`}>
        <h2 id={`${baseId}-sync-heading`} className="card-heading">
          Family Cloud Sync &amp; Household
        </h2>

        <div className="parents-sync-status-row" aria-live="polite">
          <span className={`badge-pill ${syncBadge.variantClass}`.trim()}>
            <span aria-hidden="true">{syncBadge.symbol}</span>
            <span>{syncBadge.label}</span>
          </span>
          <span className="parents-sync-meta">
            {syncStatus.pendingWriteCount} pending · {syncStatus.protectedLocalItemCount} protected
          </span>
        </div>

        {syncStatus.lastError ? (
          <div className="inline-alert inline-alert--error" role="alert">
            <span aria-hidden="true">!</span>
            <span>{syncStatus.lastError}</span>
          </div>
        ) : null}

        <div className="parents-action-row">
          <button
            type="button"
            className="secondary-button"
            onClick={() => void store.syncNow()}
          >
            Sync Now
          </button>
          <button
            type="button"
            className="secondary-button"
            disabled={runningDiagnostics}
            onClick={() => void handleRunDiagnostics()}
          >
            {runningDiagnostics ? "Checking…" : "Run Sync Diagnostics"}
          </button>
        </div>

        {diagnosticsReport ? (
          <div className="parents-cloud-panel" aria-live="polite">
            <div className="parents-sync-status-row">
              <strong>Diagnostics:</strong>
              {(() => {
                const meta = probeStatusMeta(diagnosticsReport.overallStatus);
                return (
                  <span className={`badge-pill ${meta.variantClass}`.trim()}>
                    <span aria-hidden="true">{meta.symbol}</span>
                    <span>{meta.label}</span>
                  </span>
                );
              })()}
            </div>
            <ul className="parents-diagnostics-list">
              {diagnosticsReport.steps.map((step) => {
                const meta = probeStatusMeta(step.status);
                return (
                  <li key={step.id} className="parents-diagnostics-item">
                    <div className="parents-sync-status-row">
                      <span className={`badge-pill ${meta.variantClass}`.trim()}>
                        <span aria-hidden="true">{meta.symbol}</span>
                        <span>{meta.label}</span>
                      </span>
                      <strong>{step.title}</strong>
                    </div>
                    <span className="parents-sync-meta">{step.summary}</span>
                  </li>
                );
              })}
            </ul>
          </div>
        ) : null}

        {authStatus ? (
          <div className="inline-alert inline-alert--success" role="status" aria-live="polite">
            <span aria-hidden="true">✓</span>
            <span>{authStatus}</span>
          </div>
        ) : null}
        {authError ? (
          <div className="inline-alert inline-alert--error" role="alert">
            <span aria-hidden="true">!</span>
            <span>{authError}</span>
          </div>
        ) : null}

        {!isSupabaseConfigured ? (
          <div className="parents-cloud-panel">
            <p className="card-copy">
              <strong>Local-First Offline Mode:</strong> All routines, stars, child profiles, and
              drawings are stored durably on this device in IndexedDB. Family Cloud Sync activates
              automatically once Supabase environment variables are configured.
            </p>
          </div>
        ) : !authUser ? (
          <div className="parents-cloud-panel">
            <h3 className="parents-subheading">Sign in to sync your household</h3>
            {store.oauthProviders.length > 0 ? (
              <>
                <div
                  className="parents-oauth-stack"
                  role="group"
                  aria-label="Social sign-in options"
                >
                  {store.oauthProviders.map((provider) => {
                    const label = SOCIAL_AUTH_PROVIDER_LABELS[provider];
                    const isOpening = pendingOAuthProvider === provider;
                    return (
                      <button
                        key={provider}
                        type="button"
                        className="parents-oauth-button"
                        disabled={pendingOAuthProvider !== null}
                        onClick={() => void handleOAuthSignIn(provider)}
                      >
                        <SocialProviderMark provider={provider} />
                        <span>{isOpening ? `Opening ${label}…` : `Continue with ${label}`}</span>
                      </button>
                    );
                  })}
                </div>
                <div className="parents-auth-divider" aria-hidden="true">
                  <span>or use email</span>
                </div>
              </>
            ) : null}
            <div className="form-field">
              <label className="form-label" htmlFor={`${baseId}-auth-email`}>
                Email
              </label>
              <input
                id={`${baseId}-auth-email`}
                type="email"
                className="text-input"
                autoComplete="email"
                value={authEmail}
                onChange={(e) => setAuthEmail(e.target.value)}
                placeholder="parent@example.com"
              />
            </div>
            <div className="form-field">
              <label className="form-label" htmlFor={`${baseId}-auth-password`}>
                Password
              </label>
              <input
                id={`${baseId}-auth-password`}
                type="password"
                className="text-input"
                autoComplete="current-password"
                value={authPassword}
                onChange={(e) => setAuthPassword(e.target.value)}
              />
            </div>
            <div className="form-field">
              <label className="form-label" htmlFor={`${baseId}-auth-name`}>
                Display name (optional, for sign-up)
              </label>
              <input
                id={`${baseId}-auth-name`}
                type="text"
                className="text-input"
                maxLength={40}
                value={authDisplayName}
                onChange={(e) => setAuthDisplayName(e.target.value)}
                placeholder="e.g., Alex"
              />
            </div>
            <div className="parents-action-row">
              <button
                type="button"
                className="primary-button"
                onClick={() => void handleSignIn()}
              >
                Sign In
              </button>
              <button
                type="button"
                className="secondary-button"
                onClick={() => void handleSignUp()}
              >
                Sign Up
              </button>
              <button
                type="button"
                className="secondary-button"
                onClick={() => void handleMagicLink()}
              >
                Send Magic Link
              </button>
            </div>
          </div>
        ) : (
          <div className="parents-cloud-panel">
            <div className="parents-header-row">
              <div className="parents-child-info">
                <strong>{authUser.displayName}</strong>
                {authUser.email ? (
                  <span className="parents-sync-meta">{authUser.email}</span>
                ) : null}
              </div>
              <button
                type="button"
                className="secondary-button"
                onClick={() => void store.signOut()}
              >
                Sign Out
              </button>
            </div>

            {household ? (
              <div className="parents-household-box">
                <span className="form-label">{household.name}</span>
                {store.householdMembers.length > 0 ? (
                  <div className="choice-grid" aria-label="Connected caregivers">
                    {store.householdMembers.map((member) => (
                      <span key={member.userId} className="badge-pill badge-pill--muted">
                        <span aria-hidden="true">👤</span>
                        <span>{member.displayName}</span>
                      </span>
                    ))}
                  </div>
                ) : null}
                <div className="parents-action-row">
                  <span className="form-hint">Join code:</span>
                  <span className="parents-join-code">{household.joinCode}</span>
                  <button
                    type="button"
                    className="secondary-button"
                    onClick={() => {
                      void navigator.clipboard?.writeText(household.joinCode);
                      setAuthStatus(`Copied join code ${household.joinCode}.`);
                    }}
                  >
                    Copy Code
                  </button>
                  <button
                    type="button"
                    className="secondary-button"
                    onClick={() => void handleRegenerateCode()}
                  >
                    Regenerate Code
                  </button>
                </div>
                {unsentOnLeave > 0 ? (
                  <UnsentWarning
                    count={unsentOnLeave}
                    consequence="If you leave now, they will be lost for good."
                    goLabel="Leave and lose them"
                    onStay={() => {
                      setUnsentOnLeave(0);
                      void store.syncNow();
                    }}
                    onGo={() => void handleLeaveHousehold(true)}
                  />
                ) : confirmLeaveHousehold ? (
                  <div className="parents-confirm-box" role="alertdialog" aria-label="Confirm leaving household">
                    <p className="card-copy">
                      {store.householdMembers.length > 1
                        ? `Leave ${household.name}? You will disconnect from this shared household while other caregivers keep all synced family data.`
                        : `You are the only member of ${household.name}. Leaving will permanently delete this cloud household and all synced cloud data. Your offline device data remains saved locally.`}
                    </p>
                    <div className="parents-action-row">
                      <button
                        type="button"
                        className="secondary-button"
                        onClick={() => setConfirmLeaveHousehold(false)}
                      >
                        Cancel
                      </button>
                      <button
                        type="button"
                        className="danger-button"
                        onClick={() => {
                          setConfirmLeaveHousehold(false);
                          void handleLeaveHousehold();
                        }}
                      >
                        Confirm Leave Household
                      </button>
                    </div>
                  </div>
                ) : (
                  <div className="parents-action-row">
                    <button
                      type="button"
                      className="danger-button"
                      onClick={() => setConfirmLeaveHousehold(true)}
                    >
                      Leave Household
                    </button>
                  </div>
                )}
              </div>
            ) : null}

            {unsentOnSwitch ? (
              <UnsentWarning
                count={unsentOnSwitch.count}
                consequence="If you switch households now, they stay on this phone and won’t count until you come back."
                goLabel="Switch anyway"
                onStay={() => {
                  setUnsentOnSwitch(null);
                  void store.syncNow();
                }}
                onGo={() =>
                  void (unsentOnSwitch.to === "join"
                    ? handleJoinHousehold(true)
                    : handleCreateHousehold(true))
                }
              />
            ) : null}

            <div className="parents-inline-form">
              <div className="form-field">
                <label className="form-label" htmlFor={`${baseId}-join-code`}>
                  Join by 6-char Code
                </label>
                <input
                  id={`${baseId}-join-code`}
                  type="text"
                  className="text-input"
                  maxLength={6}
                  value={joinCodeInput}
                  onChange={(e) => setJoinCodeInput(e.target.value.toUpperCase())}
                  placeholder="ABC234"
                />
              </div>
              <button
                type="button"
                className="secondary-button"
                onClick={() => void handleJoinHousehold()}
              >
                Join Household
              </button>
            </div>

            <div className="parents-inline-form">
              <div className="form-field">
                <label className="form-label" htmlFor={`${baseId}-new-household`}>
                  Create New Household
                </label>
                <input
                  id={`${baseId}-new-household`}
                  type="text"
                  className="text-input"
                  maxLength={40}
                  value={newHouseholdName}
                  onChange={(e) => setNewHouseholdName(e.target.value)}
                  placeholder="e.g., Rivera Family"
                />
              </div>
              <button
                type="button"
                className="secondary-button"
                onClick={() => void handleCreateHousehold()}
              >
                Create Household
              </button>
            </div>

            {confirmDeleteAccount ? (
              <div
                className="parents-confirm-box"
                role="alertdialog"
                aria-labelledby={`${baseId}-confirm-delete-account`}
              >
                <p id={`${baseId}-confirm-delete-account`} className="parents-confirm-copy">
                  Permanently delete your account and cloud profile? If you are the last member of
                  this household, its cloud rows are deleted too; local device data resets to
                  defaults.
                </p>
                <div className="parents-action-row">
                  <button
                    type="button"
                    className="secondary-button"
                    onClick={() => setConfirmDeleteAccount(false)}
                  >
                    Cancel
                  </button>
                  <button
                    type="button"
                    className="danger-button"
                    onClick={() => void handleConfirmDeleteAccount()}
                  >
                    Confirm Delete Account
                  </button>
                </div>
              </div>
            ) : (
              <div className="parents-action-row">
                <button
                  type="button"
                  className="danger-button"
                  onClick={() => setConfirmDeleteAccount(true)}
                >
                  Delete Account &amp; Cloud Data
                </button>
              </div>
            )}
          </div>
        )}
      </section>

      {/* Backup & Restore (Android v3 JSON) */}
      <section className="story-card" aria-labelledby={`${baseId}-backup-heading`}>
        <h2 id={`${baseId}-backup-heading`} className="card-heading">
          Backup &amp; Restore
        </h2>
        <p className="card-copy">
          Import or export portable Android v3 .json bundles including children, stars,
          routines, flexible steps, vector drawings, and photo icons.
        </p>

        {backupStatus ? (
          <div className="inline-alert inline-alert--success" role="status" aria-live="polite">
            <span aria-hidden="true">✓</span>
            <span>{backupStatus}</span>
          </div>
        ) : null}
        {backupError ? (
          <div className="inline-alert inline-alert--error" role="alert">
            <span aria-hidden="true">!</span>
            <span>{backupError}</span>
          </div>
        ) : null}

        <div className="parents-backup-group">
          <h3 className="parents-subheading">Full Family Backup (Android v3 JSON)</h3>
          <input
            ref={backupInputRef}
            type="file"
            accept="application/json,.json"
            className="parents-file-input"
            data-testid="backup-file-input"
            tabIndex={-1}
            aria-hidden="true"
            onChange={(e) => void handleBackupFileSelected(e)}
          />
          <div className="parents-action-row">
            <button
              type="button"
              className="primary-button"
              onClick={() => backupInputRef.current?.click()}
            >
              Import Backup (.json)
            </button>
            <button
              type="button"
              className="secondary-button"
              onClick={handleExportBackup}
            >
              Export Backup (.json)
            </button>
          </div>
          <p className="parents-backup-note">
            Legacy IDs are remapped to RFC 4122 UUIDs automatically. Malformed or oversized
            files (&gt; 5 MB) are rejected safely without changing your data.
          </p>
        </div>

        <div className="parents-backup-group">
          <h3 className="parents-subheading">Custom Icon Packs</h3>
          <input
            ref={iconsInputRef}
            type="file"
            accept="application/json,.json"
            className="parents-file-input"
            data-testid="icons-file-input"
            tabIndex={-1}
            aria-hidden="true"
            onChange={(e) => void handleIconsFileSelected(e)}
          />
          <div className="parents-action-row">
            <button
              type="button"
              className="secondary-button"
              onClick={() => iconsInputRef.current?.click()}
            >
              Import Custom Icons (.json)
            </button>
            <button
              type="button"
              className="secondary-button"
              onClick={handleExportIcons}
            >
              Export Custom Icons (.json)
            </button>
          </div>
        </div>
      </section>

      <p className="form-hint">Rootines version {APP_VERSION}</p>

      <IconPickerModal
        isOpen={avatarPickerTarget !== null}
        selectedIconKey={avatarPickerTarget === "edit" ? editProfileAvatar : newChildAvatar}
        customIcons={customIcons}
        tintColorKey={avatarPickerTarget === "edit" ? editProfileColor : newChildColor}
        onClose={() => setAvatarPickerTarget(null)}
        onSelect={(iconKey) => {
          if (avatarPickerTarget === "edit") {
            setEditProfileAvatar(iconKey);
          } else {
            setNewChildAvatar(iconKey);
          }
          setAvatarPickerTarget(null);
        }}
      />
    </div>
  );
}
