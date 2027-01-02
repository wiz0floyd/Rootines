import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode
} from "react";
import {
  BackupMergePlanner,
  CloudDeleteEntry,
  DefaultRoutines,
  LiveTimerSyncPolicy,
  NonDestructiveSyncMerger,
  RoutineBackupCodec,
  StarAdjustmentCodec,
  StarAdjustmentMath,
  StarAdjustmentReason,
  StarLedger,
  TreeGroveCodec,
  TreeGrowthEngine,
  createDefaultChild,
  extractCustomIconId,
  type ChildProfile,
  type CloudVaultSnapshot,
  type CustomSketchIcon,
  type HeldLedgerEntry,
  type Household,
  type LiveRoutineSession,
  type OutboxChange,
  type OutboxEntry,
  type Routine
} from "@rootines/domain";
import { exchangeWithCloud } from "./cloudExchange";
import { outbox as defaultOutbox, type Outbox } from "./outbox";
import {
  DEFAULT_PARENT_SETTINGS,
  IndexedDbVault,
  VAULT_KEYS,
  requestPersistentStorage,
  vault as defaultVault,
  type ParentSettings
} from "./indexedDbVault";
import {
  supabaseAdapter as defaultAdapter,
  type AuthUser,
  type HouseholdMemberSummary,
  type LiveSessionPublishResult,
  type SocialAuthProvider,
  type SupabaseAdapter,
  type SyncCheckReport,
  type TestReminderResult
} from "./supabaseAdapter";
import {
  detectDeviceLabel,
  detectDeviceTimezone,
  getConfiguredVapidPublicKey,
  getExistingBrowserPushSubscription,
  getNotificationPermissionSafe,
  subscribeBrowserPush,
  unsubscribeBrowserPush,
  type BrowserPushSubscriptionKeys
} from "../pwa/pushReminders";
import {
  DEVICE_PUSH_OFF,
  applyDevicePushToggle,
  isAnyDevicePushOn,
  type DevicePushKind,
  type DevicePushPrefs
} from "../pwa/devicePushPreferences";
import { readShowCurrentStep, writeShowCurrentStep } from "../pwa/runningRoutineNotification";
import type { CurrentStepMode } from "../components/CurrentStepChoice";
import {
  readHeldStepOvertime,
  readMediaPlayerOn,
  writeHeldStepOvertime,
  writeMediaPlayerOn
} from "../media/mediaPlayerPreferences";

export type CloudSyncState = "local" | "synced" | "syncing" | "offline" | "error";

export interface CloudSyncStatus {
  state: CloudSyncState;
  isCloudConfigured: boolean;
  pendingWriteCount: number;
  protectedLocalItemCount: number;
  lastSyncedAtMillis: number | null;
  lastError: string | null;
  storagePersisted: boolean | null;
}

export interface ImportBackupSummary {
  childrenImported: number;
  routinesImported: number;
  iconsImported: number;
  remappedIdsCount: number;
}

export interface CreateChildInput {
  name: string;
  avatarIconKey?: string;
  colorKey?: string;
}

export interface RoutineStoreContextValue {
  isReady: boolean;
  householdId: string;
  household: Household | null;
  householdMembers: HouseholdMemberSummary[];
  authUser: AuthUser | null;
  children: ChildProfile[];
  routines: Routine[];
  customIcons: CustomSketchIcon[];
  /** Active live routine sessions keyed by childId. */
  liveSessions: Record<string, LiveRoutineSession>;
  parentSettings: ParentSettings;
  selectedChild: ChildProfile | null;
  syncStatus: CloudSyncStatus;
  serverClockOffsetMillis: number;
  serverClockCalibrated: boolean;
  deviceId: string;
  isSupabaseConfigured: boolean;
  oauthProviders: readonly SocialAuthProvider[];

  updateParentSettings(patch: Partial<ParentSettings>): Promise<void>;

  createChild(input: CreateChildInput): Promise<ChildProfile>;
  updateChild(child: ChildProfile): Promise<void>;
  reorderChildren(orderedIds: string[]): Promise<void>;
  deleteChild(childId: string): Promise<void>;
  adjustChildStars(
    childId: string,
    newOnTime: number,
    newTotal: number,
    reasonKey: string,
    actorName?: string
  ): Promise<ChildProfile>;
  updateChildTreeIncentive(
    childId: string,
    incentiveTitle: string,
    targetStars: number
  ): Promise<ChildProfile>;
  redeemTreeIncentive(
    childId: string,
    options?: {
      keepIncentive?: boolean;
      rewardTitleOverride?: string;
      actorName?: string;
    }
  ): Promise<ChildProfile>;

  createRoutine(routine: Omit<Routine, "id"> & { id?: string }): Promise<Routine>;
  duplicateRoutine(routineId: string): Promise<Routine | null>;
  updateRoutine(routine: Routine): Promise<void>;
  reorderRoutines(orderedIds: string[]): Promise<void>;
  recordRoutineCompletion(
    routineId: string,
    finishedOnTime: boolean,
    childId?: string,
    run?: FinishedRun
  ): Promise<void>;
  /** "Award star anyway" for a late run, and its undo. */
  setRunExcused(
    childId: string,
    routineId: string,
    runId: string,
    excused: boolean
  ): Promise<void>;
  /** Star changes every caregiver sees until one of them decides. */
  heldEntries: HeldLedgerEntry[];
  resolveHeldEntry(entryId: string, accept: boolean): Promise<void>;
  /** Changes from this phone that will never count: refused, or a second claim of one tree. */
  outboxNotices: OutboxEntry[];
  dismissOutboxNotice(entryId: string): Promise<void>;
  /** True when the browser could not save an unsent change; closing the app would lose it. */
  unsentChangesAtRisk: boolean;
  deleteRoutine(routineId: string): Promise<void>;

  saveCustomIcon(icon: CustomSketchIcon): Promise<CustomSketchIcon>;
  deleteCustomIcon(iconId: string): Promise<void>;
  countIconUsages(iconId: string): number;

  exportBackupJson(): string;
  importBackupJson(json: string): Promise<ImportBackupSummary>;
  exportCustomIconsJson(): string;
  importCustomIconsJson(json: string): Promise<number>;

  publishLiveSession(session: LiveRoutineSession): Promise<LiveSessionPublishResult>;
  clearLiveSession(childId: string): Promise<void>;

  syncNow(): Promise<void>;
  runSyncDiagnostics(): Promise<SyncCheckReport>;
  signInWithPassword(email: string, password: string): Promise<void>;
  signUpWithPassword(email: string, password: string, displayName?: string): Promise<void>;
  signInWithMagicLink(email: string): Promise<void>;
  signInWithOAuth(provider: SocialAuthProvider): Promise<void>;
  signOut(): Promise<void>;
  /**
   * Both send unsent changes first and throw `UnsentChangesError` if they cannot. With
   * `leaveUnsent`, those changes stay on this phone until it returns to the old household.
   */
  createHousehold(name: string, options?: { leaveUnsent?: boolean }): Promise<Household>;
  joinHouseholdByCode(
    joinCode: string,
    displayName?: string,
    options?: { leaveUnsent?: boolean }
  ): Promise<Household>;
  regenerateJoinCode(): Promise<string>;
  /** Sends unsent changes first. Throws `UnsentChangesError` if it cannot, unless told to discard. */
  leaveHousehold(options?: { discardUnsent?: boolean }): Promise<void>;
  deleteAccountAndCloudData(): Promise<void>;
  pushPrefs: DevicePushPrefs;
  pushBusy: boolean;
  pushError: string | null;
  toggleDevicePush(kind: DevicePushKind): Promise<void>;
  /** How the running step is shown outside the app; one way at a time. */
  currentStepMode: CurrentStepMode;
  setCurrentStepMode(mode: CurrentStepMode): Promise<void>;
  sendTestPushReminder(): Promise<TestReminderResult>;
}

const LOCAL_HOUSEHOLD_ID = "local_household";
const LOCAL_USER_ID = "local_user";
const RUN_CONFIRM_TIMEOUT_MS = 5_000;

function localPushPrefs(): DevicePushPrefs {
  return { ...DEVICE_PUSH_OFF, showCurrentStep: readShowCurrentStep() };
}

function toServerPushPrefs(prefs: DevicePushPrefs) {
  // The media player replaces both the step notification and the overtime alert
  const media = readMediaPlayerOn();
  return {
    startRemindersEnabled: prefs.startReminders,
    routineStartAlertsEnabled: prefs.routineStartAlerts,
    showCurrentStepEnabled: prefs.showCurrentStep && !media,
    stepOvertimeEnabled: prefs.stepOvertime && !media
  };
}

interface CloudIdentity {
  user: AuthUser;
  household: Household;
}

/** Which run finished, and when by this phone's clock. */
export interface FinishedRun {
  runId: string;
  startedAtMillis: number;
  finishedAtMillis: number;
  /** Finished on another phone; this one only saw it. */
  watched?: boolean;
}

/** Leaving now would lose changes this phone has not been able to send. */
export class UnsentChangesError extends Error {
  constructor(readonly count: number) {
    super(`${count} ${count === 1 ? "change has" : "changes have"} not been sent yet.`);
  }
}

function createEntityUuid(): string {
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

function createEmptySnapshot(householdId: string): CloudVaultSnapshot {
  return {
    householdId,
    children: [],
    routines: [],
    customIcons: [],
    tombstones: {},
    pendingChildUpserts: new Set(),
    pendingRoutineUpserts: new Set(),
    pendingIconUpserts: new Set(),
    updatedAtMillis: Date.now()
  };
}

function createSeededSnapshot(): CloudVaultSnapshot {
  return {
    householdId: LOCAL_HOUSEHOLD_ID,
    children: [createDefaultChild(LOCAL_HOUSEHOLD_ID)],
    routines: [
      DefaultRoutines.morningPreschool(LOCAL_HOUSEHOLD_ID, LOCAL_USER_ID),
      DefaultRoutines.bedtimeRoutine(LOCAL_HOUSEHOLD_ID, LOCAL_USER_ID)
    ],
    customIcons: [],
    tombstones: {},
    pendingChildUpserts: new Set(),
    pendingRoutineUpserts: new Set(),
    pendingIconUpserts: new Set(),
    updatedAtMillis: Date.now()
  };
}

function scopeKeyFor(userId: string | null | undefined, householdId: string | null | undefined): string {
  const uid = (userId ?? "").trim();
  const hid = (householdId ?? "").trim();
  if (uid && hid) return `cloud:${uid}:${hid}`;
  return "local";
}

function countPendingWrites(
  snapshot: CloudVaultSnapshot,
  entries: readonly OutboxEntry[]
): number {
  const pendingTombstones = Object.values(snapshot.tombstones).filter(
    (t) => t.pendingCloudSync === true
  ).length;
  return (
    snapshot.pendingChildUpserts.size +
    snapshot.pendingRoutineUpserts.size +
    snapshot.pendingIconUpserts.size +
    pendingTombstones +
    entries.filter((e) => e.state === "pending").length
  );
}

function sortChildrenList(list: readonly ChildProfile[]): ChildProfile[] {
  return [...list].sort(
    (a, b) => a.sortOrder - b.sortOrder || a.name.toLowerCase().localeCompare(b.name.toLowerCase())
  );
}

function sortRoutinesList(list: readonly Routine[]): Routine[] {
  return [...list].sort(
    (a, b) => a.sortOrder - b.sortOrder || a.title.toLowerCase().localeCompare(b.title.toLowerCase())
  );
}

function clampInt(value: number, minVal: number, maxVal: number): number {
  const truncated = Number.isFinite(value) ? Math.trunc(value) : minVal;
  return Math.min(Math.max(truncated, minVal), maxVal);
}

const RoutineStoreContext = createContext<RoutineStoreContextValue | null>(null);

export interface RoutineStoreProviderProps {
  children: ReactNode;
  adapter?: SupabaseAdapter;
  vaultInstance?: IndexedDbVault;
  outboxInstance?: Outbox;
}

export function RoutineStoreProvider({
  children: treeChildren,
  adapter = defaultAdapter,
  vaultInstance = defaultVault,
  outboxInstance = defaultOutbox
}: RoutineStoreProviderProps) {
  const [isReady, setIsReady] = useState(false);
  const [vaultState, setVaultState] = useState<CloudVaultSnapshot>(() =>
    createEmptySnapshot(LOCAL_HOUSEHOLD_ID)
  );
  const [parentSettings, setParentSettings] = useState<ParentSettings>({
    ...DEFAULT_PARENT_SETTINGS
  });
  const [authUser, setAuthUser] = useState<AuthUser | null>(null);
  const [household, setHousehold] = useState<Household | null>(null);
  const [householdMembers, setHouseholdMembers] = useState<HouseholdMemberSummary[]>([]);
  const [liveSessions, setLiveSessions] = useState<Record<string, LiveRoutineSession>>({});
  const [serverClockOffsetMillis, setServerClockOffsetMillis] = useState(0);
  const [serverClockCalibrated, setServerClockCalibrated] = useState(false);
  const [deviceId, setDeviceId] = useState("");
  const [outboxEntries, setOutboxEntries] = useState<OutboxEntry[]>([]);
  const [heldEntries, setHeldEntries] = useState<HeldLedgerEntry[]>([]);
  const [unsentChangesAtRisk, setUnsentChangesAtRisk] = useState(false);
  const [syncStatus, setSyncStatus] = useState<CloudSyncStatus>(() => ({
    state: "local",
    isCloudConfigured: adapter.isConfigured,
    pendingWriteCount: 0,
    protectedLocalItemCount: 0,
    lastSyncedAtMillis: null,
    lastError: null,
    storagePersisted: null
  }));

  const vaultRef = useRef<CloudVaultSnapshot>(vaultState);
  const settingsRef = useRef<ParentSettings>(parentSettings);
  const authUserRef = useRef<AuthUser | null>(authUser);
  const householdRef = useRef<Household | null>(household);
  const activeScopeRef = useRef<string>("local");
  const seedFromLocalPendingRef = useRef<boolean>(false);
  const explicitlyLeftHouseholdRef = useRef<boolean>(false);
  const liveSessionsRef = useRef<Record<string, LiveRoutineSession>>(liveSessions);
  const clockOffsetRef = useRef(serverClockOffsetMillis);
  const clockCalibratedRef = useRef(serverClockCalibrated);
  const lastClockCalibrationRef = useRef(0);
  const writeQueueRef = useRef<Promise<void>>(Promise.resolve());
  const liveSessionQueuesRef = useRef<Map<string, Promise<unknown>>>(new Map());
  const runningSyncRef = useRef<Promise<void> | null>(null);
  const rerunSyncRef = useRef(false);
  const scopeQueueRef = useRef<Promise<void>>(Promise.resolve());
  const settingsQueueRef = useRef<Promise<void>>(Promise.resolve());
  const outboxRef = useRef<OutboxEntry[]>([]);
  const confirmingRunsRef = useRef<Set<Promise<void>>>(new Set());

  const enqueueLiveSessionOp = useCallback(
    <T,>(childId: string, op: () => Promise<T>): Promise<T> => {
      const prev = liveSessionQueuesRef.current.get(childId) ?? Promise.resolve();
      const next = prev.catch(() => {}).then(op);
      liveSessionQueuesRef.current.set(childId, next);
      return next;
    },
    []
  );

  useEffect(() => {
    authUserRef.current = authUser;
  }, [authUser]);

  useEffect(() => {
    householdRef.current = household;
  }, [household]);

  useEffect(() => {
    liveSessionsRef.current = liveSessions;
  }, [liveSessions]);

  useEffect(() => {
    clockOffsetRef.current = serverClockOffsetMillis;
  }, [serverClockOffsetMillis]);

  const enqueueVaultWrite = useCallback(
    (snapshot: CloudVaultSnapshot, scopeOverride?: string): Promise<void> => {
      const targetScope = scopeOverride ?? activeScopeRef.current;
      const next = writeQueueRef.current
        .catch(() => {})
        .then(() => vaultInstance.saveScopedVaultSnapshot(targetScope, snapshot));
      writeQueueRef.current = next;
      return next;
    },
    [vaultInstance]
  );

  /** What the next change builds on. Set at once, so two quick changes never lose each other. */
  const keepLocalState = useCallback(
    (snapshot: CloudVaultSnapshot, entries: readonly OutboxEntry[]) => {
      const settled = new Set(snapshot.ledger?.settledEntryIds);
      vaultRef.current = snapshot;
      outboxRef.current = entries.filter((e) => !settled.has(e.id));
    },
    []
  );

  /** Puts the kept state on screen, counters and unsent changes together. */
  const showLocalState = useCallback(() => {
    setVaultState(vaultRef.current);
    setOutboxEntries(outboxRef.current);
    const pendingWriteCount = countPendingWrites(vaultRef.current, outboxRef.current);
    setSyncStatus((prev) => ({ ...prev, pendingWriteCount }));
  }, []);

  const commitVaultSnapshot = useCallback(
    async (next: CloudVaultSnapshot, entries?: readonly OutboxEntry[]): Promise<void> => {
      const stamped: CloudVaultSnapshot = {
        ...next,
        children: sortChildrenList(next.children),
        routines: sortRoutinesList(next.routines),
        updatedAtMillis: Date.now()
      };
      keepLocalState(stamped, entries ?? outboxRef.current);
      // On screen only once saved: closing the app must never lose something it showed
      await enqueueVaultWrite(stamped);
      showLocalState();
    },
    [enqueueVaultWrite, keepLocalState, showLocalState]
  );

  /** Re-reads unsent changes, which other tabs may also have added to. */
  const refreshOutbox = useCallback(
    async (scope: string): Promise<void> => {
      const entries = await outboxInstance.list(scope);
      if (activeScopeRef.current !== scope) return;
      keepLocalState(vaultRef.current, entries);
      showLocalState();
    },
    [keepLocalState, outboxInstance, showLocalState]
  );

  const calibrateClockIfStale = useCallback(async (): Promise<void> => {
    if (
      clockCalibratedRef.current &&
      Date.now() - lastClockCalibrationRef.current <= LiveTimerSyncPolicy.CLOCK_CALIBRATION_STALE_MS
    ) {
      return;
    }
    const offset = await adapter.calibrateServerClockOffset();
    if (offset === null) return;
    clockOffsetRef.current = offset;
    clockCalibratedRef.current = true;
    lastClockCalibrationRef.current = Date.now();
    setServerClockOffsetMillis(offset);
    setServerClockCalibrated(true);
  }, [adapter]);

  /** Waits for finishes whose result the server is still confirming (AC-RL4). */
  const readUnsent = useCallback(
    async (scope: string): Promise<OutboxEntry[]> => {
      for (;;) {
        await Promise.all(confirmingRunsRef.current);
        const entries = await outboxInstance.list(scope);
        if (confirmingRunsRef.current.size === 0) return entries;
      }
    },
    [outboxInstance]
  );

  const syncOnce = useCallback(async (): Promise<void> => {
    const activeUser = authUserRef.current;
    const activeHousehold = householdRef.current;
    if (!adapter.isConfigured || !activeUser || !activeHousehold) {
      setSyncStatus((prev) => ({
        ...prev,
        state: "local",
        isCloudConfigured: adapter.isConfigured
      }));
      return;
    }

    if (typeof navigator !== "undefined" && navigator.onLine === false) {
      setSyncStatus((prev) => ({ ...prev, state: "offline" }));
      return;
    }

    setSyncStatus((prev) => ({
      ...prev,
      state: "syncing",
      isCloudConfigured: adapter.isConfigured,
      lastError: null
    }));

    const scope = activeScopeRef.current;
    const hhId = activeHousehold.id;
    try {
      // The server clock also decides which live session is newer
      await calibrateClockIfStale();

      await outboxInstance.withLock(scope, async () => {
        let sessionsBeforePull = liveSessionsRef.current;
        const exchange = await exchangeWithCloud({
          adapter,
          outbox: outboxInstance,
          scope,
          householdId: hhId,
          userId: activeUser.id,
          deviceId: await vaultInstance.getOrCreateDeviceId(),
          clock: { offsetMillis: clockOffsetRef.current, calibrated: clockCalibratedRef.current },
          local: vaultRef.current,
          seedingFromLocal: seedFromLocalPendingRef.current,
          readUnsent: () => readUnsent(scope),
          onBeforePull: () => {
            sessionsBeforePull = liveSessionsRef.current;
          }
        });
        const entries = await outboxInstance.list(scope);
        // Signed out or switched household meanwhile: the next sync there starts over safely
        if (activeScopeRef.current !== scope) return;

        seedFromLocalPendingRef.current = false;
        const finalized = exchange.finish(vaultRef.current);
        if (
          finalized.pendingChildUpserts.size +
            finalized.pendingRoutineUpserts.size +
            finalized.pendingIconUpserts.size >
            0 &&
          exchange.errors.length === 0
        ) {
          rerunSyncRef.current = true;
        }
        const saved = commitVaultSnapshot(finalized, entries);
        setHeldEntries(exchange.remote.held ?? []);

        // Reconcile live sessions: adopt newer and prune deleted
        const remoteByChild = new Map(exchange.remote.liveSessions.map((s) => [s.childId, s]));
        const nextSessions: Record<string, LiveRoutineSession> = {};
        for (const [childId, remoteSession] of remoteByChild.entries()) {
          const existing = liveSessionsRef.current[childId];
          if (LiveTimerSyncPolicy.shouldAdoptRemoteSession(existing, remoteSession)) {
            nextSessions[childId] = remoteSession;
          } else if (existing) {
            nextSessions[childId] = existing;
          }
        }
        // Sessions published or cleared while the pull was in flight are newer than it
        const current = liveSessionsRef.current;
        for (const childId of Object.keys({ ...sessionsBeforePull, ...current })) {
          const session = current[childId];
          if (session === sessionsBeforePull[childId]) continue;
          if (session) nextSessions[childId] = session;
          else delete nextSessions[childId];
          rerunSyncRef.current = true;
        }
        liveSessionsRef.current = nextSessions;
        setLiveSessions(nextSessions);

        // Forget sent changes only once the counters that include them are saved
        await saved;
        await outboxInstance.remove(scope, exchange.settledEntryIds);
        await refreshOutbox(scope);
        if (!outboxRef.current.some((e) => e.state === "pending")) setUnsentChangesAtRisk(false);

        if (adapter.listHouseholdMembers) {
          try {
            const members = await adapter.listHouseholdMembers(hhId);
            setHouseholdMembers(members);
          } catch {
            // Non-fatal: keep last known member list
          }
        }

        setSyncStatus((prev) => ({
          ...prev,
          state: exchange.errors.length > 0 ? "error" : "synced",
          isCloudConfigured: true,
          protectedLocalItemCount: exchange.protectedItemCount,
          lastSyncedAtMillis: Date.now(),
          lastError: exchange.errors[0] ?? null
        }));
      });
    } catch (err) {
      const isOffline = typeof navigator !== "undefined" && navigator.onLine === false;
      setSyncStatus((prev) => ({
        ...prev,
        state: isOffline ? "offline" : "error",
        lastError: err instanceof Error ? err.message : "Sync failed."
      }));
    }
  }, [
    adapter,
    calibrateClockIfStale,
    commitVaultSnapshot,
    outboxInstance,
    readUnsent,
    refreshOutbox,
    vaultInstance
  ]);

  const syncNow = useCallback((): Promise<void> => {
    if (runningSyncRef.current) {
      // The running sync may have read before the caller's change, so wait for the next one
      rerunSyncRef.current = true;
      return runningSyncRef.current.then(() => runningSyncRef.current ?? undefined);
    }
    const running = syncOnce().finally(() => {
      runningSyncRef.current = null;
      if (rerunSyncRef.current) {
        rerunSyncRef.current = false;
        void syncNow();
      }
    });
    runningSyncRef.current = running;
    return running;
  }, [syncOnce]);

  const scheduleCloudSync = useCallback(() => {
    if (adapter.isConfigured && authUserRef.current && householdRef.current) {
      void syncNow();
    }
  }, [adapter.isConfigured, syncNow]);

  /** Sign-in, sign-out and household switches happen one at a time, never half-applied. */
  const inScopeOrder = useCallback((change: () => Promise<void>): Promise<void> => {
    const next = scopeQueueRef.current.catch(() => {}).then(change);
    scopeQueueRef.current = next;
    return next;
  }, []);

  /**
   * Settings load and change one at a time. A tap made while the app is still opening waits for the
   * saved settings, so neither overwrites the other.
   */
  const inSettingsOrder = useCallback((change: () => Promise<void>): Promise<void> => {
    const next = settingsQueueRef.current.catch(() => {}).then(change);
    settingsQueueRef.current = next;
    return next;
  }, []);

  /** Switches everything that belongs to a household in one step, once its data is loaded. */
  const enterScope = useCallback(
    (
      scope: string,
      hh: Household | null,
      snapshot: CloudVaultSnapshot,
      entries: readonly OutboxEntry[]
    ) => {
      activeScopeRef.current = scope;
      householdRef.current = hh;
      liveSessionsRef.current = {};
      setHousehold(hh);
      setHouseholdMembers([]);
      setLiveSessions({});
      setHeldEntries([]);
      setUnsentChangesAtRisk(false);
      keepLocalState(snapshot, entries);
      showLocalState();
    },
    [keepLocalState, showLocalState]
  );

  const activateCloudScope = useCallback(
    (
      user: AuthUser,
      hh: Household,
      options: { allowSeedFromLocal: boolean }
    ): Promise<void> =>
      inScopeOrder(async () => {
        const nextScope = scopeKeyFor(user.id, hh.id);
        await vaultInstance.set<CloudIdentity>(VAULT_KEYS.CLOUD_IDENTITY, { user, household: hh });
        if (activeScopeRef.current === nextScope) {
          householdRef.current = hh;
          setHousehold(hh);
          return;
        }

        const [existingScoped, entries] = await Promise.all([
          vaultInstance.loadScopedVaultSnapshot(nextScope),
          outboxInstance.list(nextScope)
        ]);
        // First transition from local-only into a cloud household: keep local vault for merging,
        // flagging untouched seeded defaults so non-empty remote households do not receive
        // duplicate placeholder items. Between cloud households, start from a clean empty
        // snapshot so Household A NEVER bleeds into Household B.
        const isSeeding =
          !existingScoped && options.allowSeedFromLocal && activeScopeRef.current === "local";
        const snapshot =
          existingScoped ??
          (isSeeding ? { ...vaultRef.current, householdId: hh.id } : createEmptySnapshot(hh.id));
        seedFromLocalPendingRef.current = isSeeding;
        enterScope(nextScope, hh, snapshot, entries);
        if (!existingScoped) await enqueueVaultWrite(snapshot, nextScope);
      }),
    [enqueueVaultWrite, enterScope, inScopeOrder, outboxInstance, vaultInstance]
  );

  const resetToLocalScope = useCallback(
    (): Promise<void> =>
      inScopeOrder(async () => {
        await vaultInstance.remove(VAULT_KEYS.CLOUD_IDENTITY);
        await vaultInstance.saveActiveTimerState(null);
        const localSnapshot =
          (await vaultInstance.loadScopedVaultSnapshot("local")) ?? createSeededSnapshot();
        seedFromLocalPendingRef.current = false;
        clockCalibratedRef.current = false;
        setServerClockCalibrated(false);
        enterScope("local", null, localSnapshot, []);
      }),
    [enterScope, inScopeOrder, vaultInstance]
  );

  // Initial local-first hydration + optional cloud session restoration
  useEffect(() => {
    let cancelled = false;

    async function hydrate() {
      // May wait on a browser prompt, so nothing else waits for it
      void requestPersistentStorage().then((storagePersisted) => {
        if (!cancelled) setSyncStatus((prev) => ({ ...prev, storagePersisted }));
      });

      // Queued before anyone can tap, so every settings change builds on what was saved
      const settingsLoaded = inSettingsOrder(async () => {
        const storedSettings = await vaultInstance.loadParentSettings();
        if (cancelled) return;
        settingsRef.current = storedSettings;
        setParentSettings(storedSettings);
      });

      // First in line: a sign-in that is already under way switches households only after this
      await inScopeOrder(async () => {
        const [initialized, storedSnapshot, resolvedDeviceId] = await Promise.all([
          vaultInstance.isInitialized(),
          vaultInstance.loadScopedVaultSnapshot("local"),
          vaultInstance.getOrCreateDeviceId(),
          settingsLoaded
        ]);

        let activeSnapshot: CloudVaultSnapshot;
        if (!initialized && (!storedSnapshot || storedSnapshot.routines.length === 0)) {
          activeSnapshot = createSeededSnapshot();
          await vaultInstance.saveScopedVaultSnapshot("local", activeSnapshot);
          await vaultInstance.markInitialized();
        } else {
          activeSnapshot = storedSnapshot ?? createEmptySnapshot(LOCAL_HOUSEHOLD_ID);
          if (!initialized) {
            await vaultInstance.markInitialized();
          }
        }

        if (cancelled) return;

        setDeviceId(resolvedDeviceId);
        setSyncStatus((prev) => ({ ...prev, isCloudConfigured: adapter.isConfigured }));
        if (activeScopeRef.current === "local") {
          keepLocalState(activeSnapshot, []);
          showLocalState();
        }
      });
      if (cancelled) return;

      // Open straight into the last household. A phone that starts offline then keeps showing it,
      // and new stars wait in that household's outbox instead of the signed-out one.
      const lastIdentity = adapter.isConfigured
        ? await vaultInstance.get<CloudIdentity>(VAULT_KEYS.CLOUD_IDENTITY)
        : null;
      if (cancelled) return;
      if (lastIdentity) {
        authUserRef.current = lastIdentity.user;
        setAuthUser(lastIdentity.user);
        await activateCloudScope(lastIdentity.user, lastIdentity.household, {
          allowSeedFromLocal: true
        });
        if (cancelled) return;
      }
      setIsReady(true);

      if (adapter.isConfigured) {
        try {
          const existingSession = await adapter.getSession();
          if (cancelled) return;
          if (!existingSession) {
            // Signed out elsewhere, or the session was revoked
            if (lastIdentity) {
              authUserRef.current = null;
              setAuthUser(null);
              await resetToLocalScope();
            }
            return;
          }
          authUserRef.current = existingSession.user;
          setAuthUser(existingSession.user);
          const hh = await adapter.ensureHousehold(existingSession.user);
          if (cancelled) return;
          await activateCloudScope(existingSession.user, hh, { allowSeedFromLocal: true });
          if (cancelled) return;
          void syncNow();
        } catch (err) {
          if (!cancelled) {
            setSyncStatus((prev) => ({
              ...prev,
              state: "error",
              lastError: err instanceof Error ? err.message : "Could not restore cloud session."
            }));
          }
        }
      }
    }

    void hydrate();

    return () => {
      cancelled = true;
    };
  }, [
    activateCloudScope,
    adapter,
    inScopeOrder,
    inSettingsOrder,
    keepLocalState,
    resetToLocalScope,
    showLocalState,
    syncNow,
    vaultInstance
  ]);

  // Auth state subscription
  useEffect(() => {
    if (!adapter.isConfigured) return;
    return adapter.onAuthStateChange((user) => {
      const prevUserId = authUserRef.current?.id ?? null;
      authUserRef.current = user;
      setAuthUser(user);
      if (!user) {
        explicitlyLeftHouseholdRef.current = false;
        void resetToLocalScope();
        setSyncStatus((prev) => ({ ...prev, state: "local", lastError: null }));
        return;
      }
      if (prevUserId && prevUserId === user.id && explicitlyLeftHouseholdRef.current) {
        return;
      }
      if (prevUserId !== user.id) {
        explicitlyLeftHouseholdRef.current = false;
      }
      void adapter
        .ensureHousehold(user)
        .then(async (hh) => {
          if (explicitlyLeftHouseholdRef.current) return;
          await activateCloudScope(user, hh, { allowSeedFromLocal: true });
          void syncNow();
        })
        .catch((err) => {
          setSyncStatus((prev) => ({
            ...prev,
            state: "error",
            lastError: err instanceof Error ? err.message : "Could not load household."
          }));
        });
    });
  }, [activateCloudScope, adapter, resetToLocalScope, syncNow]);

  // Realtime household subscription
  useEffect(() => {
    if (!adapter.isConfigured || !household?.id) return;
    let timer: ReturnType<typeof setTimeout> | null = null;
    const unsubscribe = adapter.subscribeHouseholdRealtime(household.id, () => {
      if (timer) clearTimeout(timer);
      timer = setTimeout(() => {
        void syncNow();
      }, 250);
    });
    return () => {
      if (timer) clearTimeout(timer);
      unsubscribe();
    };
  }, [adapter, household?.id, syncNow]);

  // Online / offline listeners
  useEffect(() => {
    if (typeof window === "undefined") return;
    const handleOnline = () => {
      if (adapter.isConfigured && authUserRef.current && householdRef.current) {
        void syncNow();
      }
    };
    const handleOffline = () => {
      if (adapter.isConfigured && authUserRef.current) {
        setSyncStatus((prev) => ({ ...prev, state: "offline" }));
      }
    };
    // A backgrounded phone misses Realtime events, so catch up when it wakes
    const handleWake = () => {
      if (document.visibilityState === "visible") handleOnline();
    };
    window.addEventListener("online", handleOnline);
    window.addEventListener("offline", handleOffline);
    window.addEventListener("pageshow", handleWake);
    document.addEventListener("visibilitychange", handleWake);
    return () => {
      window.removeEventListener("pageshow", handleWake);
      document.removeEventListener("visibilitychange", handleWake);
      window.removeEventListener("online", handleOnline);
      window.removeEventListener("offline", handleOffline);
    };
  }, [adapter.isConfigured, syncNow]);

  const activeHouseholdId = household?.id ?? vaultState.householdId ?? LOCAL_HOUSEHOLD_ID;

  // Counters from the server plus this phone's unsent changes
  const shown = useMemo(
    () => StarLedger.applyOutbox(vaultState.children, vaultState.routines, outboxEntries),
    [outboxEntries, vaultState.children, vaultState.routines]
  );
  const outboxNotices = useMemo(
    () => outboxEntries.filter((e) => e.state !== "pending"),
    [outboxEntries]
  );

  const selectedChild = useMemo(() => {
    return (
      shown.children.find((c) => c.id === parentSettings.selectedChildId) ??
      shown.children[0] ??
      null
    );
  }, [parentSettings.selectedChildId, shown.children]);

  const [pushPrefs, setPushPrefs] = useState<DevicePushPrefs>(localPushPrefs);
  const [pushBusy, setPushBusy] = useState(false);
  const [pushError, setPushError] = useState<string | null>(null);
  const pushPrefsRef = useRef<DevicePushPrefs>(pushPrefs);
  pushPrefsRef.current = pushPrefs;
  /** True while the server holds a push subscription for this device. */
  const pushSubscribedRef = useRef(false);

  const savePushSubscription = useCallback(
    async (keys: BrowserPushSubscriptionKeys, prefs: DevicePushPrefs) => {
      if (!authUser || !household) return;
      const tz = detectDeviceTimezone();
      await adapter.upsertPushSubscription?.({
        userId: authUser.id,
        householdId: household.id,
        deviceId,
        endpoint: keys.endpoint,
        p256dh: keys.p256dh,
        auth: keys.auth,
        timezone: tz,
        ...toServerPushPrefs(prefs),
        defaultReminderLeadMinutes: settingsRef.current.defaultReminderLeadMinutes,
        deviceLabel: detectDeviceLabel()
      });
      pushSubscribedRef.current = true;
    },
    [adapter, authUser, deviceId, household]
  );

  // Refresh & auto-sync active device push subscription on sign-in / app open (AC-SSR8)
  useEffect(() => {
    let cancelled = false;
    const tz = detectDeviceTimezone();
    pushSubscribedRef.current = false;

    if (!authUser || !household || !adapter.isConfigured) {
      setPushPrefs(localPushPrefs());
      return;
    }

    void (async () => {
      try {
        const [browserSub, serverSub] = await Promise.all([
          getExistingBrowserPushSubscription(),
          adapter.getPushSubscription?.(deviceId) ?? Promise.resolve(null)
        ]);
        if (cancelled) return;
        const local = localPushPrefs();
        if (!browserSub || !serverSub) {
          setPushPrefs(local);
          // Show Current Step was turned on before signing in: register it, without prompting.
          // With a browser subscription, a missing row may be a failed lookup: saving would turn
          // the other switches off.
          if (
            !browserSub &&
            local.showCurrentStep &&
            getNotificationPermissionSafe() === "granted" &&
            getConfiguredVapidPublicKey()
          ) {
            const result = await subscribeBrowserPush(getConfiguredVapidPublicKey());
            if (!cancelled && result.keys) await savePushSubscription(result.keys, local);
          }
          return;
        }
        pushSubscribedRef.current = true;
        setPushPrefs({
          ...local,
          startReminders: serverSub.startRemindersEnabled,
          routineStartAlerts: serverSub.routineStartAlertsEnabled,
          stepOvertime: readMediaPlayerOn() ? readHeldStepOvertime() : serverSub.stepOvertimeEnabled
        });
        const lead = settingsRef.current.defaultReminderLeadMinutes;
        if (
          serverSub.timezone !== tz ||
          serverSub.defaultReminderLeadMinutes !== lead ||
          serverSub.showCurrentStepEnabled !== local.showCurrentStep
        ) {
          await adapter.updatePushSubscriptionPreferences?.(deviceId, {
            timezone: tz,
            defaultReminderLeadMinutes: lead,
            showCurrentStepEnabled: local.showCurrentStep
          });
        }
      } catch {
        // Non-fatal: push status stays false until user retries
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [adapter, authUser, deviceId, household, savePushSubscription]);

  const toggleDevicePush = useCallback(
    async (kind: DevicePushKind) => {
      const isLocalKind = kind === "showCurrentStep";
      const isSignedIn = Boolean(authUser && household);
      if (!isLocalKind && !isSignedIn) {
        setPushError("Sign in to Family Sync to turn on notifications on this device.");
        return;
      }
      setPushBusy(true);
      setPushError(null);
      try {
        if (isLocalKind) {
          const turnOn = !pushPrefsRef.current.showCurrentStep;
          if (turnOn) {
            const permission =
              Notification.permission === "default"
                ? await Notification.requestPermission()
                : Notification.permission;
            if (permission !== "granted") {
              setPushError("Allow notifications for Rootines to show the current step.");
              return;
            }
          }
          writeShowCurrentStep(turnOn);
          setPushPrefs({ ...pushPrefsRef.current, showCurrentStep: turnOn });
          if (!isSignedIn || !getConfiguredVapidPublicKey()) return;
        }
        const result = await applyDevicePushToggle(
          pushPrefsRef.current,
          kind,
          {
            subscribe: () => subscribeBrowserPush(getConfiguredVapidPublicKey()),
            unsubscribe: unsubscribeBrowserPush,
            save: savePushSubscription,
            update: async (prefs) => {
              await adapter.updatePushSubscriptionPreferences?.(
                deviceId,
                toServerPushPrefs(prefs)
              );
            },
            remove: async () => {
              await adapter.deletePushSubscription?.(deviceId);
              pushSubscribedRef.current = false;
            }
          },
          pushSubscribedRef.current
        );
        // Show Current Step already works on this device, whatever the server said
        if (isLocalKind) return;
        setPushPrefs(result.prefs);
        if (result.error) setPushError(result.error);
      } catch (err) {
        if (isLocalKind) return;
        setPushError(
          err instanceof Error ? err.message : "Could not update notification settings."
        );
      } finally {
        setPushBusy(false);
      }
    },
    [adapter, authUser, deviceId, household, savePushSubscription]
  );

  const [mediaPlayerOn, setMediaPlayerOn] = useState(readMediaPlayerOn);
  const currentStepMode: CurrentStepMode = mediaPlayerOn
    ? "media"
    : pushPrefs.showCurrentStep
      ? "notification"
      : "off";

  const setCurrentStepMode = useCallback(
    async (mode: CurrentStepMode) => {
      const current = pushPrefsRef.current;
      const show = mode === "notification";
      const media = mode === "media";
      setPushError(null);
      if (show && !current.showCurrentStep) {
        const permission =
          Notification.permission === "default"
            ? await Notification.requestPermission()
            : Notification.permission;
        if (permission !== "granted") {
          setPushError("Allow notifications for Rootines to show the current step.");
          return;
        }
      }
      if (media && !readMediaPlayerOn()) writeHeldStepOvertime(current.stepOvertime);
      writeMediaPlayerOn(media);
      writeShowCurrentStep(show);
      const next = { ...current, showCurrentStep: show };
      pushPrefsRef.current = next;
      setPushPrefs(next);
      setMediaPlayerOn(media);

      if (!authUser || !household) return;
      setPushBusy(true);
      try {
        if (pushSubscribedRef.current) {
          if (isAnyDevicePushOn(next)) {
            await adapter.updatePushSubscriptionPreferences?.(deviceId, toServerPushPrefs(next));
          } else {
            await unsubscribeBrowserPush();
            await adapter.deletePushSubscription?.(deviceId);
            pushSubscribedRef.current = false;
          }
        } else if (show && getConfiguredVapidPublicKey()) {
          const result = await subscribeBrowserPush(getConfiguredVapidPublicKey());
          if (result.keys) await savePushSubscription(result.keys, next);
        }
      } catch (err) {
        // The choice already works on this device; only the server copy failed
        if (!show) {
          setPushError(
            err instanceof Error ? err.message : "Could not update notification settings."
          );
        }
      } finally {
        setPushBusy(false);
      }
    },
    [adapter, authUser, deviceId, household, savePushSubscription]
  );

  const sendTestPushReminder = useCallback(async (): Promise<TestReminderResult> => {
    if (!authUser || !household) {
      return { sent: false, error: "Sign in to Family Sync first." };
    }
    setPushBusy(true);
    setPushError(null);
    try {
      const res = (await adapter.sendTestReminder?.(deviceId)) ?? {
        sent: false,
        error: "Push reminders are not available in this environment."
      };
      if (res.pruned) {
        pushSubscribedRef.current = false;
        setPushPrefs(localPushPrefs());
      }
      if (!res.sent && res.error) {
        setPushError(res.error);
      }
      return res;
    } catch (err) {
      const msg = err instanceof Error ? err.message : "Could not send test reminder.";
      setPushError(msg);
      return { sent: false, error: msg };
    } finally {
      setPushBusy(false);
    }
  }, [adapter, authUser, deviceId, household]);

  const updateParentSettings = useCallback(
    async (patch: Partial<ParentSettings>) => {
      await inSettingsOrder(async () => {
        const next: ParentSettings = {
          ...settingsRef.current,
          ...patch
        };
        await vaultInstance.saveParentSettings(next);
        settingsRef.current = next;
        setParentSettings(next);
      });

      if (
        patch.defaultReminderLeadMinutes !== undefined &&
        isAnyDevicePushOn(pushPrefsRef.current) &&
        authUser &&
        household
      ) {
        void adapter
          .updatePushSubscriptionPreferences?.(deviceId, {
            timezone: detectDeviceTimezone(),
            defaultReminderLeadMinutes: settingsRef.current.defaultReminderLeadMinutes
          })
          .catch(() => {
            // Best-effort preference sync; refreshed again on next app open
          });
      }
    },
    [adapter, authUser, deviceId, household, inSettingsOrder, vaultInstance]
  );

  const createChild = useCallback(
    async (input: CreateChildInput): Promise<ChildProfile> => {
      const current = vaultRef.current;
      const nextSortOrder = Math.min(current.children.length, 20);
      const newChild: ChildProfile = {
        id: createEntityUuid(),
        householdId: householdRef.current?.id ?? current.householdId ?? LOCAL_HOUSEHOLD_ID,
        name: input.name.trim().slice(0, 30) || "Kiddo",
        avatarIconKey: (input.avatarIconKey?.trim() || "star").slice(0, 80),
        colorKey: (input.colorKey?.trim() || "mint").slice(0, 30),
        sortOrder: nextSortOrder,
        onTimeCompletions: 0,
        totalCompletions: 0,
        progressRevision: 0,
        starAdjustmentHistory: [],
        treeIncentiveTitle: "",
        treeIncentiveTargetStars: 20,
        treeGroveHistory: []
      };

      const nextPending = new Set(current.pendingChildUpserts);
      nextPending.add(newChild.id);
      const nextTombstones = { ...current.tombstones };
      delete nextTombstones[CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, newChild.id)];

      await commitVaultSnapshot({
        ...current,
        children: [...current.children, newChild],
        tombstones: nextTombstones,
        pendingChildUpserts: nextPending
      });
      scheduleCloudSync();
      return newChild;
    },
    [commitVaultSnapshot, scheduleCloudSync]
  );

  const updateChild = useCallback(
    async (child: ChildProfile): Promise<void> => {
      const current = vaultRef.current;
      const existing = current.children.find((c) => c.id === child.id);
      const edited: ChildProfile = {
        ...child,
        name: child.name.trim().slice(0, 30) || "Kiddo",
        avatarIconKey: (child.avatarIconKey.trim() || "star").slice(0, 80),
        colorKey: (child.colorKey.trim() || "mint").slice(0, 30)
      };
      const sanitized = existing ? StarLedger.keepChildProgress(edited, existing) : edited;
      const exists = existing !== undefined;
      const nextChildren = exists
        ? current.children.map((c) => (c.id === sanitized.id ? sanitized : c))
        : [...current.children, sanitized];
      const nextPending = new Set(current.pendingChildUpserts);
      nextPending.add(sanitized.id);

      await commitVaultSnapshot({
        ...current,
        children: nextChildren,
        pendingChildUpserts: nextPending
      });
      scheduleCloudSync();
    },
    [commitVaultSnapshot, scheduleCloudSync]
  );

  const reorderChildren = useCallback(
    async (orderedIds: string[]): Promise<void> => {
      const current = vaultRef.current;
      const byId = new Map(current.children.map((c) => [c.id, c]));
      const ordered: ChildProfile[] = [];
      const seen = new Set<string>();

      for (const id of orderedIds) {
        const match = byId.get(id);
        if (match && !seen.has(id)) {
          seen.add(id);
          ordered.push(match);
        }
      }
      for (const child of current.children) {
        if (!seen.has(child.id)) {
          ordered.push(child);
        }
      }

      const nextPending = new Set(current.pendingChildUpserts);
      const reindexed = ordered.map((child, idx) => {
        if (child.sortOrder !== idx) {
          nextPending.add(child.id);
        }
        return { ...child, sortOrder: idx };
      });

      await commitVaultSnapshot({
        ...current,
        children: reindexed,
        pendingChildUpserts: nextPending
      });
      scheduleCloudSync();
    },
    [commitVaultSnapshot, scheduleCloudSync]
  );

  const deleteChild = useCallback(
    async (childId: string): Promise<void> => {
      const current = vaultRef.current;
      if (current.children.length <= 1) {
        throw new Error("At least one child profile is required.");
      }
      if (!current.children.some((c) => c.id === childId)) {
        return;
      }

      const nextPending = new Set(current.pendingChildUpserts);
      nextPending.delete(childId);
      const remaining = current.children
        .filter((c) => c.id !== childId)
        .map((c, idx) => {
          if (c.sortOrder !== idx) {
            nextPending.add(c.id);
            return { ...c, sortOrder: idx };
          }
          return c;
        });

      const nextPendingRoutines = new Set(current.pendingRoutineUpserts);
      const nextRoutines = current.routines.map((routine) => {
        if (!routine.assignedChildIds.includes(childId)) {
          return routine;
        }
        nextPendingRoutines.add(routine.id);
        return {
          ...routine,
          assignedChildIds: routine.assignedChildIds.filter((id) => id !== childId)
        };
      });

      const tombstoneKey = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, childId);
      const nextTombstones = {
        ...current.tombstones,
        [tombstoneKey]: {
          entityType: CloudDeleteEntry.TYPE_CHILD,
          entityId: childId,
          deletedAtEpochMillis: Date.now(),
          deletedByUid: authUserRef.current?.id ?? "",
          pendingCloudSync: true
        }
      };

      await commitVaultSnapshot({
        ...current,
        children: remaining,
        routines: nextRoutines,
        tombstones: nextTombstones,
        pendingChildUpserts: nextPending,
        pendingRoutineUpserts: nextPendingRoutines
      });

      if (liveSessionsRef.current[childId]) {
        const nextSessions = { ...liveSessionsRef.current };
        delete nextSessions[childId];
        liveSessionsRef.current = nextSessions;
        setLiveSessions(nextSessions);
      }

      if (settingsRef.current.selectedChildId === childId) {
        await updateParentSettings({ selectedChildId: remaining[0]?.id ?? null });
      }
      scheduleCloudSync();
    },
    [commitVaultSnapshot, scheduleCloudSync, updateParentSettings]
  );

  /** Server values plus unsent changes, as on screen. */
  const readShown = useCallback(
    () =>
      StarLedger.applyOutbox(
        vaultRef.current.children,
        vaultRef.current.routines,
        outboxRef.current
      ),
    []
  );

  /**
   * The only way stars change. Signed in, the change waits in the outbox for the ledger. Signed
   * out, there is no ledger and it goes straight into this phone's own counters.
   */
  const changeStars = useCallback(
    async (id: string, change: OutboxChange): Promise<OutboxEntry | null> => {
      const scope = activeScopeRef.current;
      const shown = readShown();
      const entry: OutboxEntry = {
        ...change,
        id,
        state: "pending",
        childName: shown.children.find((c) => c.id === change.childId)?.name,
        ...("routineId" in change
          ? { routineTitle: shown.routines.find((r) => r.id === change.routineId)?.title }
          : {})
      };

      if (scope !== "local") {
        if (vaultRef.current.ledger?.settledEntryIds.includes(id)) return null;
        const saved = await outboxInstance.add(scope, entry);
        setUnsentChangesAtRisk(!saved);
        await refreshOutbox(scope);
        return entry;
      }

      const current = vaultRef.current;
      const next = StarLedger.applyOutbox(current.children, current.routines, [entry]);
      const replacesCounts = change.kind === "adjust" || change.kind === "redeem";
      await commitVaultSnapshot({
        ...current,
        children: next.children.map((c) =>
          replacesCounts && c.id === change.childId
            ? { ...c, progressRevision: c.progressRevision + 1 }
            : c
        ),
        routines: next.routines,
        pendingChildUpserts: new Set([...current.pendingChildUpserts, change.childId]),
        pendingRoutineUpserts:
          "routineId" in change
            ? new Set([...current.pendingRoutineUpserts, change.routineId])
            : current.pendingRoutineUpserts
      });
      return entry;
    },
    [commitVaultSnapshot, outboxInstance, readShown, refreshOutbox]
  );

  const requireShownChild = useCallback(
    (childId: string): ChildProfile => {
      const target = readShown().children.find((c) => c.id === childId);
      if (!target) throw new Error("Child profile not found.");
      return target;
    },
    [readShown]
  );

  const adjustChildStars = useCallback(
    async (
      childId: string,
      newOnTime: number,
      newTotal: number,
      reasonKey: string,
      actorName?: string
    ): Promise<ChildProfile> => {
      const target = requireShownChild(childId);
      const safeOnTime = clampInt(newOnTime, 0, StarAdjustmentMath.MAX_STARS);
      const safeTotal = clampInt(newTotal, safeOnTime, StarAdjustmentMath.MAX_STARS);
      await changeStars(`adjust:${createEntityUuid()}`, {
        kind: "adjust",
        childId,
        onTimeDelta: safeOnTime - target.onTimeCompletions,
        totalDelta: safeTotal - target.totalCompletions,
        historyEntry: StarAdjustmentCodec.encode({
          timestampEpochMillis: Date.now(),
          deltaStars: safeOnTime - target.onTimeCompletions,
          resultingStars: safeOnTime,
          reasonKey,
          actorName: actorName ?? authUserRef.current?.displayName ?? "Parent"
        })
      });
      scheduleCloudSync();
      return requireShownChild(childId);
    },
    [changeStars, requireShownChild, scheduleCloudSync]
  );

  const updateChildTreeIncentive = useCallback(
    async (
      childId: string,
      incentiveTitle: string,
      targetStars: number
    ): Promise<ChildProfile> => {
      const current = vaultRef.current;
      const target = current.children.find((c) => c.id === childId);
      if (!target) {
        throw new Error("Child profile not found.");
      }
      const updatedChild: ChildProfile = {
        ...target,
        treeIncentiveTitle: TreeGroveCodec.sanitizeIncentiveTitle(incentiveTitle),
        treeIncentiveTargetStars: TreeGroveCodec.clampTargetStars(targetStars)
      };

      const nextPending = new Set(current.pendingChildUpserts);
      nextPending.add(childId);

      await commitVaultSnapshot({
        ...current,
        children: current.children.map((c) => (c.id === childId ? updatedChild : c)),
        pendingChildUpserts: nextPending
      });
      // An unsent claim would clear the reward it replaced; this one is newer, so keep it
      const scope = activeScopeRef.current;
      for (const entry of outboxRef.current) {
        if (entry.kind !== "redeem" || entry.childId !== childId) continue;
        if (entry.state !== "pending" || entry.keepIncentive) continue;
        await outboxInstance.update(scope, { ...entry, keepIncentive: true });
        await refreshOutbox(scope);
      }
      scheduleCloudSync();
      return requireShownChild(childId);
    },
    [commitVaultSnapshot, outboxInstance, refreshOutbox, requireShownChild, scheduleCloudSync]
  );

  const redeemTreeIncentive = useCallback(
    async (
      childId: string,
      options?: {
        keepIncentive?: boolean;
        rewardTitleOverride?: string;
        actorName?: string;
      }
    ): Promise<ChildProfile> => {
      const target = requireShownChild(childId);
      if (target.onTimeCompletions < 1) {
        throw new Error("Earn at least 1 star before planting a new tree.");
      }

      const now = Date.now();
      const stageId = TreeGrowthEngine.evaluate(
        target.onTimeCompletions,
        target.totalCompletions
      ).stage.id;
      const savedTitle = TreeGroveCodec.sanitizeIncentiveTitle(target.treeIncentiveTitle);
      const rewardTitle =
        TreeGroveCodec.sanitizeIncentiveTitle(options?.rewardTitleOverride ?? savedTitle) ||
        "Grown Tree Reward";

      await changeStars(`redeem:${createEntityUuid()}`, {
        kind: "redeem",
        childId,
        treeNumber: target.treeNumber ?? 1 + (target.treeGroveHistory ?? []).length,
        seenOnTime: target.onTimeCompletions,
        seenTotal: target.totalCompletions,
        keepIncentive: options?.keepIncentive ?? false,
        groveEntry: TreeGroveCodec.encode({
          id: TreeGroveCodec.createEntryId(),
          completedAtEpochMillis: now,
          starsEarned: target.onTimeCompletions,
          targetStars: TreeGroveCodec.clampTargetStars(target.treeIncentiveTargetStars),
          stageId,
          rewardTitle
        }),
        historyEntry: StarAdjustmentCodec.encode({
          timestampEpochMillis: now,
          deltaStars: -target.onTimeCompletions,
          resultingStars: 0,
          reasonKey: StarAdjustmentReason.TREE_RESET,
          actorName: options?.actorName ?? authUserRef.current?.displayName ?? "Parent"
        })
      });
      scheduleCloudSync();
      return requireShownChild(childId);
    },
    [changeStars, requireShownChild, scheduleCloudSync]
  );

  const createRoutine = useCallback(
    async (input: Omit<Routine, "id"> & { id?: string }): Promise<Routine> => {
      const current = vaultRef.current;
      const maxSort = current.routines.reduce(
        (acc, r) => (Number.isFinite(r.sortOrder) && r.sortOrder > acc ? r.sortOrder : acc),
        -1
      );
      const nextRoutine: Routine = {
        ...input,
        id: input.id && input.id.trim().length > 0 ? input.id.trim() : createEntityUuid(),
        householdId: householdRef.current?.id ?? input.householdId ?? LOCAL_HOUSEHOLD_ID,
        createdByUserId: authUserRef.current?.id ?? input.createdByUserId ?? LOCAL_USER_ID,
        sortOrder:
          Number.isFinite(input.sortOrder) && input.sortOrder >= 0
            ? input.sortOrder
            : maxSort + 1
      };
      const nextPending = new Set(current.pendingRoutineUpserts);
      nextPending.add(nextRoutine.id);
      const nextTombstones = { ...current.tombstones };
      delete nextTombstones[CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, nextRoutine.id)];

      await commitVaultSnapshot({
        ...current,
        routines: [...current.routines, nextRoutine],
        tombstones: nextTombstones,
        pendingRoutineUpserts: nextPending
      });
      scheduleCloudSync();
      return nextRoutine;
    },
    [commitVaultSnapshot, scheduleCloudSync]
  );

  const duplicateRoutine = useCallback(
    async (routineId: string): Promise<Routine | null> => {
      const current = vaultRef.current;
      const source = current.routines.find((r) => r.id === routineId);
      if (!source) return null;
      const copyTitle = `${source.title.trim()} (Copy)`.slice(0, 40);
      return createRoutine({
        ...source,
        id: undefined,
        title: copyTitle,
        sortOrder: -1,
        onTimeCompletions: 0,
        totalCompletions: 0,
        lastCompletedOnTime: false,
        childOnTimeCounts: {},
        childTotalCounts: {},
        segments: source.segments.map((seg, idx) => ({
          ...seg,
          segmentId: `seg_${createEntityUuid().replace(/-/g, "").slice(0, 8)}_${idx}`
        }))
      });
    },
    [createRoutine]
  );

  const updateRoutine = useCallback(
    async (routine: Routine): Promise<void> => {
      const current = vaultRef.current;
      const existing = current.routines.find((r) => r.id === routine.id);
      const mergedRoutine = existing
        ? StarLedger.keepRoutineProgress(routine, existing)
        : routine;
      const exists = existing !== undefined;
      const nextRoutines = exists
        ? current.routines.map((r) => (r.id === mergedRoutine.id ? mergedRoutine : r))
        : [...current.routines, mergedRoutine];
      const nextPending = new Set(current.pendingRoutineUpserts);
      nextPending.add(mergedRoutine.id);

      await commitVaultSnapshot({
        ...current,
        routines: nextRoutines,
        pendingRoutineUpserts: nextPending
      });
      scheduleCloudSync();
    },
    [commitVaultSnapshot, scheduleCloudSync]
  );

  const reorderRoutines = useCallback(
    async (orderedIds: string[]): Promise<void> => {
      const current = vaultRef.current;
      const byId = new Map(current.routines.map((r) => [r.id, r]));
      const ordered: Routine[] = [];
      const seen = new Set<string>();

      for (const id of orderedIds) {
        const match = byId.get(id);
        if (match && !seen.has(id)) {
          seen.add(id);
          ordered.push(match);
        }
      }
      for (const routine of current.routines) {
        if (!seen.has(routine.id)) {
          ordered.push(routine);
        }
      }

      const nextPending = new Set(current.pendingRoutineUpserts);
      const reindexed = ordered.map((routine, idx) => {
        if (routine.sortOrder !== idx) {
          nextPending.add(routine.id);
        }
        return { ...routine, sortOrder: idx };
      });

      await commitVaultSnapshot({
        ...current,
        routines: reindexed,
        pendingRoutineUpserts: nextPending
      });
      scheduleCloudSync();
    },
    [commitVaultSnapshot, scheduleCloudSync]
  );

  const recordRoutineCompletion = useCallback(
    async (
      routineId: string,
      finishedOnTime: boolean,
      childId?: string,
      run?: FinishedRun
    ): Promise<void> => {
      const { children, routines } = vaultRef.current;
      const routine = routines.find((r) => r.id === routineId);
      const isSignedIn = activeScopeRef.current !== "local";
      // Deleted on another phone mid-run: the child still earned the star
      if (routine?.oneTime || (!routine && !isSignedIn)) return;
      const finisherId = childId ?? settingsRef.current.selectedChildId ?? children[0]?.id;
      if (!finisherId) return;

      const now = Date.now();
      const runId = run?.runId ?? LiveTimerSyncPolicy.createRunId();
      const scope = activeScopeRef.current;
      const publishing = isSignedIn ? liveSessionQueuesRef.current.get(finisherId) : undefined;
      const saving = changeStars(`run:${runId}`, {
        kind: "run",
        childId: finisherId,
        routineId,
        runId,
        onTime: finishedOnTime,
        startedAtMillis: run?.startedAtMillis ?? now,
        finishedAtMillis: run?.finishedAtMillis ?? now,
        ...(isSignedIn && run?.watched ? { watched: true } : {})
      });

      if (publishing) {
        // Two phones finishing together must agree, so sending waits briefly for the server's
        // result. The star is already saved and on screen.
        const confirming: Promise<void> = (async () => {
          const [entry, result] = await Promise.all([
            saving,
            Promise.race([
              publishing as Promise<LiveSessionPublishResult | undefined>,
              new Promise<undefined>((resolve) => setTimeout(resolve, RUN_CONFIRM_TIMEOUT_MS))
            ])
          ]);
          const server = result?.serverSession;
          if (
            entry?.kind === "run" &&
            server?.runId === runId &&
            server.status === "finished" &&
            server.finishedOnTime !== finishedOnTime
          ) {
            await outboxInstance.update(scope, { ...entry, onTime: server.finishedOnTime });
            await refreshOutbox(scope);
          }
        })()
          .catch(() => {}) // Could not confirm: this phone's own result is sent
          .finally(() => confirmingRunsRef.current.delete(confirming));
        confirmingRunsRef.current.add(confirming);
      }

      await saving;
      scheduleCloudSync();
    },
    [changeStars, outboxInstance, refreshOutbox, scheduleCloudSync]
  );

  const setRunExcused = useCallback(
    async (
      childId: string,
      routineId: string,
      runId: string,
      excused: boolean
    ): Promise<void> => {
      if (activeScopeRef.current === "local") {
        const target = requireShownChild(childId);
        await adjustChildStars(
          childId,
          target.onTimeCompletions + (excused ? 1 : -1),
          target.totalCompletions,
          excused ? StarAdjustmentReason.OUTSIDE_FACTOR : StarAdjustmentReason.CORRECTION
        );
        return;
      }
      await changeStars(`excuse:${createEntityUuid()}`, {
        kind: "excuse",
        childId,
        routineId,
        runId,
        excused
      });
      scheduleCloudSync();
    },
    [adjustChildStars, changeStars, requireShownChild, scheduleCloudSync]
  );

  const resolveHeldEntry = useCallback(
    async (entryId: string, accept: boolean): Promise<void> => {
      const hh = householdRef.current;
      if (!hh) return;
      await adapter.resolveHeldEntry(hh.id, entryId, accept);
      setHeldEntries((prev) => prev.filter((e) => e.id !== entryId));
      await syncNow();
    },
    [adapter, syncNow]
  );

  const dismissOutboxNotice = useCallback(
    async (entryId: string): Promise<void> => {
      const scope = activeScopeRef.current;
      await outboxInstance.remove(scope, [entryId]);
      await refreshOutbox(scope);
    },
    [outboxInstance, refreshOutbox]
  );

  const deleteRoutine = useCallback(
    async (routineId: string): Promise<void> => {
      const current = vaultRef.current;
      const nextPending = new Set(current.pendingRoutineUpserts);
      nextPending.delete(routineId);
      const remaining = current.routines
        .filter((r) => r.id !== routineId)
        .map((r, idx) => {
          if (r.sortOrder !== idx) {
            nextPending.add(r.id);
            return { ...r, sortOrder: idx };
          }
          return r;
        });

      const tombstoneKey = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, routineId);
      const nextTombstones = {
        ...current.tombstones,
        [tombstoneKey]: {
          entityType: CloudDeleteEntry.TYPE_ROUTINE,
          entityId: routineId,
          deletedAtEpochMillis: Date.now(),
          deletedByUid: authUserRef.current?.id ?? "",
          pendingCloudSync: true
        }
      };

      await commitVaultSnapshot({
        ...current,
        routines: remaining,
        tombstones: nextTombstones,
        pendingRoutineUpserts: nextPending
      });
      scheduleCloudSync();
    },
    [commitVaultSnapshot, scheduleCloudSync]
  );

  const saveCustomIcon = useCallback(
    async (icon: CustomSketchIcon): Promise<CustomSketchIcon> => {
      const current = vaultRef.current;
      const normalized: CustomSketchIcon = {
        ...icon,
        id: icon.id.trim() || createEntityUuid(),
        householdId: householdRef.current?.id ?? icon.householdId ?? LOCAL_HOUSEHOLD_ID,
        createdByUserId: authUserRef.current?.id ?? icon.createdByUserId ?? LOCAL_USER_ID,
        label: icon.label.trim().slice(0, 30) || "My Drawing"
      };

      const exists = current.customIcons.some((i) => i.id === normalized.id);
      const nextIcons = exists
        ? current.customIcons.map((i) => (i.id === normalized.id ? normalized : i))
        : [normalized, ...current.customIcons];
      const nextPending = new Set(current.pendingIconUpserts);
      nextPending.add(normalized.id);
      const nextTombstones = { ...current.tombstones };
      delete nextTombstones[CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, normalized.id)];

      await commitVaultSnapshot({
        ...current,
        customIcons: nextIcons,
        tombstones: nextTombstones,
        pendingIconUpserts: nextPending
      });
      scheduleCloudSync();
      return normalized;
    },
    [commitVaultSnapshot, scheduleCloudSync]
  );

  const deleteCustomIcon = useCallback(
    async (iconId: string): Promise<void> => {
      const current = vaultRef.current;
      const remaining = current.customIcons.filter((i) => i.id !== iconId);
      const nextPendingIcons = new Set(current.pendingIconUpserts);
      nextPendingIcons.delete(iconId);

      // Clear dangling sketch_<id> / custom:<id> references across children, routines, and segments
      const nextPendingChildren = new Set(current.pendingChildUpserts);
      const nextChildren = current.children.map((child) => {
        if (extractCustomIconId(child.avatarIconKey) === iconId) {
          nextPendingChildren.add(child.id);
          return { ...child, avatarIconKey: "star" };
        }
        return child;
      });

      const nextPendingRoutines = new Set(current.pendingRoutineUpserts);
      const nextRoutines = current.routines.map((routine) => {
        let changed = false;
        const nextIconKey =
          extractCustomIconId(routine.iconKey) === iconId ? ((changed = true), "") : routine.iconKey;
        const nextSegments = routine.segments.map((seg) => {
          if (extractCustomIconId(seg.iconKey) === iconId) {
            changed = true;
            return { ...seg, iconKey: "star" };
          }
          return seg;
        });
        if (!changed) return routine;
        nextPendingRoutines.add(routine.id);
        return { ...routine, iconKey: nextIconKey, segments: nextSegments };
      });

      const tombstoneKey = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, iconId);
      const nextTombstones = {
        ...current.tombstones,
        [tombstoneKey]: {
          entityType: CloudDeleteEntry.TYPE_ICON,
          entityId: iconId,
          deletedAtEpochMillis: Date.now(),
          deletedByUid: authUserRef.current?.id ?? "",
          pendingCloudSync: true
        }
      };

      await commitVaultSnapshot({
        ...current,
        children: nextChildren,
        routines: nextRoutines,
        customIcons: remaining,
        tombstones: nextTombstones,
        pendingChildUpserts: nextPendingChildren,
        pendingRoutineUpserts: nextPendingRoutines,
        pendingIconUpserts: nextPendingIcons
      });
      scheduleCloudSync();
    },
    [commitVaultSnapshot, scheduleCloudSync]
  );

  const countIconUsages = useCallback(
    (iconId: string): number => {
      const target = iconId.trim();
      if (!target) return 0;
      let count = 0;
      for (const child of vaultState.children) {
        if (extractCustomIconId(child.avatarIconKey) === target) count++;
      }
      for (const routine of vaultState.routines) {
        if (extractCustomIconId(routine.iconKey) === target) count++;
        for (const seg of routine.segments) {
          if (extractCustomIconId(seg.iconKey) === target) count++;
        }
      }
      return count;
    },
    [vaultState.children, vaultState.routines]
  );

  const exportBackupJson = useCallback((): string => {
    const shown = readShown();
    return RoutineBackupCodec.encode(shown.routines, vaultRef.current.customIcons, shown.children);
  }, [readShown]);

  const importBackupJson = useCallback(
    async (json: string): Promise<ImportBackupSummary> => {
      const current = vaultRef.current;
      const targetHouseholdId =
        householdRef.current?.id ?? current.householdId ?? LOCAL_HOUSEHOLD_ID;
      const targetUserId = authUserRef.current?.id ?? LOCAL_USER_ID;

      // With unsent stars included, so a child who only has those is not taken for a placeholder
      const shownChildren = readShown().children;
      const preserveExistingIds = {
        children: new Set(
          shownChildren
            .filter((c) => !BackupMergePlanner.isUntouchedDefaultChild(c))
            .map((c) => c.id)
        ),
        routines: new Set(current.routines.map((r) => r.id)),
        icons: new Set(current.customIcons.map((i) => i.id))
      };

      // Throws on invalid JSON / empty / missing routines / >5MB without mutating vault
      const decoded = RoutineBackupCodec.decodeBundle(json, {
        householdId: targetHouseholdId,
        userId: targetUserId,
        remapLegacyIds: true,
        preserveExistingIds
      });

      const childPlan = BackupMergePlanner.planChildMerge(shownChildren, decoded.bundle);
      const nextPendingChildren = new Set(current.pendingChildUpserts);
      const nextTombstones = { ...current.tombstones };
      for (const removedId of childPlan.childIdsToDelete) {
        nextPendingChildren.delete(removedId);
        const tombstoneKey = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, removedId);
        nextTombstones[tombstoneKey] = {
          entityType: CloudDeleteEntry.TYPE_CHILD,
          entityId: removedId,
          deletedAtEpochMillis: Date.now(),
          deletedByUid: authUserRef.current?.id ?? "",
          pendingCloudSync: true
        };
      }
      for (const c of [...childPlan.childrenToCreate, ...childPlan.childrenToUpdate]) {
        nextPendingChildren.add(c.id);
        delete nextTombstones[CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, c.id)];
      }

      const vaultWithPlannedChildren: CloudVaultSnapshot = {
        ...current,
        children: childPlan.mergedChildren,
        tombstones: nextTombstones,
        pendingChildUpserts: nextPendingChildren
      };

      const merged = NonDestructiveSyncMerger.mergeLocalModeBundle(
        vaultWithPlannedChildren,
        {
          ...decoded.bundle,
          children: childPlan.mergedChildren
        },
        { reviveTombstones: true, preferImportedMetadata: true }
      );

      // In a household the ledger owns the stars: an import may bring them only for new items
      if (activeScopeRef.current !== "local") {
        const existingChildren = new Map(current.children.map((c) => [c.id, c]));
        const existingRoutines = new Map(current.routines.map((r) => [r.id, r]));
        merged.children = merged.children.map((c) => {
          const existing = existingChildren.get(c.id);
          return existing ? StarLedger.keepChildProgress(c, existing) : c;
        });
        merged.routines = merged.routines.map((r) => {
          const existing = existingRoutines.get(r.id);
          return existing ? StarLedger.keepRoutineProgress(r, existing) : r;
        });
      }

      await commitVaultSnapshot(merged);
      if (
        childPlan.childIdsToDelete.length > 0 &&
        (!settingsRef.current.selectedChildId ||
          childPlan.childIdsToDelete.includes(settingsRef.current.selectedChildId))
      ) {
        await updateParentSettings({ selectedChildId: merged.children[0]?.id ?? null });
      }
      scheduleCloudSync();

      const remappedIdsCount =
        Object.keys(decoded.idRemap.children).length +
        Object.keys(decoded.idRemap.routines).length +
        Object.keys(decoded.idRemap.icons).length;

      return {
        childrenImported: childPlan.childrenToCreate.length + childPlan.childrenToUpdate.length,
        routinesImported: decoded.bundle.routines.length,
        iconsImported: decoded.bundle.customIcons.length,
        remappedIdsCount
      };
    },
    [commitVaultSnapshot, readShown, scheduleCloudSync, updateParentSettings]
  );

  const exportCustomIconsJson = useCallback((): string => {
    return RoutineBackupCodec.encodeCustomIconsOnly(vaultRef.current.customIcons);
  }, []);

  const importCustomIconsJson = useCallback(
    async (json: string): Promise<number> => {
      const current = vaultRef.current;
      const decodedIcons = RoutineBackupCodec.decodeCustomIconsOnly(json, {
        householdId: householdRef.current?.id ?? current.householdId ?? LOCAL_HOUSEHOLD_ID,
        userId: authUserRef.current?.id ?? LOCAL_USER_ID,
        remapLegacyIds: true,
        preserveExistingIds: {
          icons: new Set(current.customIcons.map((i) => i.id))
        }
      });

      const existingById = new Map(current.customIcons.map((i) => [i.id, i]));
      const merged = NonDestructiveSyncMerger.mergeLocalModeBundle(
        current,
        {
          children: [],
          routines: [],
          customIcons: decodedIcons
        },
        { reviveTombstones: true, preferImportedMetadata: true }
      );
      await commitVaultSnapshot(merged);
      scheduleCloudSync();

      let changedCount = 0;
      for (const icon of decodedIcons) {
        const prev = existingById.get(icon.id);
        if (!prev || prev.label !== icon.label || prev.strokesData !== icon.strokesData) {
          changedCount++;
        }
      }
      return changedCount;
    },
    [commitVaultSnapshot, scheduleCloudSync]
  );

  const publishLiveSession = useCallback(
    (session: LiveRoutineSession): Promise<LiveSessionPublishResult> => {
      return enqueueLiveSessionOp(session.childId, async () => {
        const prev = liveSessionsRef.current[session.childId];
        const nextSessions = {
          ...liveSessionsRef.current,
          [session.childId]: session
        };
        liveSessionsRef.current = nextSessions;
        setLiveSessions(nextSessions);

        if (!adapter.isConfigured || !authUserRef.current || !householdRef.current) {
          return { applied: true, serverSession: session };
        }

        await calibrateClockIfStale();

        const result = await adapter.publishLiveSessionConflictAware({
          ...session,
          householdId: householdRef.current.id,
          serverClockCalibrated: clockCalibratedRef.current
        });

        if (!result.applied && result.serverSession) {
          const adopt =
            LiveTimerSyncPolicy.shouldDropStaleWriteOnConflict(session, result.serverSession) ||
            LiveTimerSyncPolicy.shouldAdoptRemoteSession(prev, result.serverSession);
          if (adopt) {
            const reconciled = {
              ...liveSessionsRef.current,
              [session.childId]: result.serverSession
            };
            liveSessionsRef.current = reconciled;
            setLiveSessions(reconciled);
          }
        } else if (result.applied && result.serverSession) {
          const reconciled = {
            ...liveSessionsRef.current,
            [session.childId]: result.serverSession
          };
          liveSessionsRef.current = reconciled;
          setLiveSessions(reconciled);
        }

        return result;
      });
    },
    [adapter, calibrateClockIfStale, enqueueLiveSessionOp]
  );

  const clearLiveSession = useCallback(
    (childId: string): Promise<void> => {
      return enqueueLiveSessionOp(childId, async () => {
        const nextSessions = { ...liveSessionsRef.current };
        delete nextSessions[childId];
        liveSessionsRef.current = nextSessions;
        setLiveSessions(nextSessions);

        if (adapter.isConfigured && authUserRef.current && householdRef.current) {
          await adapter.clearLiveSession(householdRef.current.id, childId);
        }
      });
    },
    [adapter, enqueueLiveSessionOp]
  );

  const runSyncDiagnostics = useCallback((): Promise<SyncCheckReport> => {
    return adapter.runDiagnostics(authUserRef.current, householdRef.current?.id ?? null);
  }, [adapter]);

  const signInWithPassword = useCallback(
    async (email: string, password: string) => {
      const user = await adapter.signInWithPassword(email, password);
      authUserRef.current = user;
      setAuthUser(user);
      const hh = await adapter.ensureHousehold(user);
      await activateCloudScope(user, hh, { allowSeedFromLocal: true });
      await syncNow();
    },
    [activateCloudScope, adapter, syncNow]
  );

  const signUpWithPassword = useCallback(
    async (email: string, password: string, displayName?: string) => {
      const user = await adapter.signUpWithPassword(email, password, displayName);
      if (user) {
        authUserRef.current = user;
        setAuthUser(user);
        const hh = await adapter.ensureHousehold(user);
        await activateCloudScope(user, hh, { allowSeedFromLocal: true });
        await syncNow();
      }
    },
    [activateCloudScope, adapter, syncNow]
  );

  const signInWithMagicLink = useCallback(
    async (email: string) => {
      await adapter.signInWithMagicLink(email);
    },
    [adapter]
  );

  const signInWithOAuth = useCallback(
    async (provider: SocialAuthProvider) => {
      await adapter.signInWithOAuth(provider);
    },
    [adapter]
  );

  const signOut = useCallback(async () => {
    explicitlyLeftHouseholdRef.current = false;
    await adapter.signOut();
    authUserRef.current = null;
    setAuthUser(null);
    await resetToLocalScope();
    setSyncStatus((prev) => ({
      ...prev,
      state: "local",
      lastError: null
    }));
  }, [adapter, resetToLocalScope]);

  /** Sends all it can before leaving or switching. Throws if anything is still unsent. */
  const requireEverythingSent = useCallback(async (): Promise<void> => {
    if (!householdRef.current) return;
    let unsent = 0;
    // A sync already under way may have started before the latest change, so allow a few rounds
    for (let round = 0; round < 3; round++) {
      await syncNow();
      unsent = countPendingWrites(vaultRef.current, outboxRef.current);
      if (unsent === 0) return;
    }
    throw new UnsentChangesError(unsent);
  }, [syncNow]);

  const createHousehold = useCallback(
    async (name: string, options?: { leaveUnsent?: boolean }): Promise<Household> => {
      const user = authUserRef.current;
      if (!user) throw new Error("Sign in first to create a family household.");
      if (!options?.leaveUnsent) await requireEverythingSent();
      explicitlyLeftHouseholdRef.current = false;
      const hh = await adapter.createHousehold(user, name);
      await activateCloudScope(user, hh, { allowSeedFromLocal: false });
      await syncNow();
      return hh;
    },
    [activateCloudScope, adapter, requireEverythingSent, syncNow]
  );

  const joinHouseholdByCode = useCallback(
    async (
      joinCode: string,
      displayName?: string,
      options?: { leaveUnsent?: boolean }
    ): Promise<Household> => {
      const user = authUserRef.current;
      if (!user) throw new Error("Sign in first to join a family household.");
      if (!options?.leaveUnsent) await requireEverythingSent();
      explicitlyLeftHouseholdRef.current = false;
      const hh = await adapter.joinHouseholdByCode(user, joinCode, displayName);
      await activateCloudScope(user, hh, { allowSeedFromLocal: false });
      await syncNow();
      return hh;
    },
    [activateCloudScope, adapter, requireEverythingSent, syncNow]
  );

  const regenerateJoinCode = useCallback(async (): Promise<string> => {
    const hh = householdRef.current;
    if (!hh) throw new Error("No active household.");
    const nextCode = await adapter.regenerateJoinCode(hh.id);
    const updated = { ...hh, joinCode: nextCode };
    householdRef.current = updated;
    setHousehold(updated);
    return nextCode;
  }, [adapter]);

  const leaveHousehold = useCallback(
    async (options?: { discardUnsent?: boolean }): Promise<void> => {
      const hh = householdRef.current;
      if (!hh) return;
      const scope = activeScopeRef.current;
      if (!options?.discardUnsent) await requireEverythingSent();
      explicitlyLeftHouseholdRef.current = true;
      await adapter.leaveHousehold(hh.id);
      await outboxInstance.clear(scope);
      await resetToLocalScope();
      setSyncStatus((prev) => ({ ...prev, state: "local", lastError: null }));
    },
    [adapter, outboxInstance, requireEverythingSent, resetToLocalScope]
  );

  const deleteAccountAndCloudData = useCallback(async (): Promise<void> => {
    explicitlyLeftHouseholdRef.current = false;
    if (adapter.isConfigured && authUserRef.current) {
      await adapter.deleteMyAccountData();
      await adapter.signOut();
    }
    await outboxInstance.clear(activeScopeRef.current);
    authUserRef.current = null;
    setAuthUser(null);
    await resetToLocalScope();

    const freshLocal = createSeededSnapshot();
    await commitVaultSnapshot(freshLocal);
    await vaultInstance.markInitialized();
    setSyncStatus((prev) => ({
      ...prev,
      state: "local",
      pendingWriteCount: 0,
      protectedLocalItemCount: 0,
      lastSyncedAtMillis: null,
      lastError: null
    }));
  }, [adapter, commitVaultSnapshot, outboxInstance, resetToLocalScope, vaultInstance]);

  const value =useMemo<RoutineStoreContextValue>(
    () => ({
      isReady,
      householdId: activeHouseholdId,
      household,
      householdMembers,
      authUser,
      children: shown.children,
      routines: shown.routines,
      setRunExcused,
      heldEntries,
      resolveHeldEntry,
      outboxNotices,
      dismissOutboxNotice,
      unsentChangesAtRisk,
      customIcons: vaultState.customIcons,
      liveSessions,
      parentSettings,
      selectedChild,
      syncStatus,
      serverClockOffsetMillis,
      serverClockCalibrated,
      deviceId,
      isSupabaseConfigured: adapter.isConfigured,
      oauthProviders: adapter.oauthProviders,
      updateParentSettings,
      createChild,
      updateChild,
      reorderChildren,
      deleteChild,
      adjustChildStars,
      updateChildTreeIncentive,
      redeemTreeIncentive,
      createRoutine,
      duplicateRoutine,
      updateRoutine,
      reorderRoutines,
      recordRoutineCompletion,
      deleteRoutine,
      saveCustomIcon,
      deleteCustomIcon,
      countIconUsages,
      exportBackupJson,
      importBackupJson,
      exportCustomIconsJson,
      importCustomIconsJson,
      publishLiveSession,
      clearLiveSession,
      syncNow,
      runSyncDiagnostics,
      signInWithPassword,
      signUpWithPassword,
      signInWithMagicLink,
      signInWithOAuth,
      signOut,
      createHousehold,
      joinHouseholdByCode,
      regenerateJoinCode,
      leaveHousehold,
      deleteAccountAndCloudData,
      pushPrefs,
      pushBusy,
      pushError,
      toggleDevicePush,
      currentStepMode,
      setCurrentStepMode,
      sendTestPushReminder
    }),
    [
      isReady,
      activeHouseholdId,
      household,
      householdMembers,
      authUser,
      shown,
      setRunExcused,
      heldEntries,
      resolveHeldEntry,
      outboxNotices,
      dismissOutboxNotice,
      unsentChangesAtRisk,
      vaultState.customIcons,
      liveSessions,
      parentSettings,
      selectedChild,
      syncStatus,
      serverClockOffsetMillis,
      serverClockCalibrated,
      deviceId,
      adapter.isConfigured,
      adapter.oauthProviders,
      updateParentSettings,
      createChild,
      updateChild,
      reorderChildren,
      deleteChild,
      adjustChildStars,
      updateChildTreeIncentive,
      redeemTreeIncentive,
      createRoutine,
      duplicateRoutine,
      updateRoutine,
      reorderRoutines,
      recordRoutineCompletion,
      deleteRoutine,
      saveCustomIcon,
      deleteCustomIcon,
      countIconUsages,
      exportBackupJson,
      importBackupJson,
      exportCustomIconsJson,
      importCustomIconsJson,
      publishLiveSession,
      clearLiveSession,
      syncNow,
      runSyncDiagnostics,
      signInWithPassword,
      signUpWithPassword,
      signInWithMagicLink,
      signInWithOAuth,
      signOut,
      createHousehold,
      joinHouseholdByCode,
      regenerateJoinCode,
      leaveHousehold,
      deleteAccountAndCloudData,
      pushPrefs,
      pushBusy,
      pushError,
      toggleDevicePush,
      currentStepMode,
      setCurrentStepMode,
      sendTestPushReminder
    ]
  );

  return <RoutineStoreContext.Provider value={value}>{treeChildren}</RoutineStoreContext.Provider>;
}

export function useRoutineStore(): RoutineStoreContextValue {
  const ctx = useContext(RoutineStoreContext);
  if (!ctx) {
    throw new Error("useRoutineStore must be used within a RoutineStoreProvider.");
  }
  return ctx;
}
