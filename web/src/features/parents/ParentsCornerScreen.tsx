import { useEffect, useId, useMemo, useRef, useState, type ChangeEvent } from "react";
import {
  ALL_THEME_KEYS,
  BUILTIN_ICONS,
  StarAdjustmentCodec,
  StarAdjustmentMath,
  StarAdjustmentReason,
  THEME_TOKENS,
  TreeGrowthEngine,
  type ChildProfile,
  type ThemeKey
} from "@rootines/domain";
import { playCue } from "../../audio/chimeAudioEngine";
import { AccessibleSwitchRow } from "../../components/AccessibleSwitchRow";
import { GrowingTreeIllustration } from "../../components/GrowingTreeIllustration";
import { IconPickerModal } from "../../components/IconPickerModal";
import { IconPreview } from "../../components/IconPreview";
import { useRoutineStore, type CloudSyncState } from "../../data/routineStore";
import type { SyncCheckReport, SyncProbeStep } from "../../data/supabaseAdapter";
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

const CHILD_AVATAR_KEYS = [
  "star",
  "sun",
  "moon",
  "breakfast",
  "car",
  "bath",
  "book",
  "toys",
  "music",
  "shoes"
] as const;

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

export function ParentsCornerScreen({
  themeKey,
  isDark,
  isChristmas,
  onSelectTheme,
  onToggleDark,
  onToggleChristmas,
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
  const [starStatus, setStarStatus] = useState<string | null>(null);
  const [starError, setStarError] = useState<string | null>(null);
  const [savingStars, setSavingStars] = useState(false);

  useEffect(() => {
    setPreviewOnTime(savedOnTime);
    setPreviewIsReset(false);
    setExactCountInput(String(savedOnTime));
    setExactCountError(null);
    setConfirmResetTree(false);
  }, [activeChild?.id, savedOnTime, savedTotal]);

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

  // Avatar subset from BUILTIN_ICONS
  const avatarChoices = useMemo(() => {
    const allowed = new Set<string>(CHILD_AVATAR_KEYS);
    return BUILTIN_ICONS.filter((icon) => allowed.has(icon.key));
  }, []);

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
  const [authError, setAuthError] = useState<string | null>(null);
  const [joinCodeInput, setJoinCodeInput] = useState("");
  const [newHouseholdName, setNewHouseholdName] = useState("");
  const [confirmLeaveHousehold, setConfirmLeaveHousehold] = useState(false);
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

  const handleJoinHousehold = async () => {
    setAuthError(null);
    setAuthStatus(null);
    try {
      const joined = await store.joinHouseholdByCode(joinCodeInput);
      setJoinCodeInput("");
      setAuthStatus(`Joined household ${joined.name}.`);
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : "Could not join household.");
    }
  };

  const handleCreateHousehold = async () => {
    setAuthError(null);
    setAuthStatus(null);
    try {
      const created = await store.createHousehold(newHouseholdName || "Our Family");
      setNewHouseholdName("");
      setAuthStatus(`Created household ${created.name}.`);
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : "Could not create household.");
    }
  };

  const handleLeaveHousehold = async () => {
    setAuthError(null);
    setAuthStatus(null);
    try {
      await store.leaveHousehold();
      setAuthStatus("Left household. Your device data remains saved locally.");
    } catch (err) {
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

      {/* Child Switcher */}
      {children.length > 0 ? (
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
              <p className="parents-tree-stage">{previewTree.stage.title}</p>
              <p className="parents-tree-counts">
                {previewCounts.onTimeCompletions} ★ earned · {previewCounts.totalCompletions} runs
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
                  style={{ width: `${progressPercent}%` }}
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
              className="secondary-button parents-stepper-btn"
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
                <div className="parents-confirm-box">
                  <p className="parents-confirm-copy">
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
                    Reset Tree to 0 ★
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
            <ul className="parents-history-list">
              {decodedHistory.map((entry, idx) => (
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
                <IconPreview iconKey={newChildAvatar} customIcons={customIcons} size={24} decorative />
                <span>Choose Avatar Icon</span>
              </button>
              <div className="parents-avatar-grid" role="group" aria-label="New child avatar">
                {avatarChoices.map((icon) => {
                  const selected = newChildAvatar === icon.key;
                  return (
                    <button
                      key={icon.key}
                      type="button"
                      className="choice-pill parents-avatar-pill"
                      aria-pressed={selected}
                      aria-label={icon.label}
                      onClick={() => setNewChildAvatar(icon.key)}
                    >
                      {selected ? <span aria-hidden="true">✓</span> : null}
                      <IconPreview iconKey={icon.key} customIcons={customIcons} size={24} decorative />
                    </button>
                  );
                })}
              </div>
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
                          decorative
                        />
                        <span>Choose Avatar Icon</span>
                      </button>
                      <div className="parents-avatar-grid" role="group" aria-label={`Avatar for ${child.name}`}>
                        {avatarChoices.map((icon) => {
                          const selected = editProfileAvatar === icon.key;
                          return (
                            <button
                              key={icon.key}
                              type="button"
                              className="choice-pill parents-avatar-pill"
                              aria-pressed={selected}
                              aria-label={icon.label}
                              onClick={() => setEditProfileAvatar(icon.key)}
                            >
                              {selected ? <span aria-hidden="true">✓</span> : null}
                              <IconPreview
                                iconKey={icon.key}
                                customIcons={customIcons}
                                size={24}
                                decorative
                              />
                            </button>
                          );
                        })}
                      </div>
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
                  <div className="parents-confirm-box">
                    <p className="parents-confirm-copy">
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

        <div className="switch-stack">
          <AccessibleSwitchRow
            title="Bedtime Dark"
            description="Soft low-light colors designed for calm evening routines."
            checked={isDark}
            onToggle={onToggleDark}
          />
          <AccessibleSwitchRow
            title="Christmas Storybook"
            description="Festive evergreen colors, ornaments, and cheerful sleigh-bell chimes."
            checked={isChristmas}
            onToggle={onToggleChristmas}
          />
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
                <div className="parents-action-row">
                  <span className="form-hint">Join code:</span>
                  <span className="parents-join-code">{household.joinCode}</span>
                  <button
                    type="button"
                    className="secondary-button"
                    onClick={() => void handleRegenerateCode()}
                  >
                    Regenerate Code
                  </button>
                </div>
                {confirmLeaveHousehold ? (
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
              <div className="parents-confirm-box">
                <p className="parents-confirm-copy">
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

      <IconPickerModal
        isOpen={avatarPickerTarget !== null}
        selectedIconKey={avatarPickerTarget === "edit" ? editProfileAvatar : newChildAvatar}
        customIcons={customIcons}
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
