import type {
  ChildProfile,
  CloudVaultSnapshot,
  CustomSketchIcon,
  LocalTombstone,
  Routine
} from "@rootines/domain";

export const VAULT_DB_NAME = "rootines_vault_v1";
export const VAULT_DB_VERSION = 1;
export const VAULT_STORE_NAME = "kv";

export const VAULT_KEYS = {
  VAULT_SNAPSHOT: "vault_snapshot",
  ACTIVE_TIMER_STATE: "active_timer_state",
  PARENT_SETTINGS: "parent_settings",
  DEVICE_ID: "device_id",
  INITIALIZED_FLAG: "initialized_flag",
  /** Who was signed in, and to which household, so the app can open to it while offline. */
  CLOUD_IDENTITY: "cloud_identity"
} as const;

export type VaultKey = (typeof VAULT_KEYS)[keyof typeof VAULT_KEYS] | string;

export interface ParentSettings {
  requireParentGate: boolean;
  chimesEnabled: boolean;
  defaultReminderLeadMinutes: number;
  selectedChildId: string | null;
  showReorderButtons: boolean;
}

export const DEFAULT_PARENT_SETTINGS: ParentSettings = {
  requireParentGate: true,
  chimesEnabled: true,
  defaultReminderLeadMinutes: 10,
  selectedChildId: null,
  showReorderButtons: false
};

export interface SerializedCloudVaultSnapshot {
  householdId: string;
  children: ChildProfile[];
  routines: Routine[];
  customIcons: CustomSketchIcon[];
  tombstones: Record<string, LocalTombstone>;
  pendingChildUpserts: string[];
  pendingRoutineUpserts: string[];
  pendingIconUpserts: string[];
  updatedAtMillis: number;
  ledger?: CloudVaultSnapshot["ledger"];
}

function serializeVaultSnapshot(snapshot: CloudVaultSnapshot): SerializedCloudVaultSnapshot {
  return {
    householdId: snapshot.householdId,
    children: snapshot.children,
    routines: snapshot.routines,
    customIcons: snapshot.customIcons,
    tombstones: snapshot.tombstones,
    pendingChildUpserts: Array.from(snapshot.pendingChildUpserts),
    pendingRoutineUpserts: Array.from(snapshot.pendingRoutineUpserts),
    pendingIconUpserts: Array.from(snapshot.pendingIconUpserts),
    updatedAtMillis: snapshot.updatedAtMillis,
    ...(snapshot.ledger ? { ledger: snapshot.ledger } : {})
  };
}

function toStringSet(value: unknown): Set<string> {
  if (value instanceof Set) {
    return new Set(Array.from(value).filter((item): item is string => typeof item === "string"));
  }
  if (Array.isArray(value)) {
    return new Set(value.filter((item): item is string => typeof item === "string"));
  }
  return new Set<string>();
}

function deserializeVaultSnapshot(raw: unknown): CloudVaultSnapshot | null {
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) {
    return null;
  }
  const obj = raw as Record<string, unknown>;
  return {
    householdId: typeof obj.householdId === "string" ? obj.householdId : "",
    children: Array.isArray(obj.children) ? (obj.children as ChildProfile[]) : [],
    routines: Array.isArray(obj.routines) ? (obj.routines as Routine[]) : [],
    customIcons: Array.isArray(obj.customIcons) ? (obj.customIcons as CustomSketchIcon[]) : [],
    tombstones:
      typeof obj.tombstones === "object" && obj.tombstones !== null && !Array.isArray(obj.tombstones)
        ? (obj.tombstones as Record<string, LocalTombstone>)
        : {},
    pendingChildUpserts: toStringSet(obj.pendingChildUpserts),
    pendingRoutineUpserts: toStringSet(obj.pendingRoutineUpserts),
    pendingIconUpserts: toStringSet(obj.pendingIconUpserts),
    updatedAtMillis:
      typeof obj.updatedAtMillis === "number" && Number.isFinite(obj.updatedAtMillis)
        ? obj.updatedAtMillis
        : 0,
    ...(typeof obj.ledger === "object" && obj.ledger !== null
      ? {
          ledger: {
            settledEntryIds: Array.from(
              toStringSet((obj.ledger as Record<string, unknown>).settledEntryIds)
            )
          }
        }
      : {})
  };
}

function normalizeParentSettings(raw: unknown): ParentSettings {
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) {
    return { ...DEFAULT_PARENT_SETTINGS };
  }
  const obj = raw as Record<string, unknown>;
  const rawLead =
    typeof obj.defaultReminderLeadMinutes === "number" &&
    Number.isFinite(obj.defaultReminderLeadMinutes)
      ? Math.trunc(obj.defaultReminderLeadMinutes)
      : DEFAULT_PARENT_SETTINGS.defaultReminderLeadMinutes;

  return {
    requireParentGate:
      typeof obj.requireParentGate === "boolean"
        ? obj.requireParentGate
        : DEFAULT_PARENT_SETTINGS.requireParentGate,
    chimesEnabled:
      typeof obj.chimesEnabled === "boolean"
        ? obj.chimesEnabled
        : DEFAULT_PARENT_SETTINGS.chimesEnabled,
    defaultReminderLeadMinutes: Math.min(Math.max(rawLead, 0), 120),
    selectedChildId:
      typeof obj.selectedChildId === "string" && obj.selectedChildId.trim().length > 0
        ? obj.selectedChildId
        : null,
    showReorderButtons:
      typeof obj.showReorderButtons === "boolean"
        ? obj.showReorderButtons
        : DEFAULT_PARENT_SETTINGS.showReorderButtons
  };
}

function generateDeviceId(): string {
  const cryptoObj = globalThis.crypto;
  if (cryptoObj && typeof cryptoObj.randomUUID === "function") {
    return `dev_${cryptoObj.randomUUID().replace(/-/g, "").slice(0, 16)}`;
  }
  if (cryptoObj && typeof cryptoObj.getRandomValues === "function") {
    const bytes = new Uint8Array(8);
    cryptoObj.getRandomValues(bytes);
    const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
    return `dev_${hex}`;
  }
  const fallback = Array.from({ length: 16 }, () => Math.floor(Math.random() * 16).toString(16)).join(
    ""
  );
  return `dev_${fallback}`;
}

function cloneValue<T>(value: T): T {
  try {
    if (typeof structuredClone === "function") {
      return structuredClone(value);
    }
  } catch {
    // Fall through to JSON clone
  }
  try {
    return JSON.parse(JSON.stringify(value)) as T;
  } catch {
    return value;
  }
}

export async function requestPersistentStorage(): Promise<boolean> {
  try {
    const persistFn = globalThis.navigator?.storage?.persist;
    if (typeof persistFn !== "function") return false;
    const granted = await persistFn.call(globalThis.navigator.storage);
    return Boolean(granted);
  } catch {
    return false;
  }
}

/**
 * Local-first vault backed by IndexedDB (`rootines_vault_v1` / `kv`),
 * gracefully falling back to localStorage and then an in-memory Map.
 */
export class IndexedDbVault {
  readonly dbName: string;
  private dbPromise: Promise<IDBDatabase> | null = null;
  private memoryStore = new Map<string, unknown>();
  private deviceIdPromise: Promise<string> | null = null;

  constructor(dbName: string = VAULT_DB_NAME) {
    this.dbName = dbName;
  }

  private storageKey(key: string): string {
    return `${this.dbName}:${key}`;
  }

  private getIndexedDbFactory(): IDBFactory | null {
    try {
      const factory = globalThis.indexedDB;
      return factory && typeof factory.open === "function" ? factory : null;
    } catch {
      return null;
    }
  }

  private openDb(): Promise<IDBDatabase> {
    const factory = this.getIndexedDbFactory();
    if (!factory) {
      return Promise.reject(new Error("IndexedDB unavailable"));
    }
    if (this.dbPromise) {
      return this.dbPromise;
    }
    this.dbPromise = new Promise<IDBDatabase>((resolve, reject) => {
      let settled = false;
      const fail = (err: unknown) => {
        if (!settled) {
          settled = true;
          this.dbPromise = null;
          reject(err);
        }
      };

      try {
        const request = factory.open(this.dbName, VAULT_DB_VERSION);
        request.onupgradeneeded = () => {
          const db = request.result;
          if (!db.objectStoreNames.contains(VAULT_STORE_NAME)) {
            db.createObjectStore(VAULT_STORE_NAME);
          }
        };
        request.onsuccess = () => {
          if (!settled) {
            settled = true;
            const db = request.result;
            db.onversionchange = () => {
              db.close();
              this.dbPromise = null;
            };
            db.onclose = () => {
              this.dbPromise = null;
            };
            resolve(db);
          }
        };
        request.onerror = () => fail(request.error ?? new Error("IndexedDB open failed"));
        request.onblocked = () => fail(new Error("IndexedDB open blocked"));
      } catch (err) {
        fail(err);
      }
    });
    return this.dbPromise;
  }

  private async withIdbRetry<R>(op: (db: IDBDatabase) => Promise<R>): Promise<R> {
    try {
      const db = await this.openDb();
      return await op(db);
    } catch {
      this.dbPromise = null;
      const db = await this.openDb();
      return await op(db);
    }
  }

  private readFromLocalStorage<T>(key: string): { hit: boolean; value: T | null } {
    try {
      if (typeof globalThis.localStorage === "undefined") {
        return { hit: false, value: null };
      }
      const raw = globalThis.localStorage.getItem(this.storageKey(key));
      if (raw === null) {
        return { hit: true, value: null };
      }
      return { hit: true, value: JSON.parse(raw) as T };
    } catch {
      return { hit: false, value: null };
    }
  }

  private writeToLocalStorage<T>(key: string, value: T): boolean {
    try {
      if (typeof globalThis.localStorage === "undefined") {
        return false;
      }
      globalThis.localStorage.setItem(this.storageKey(key), JSON.stringify(value));
      return true;
    } catch {
      return false;
    }
  }

  private removeFromLocalStorage(key: string): void {
    try {
      if (typeof globalThis.localStorage !== "undefined") {
        globalThis.localStorage.removeItem(this.storageKey(key));
      }
    } catch {
      // Ignore storage removal errors in restricted modes
    }
  }

  async get<T>(key: VaultKey): Promise<T | null> {
    if (this.getIndexedDbFactory()) {
      try {
        const result = await this.withIdbRetry(
          (db) =>
            new Promise<T | undefined>((resolve, reject) => {
              const tx = db.transaction(VAULT_STORE_NAME, "readonly");
              const store = tx.objectStore(VAULT_STORE_NAME);
              const req = store.get(key);
              req.onsuccess = () => resolve(req.result as T | undefined);
              req.onerror = () => reject(req.error ?? new Error("IndexedDB get failed"));
            })
        );
        return result === undefined ? null : cloneValue(result);
      } catch {
        // Fall through to localStorage / memory fallback
      }
    }

    const ls = this.readFromLocalStorage<T>(key);
    if (ls.hit && ls.value !== null) {
      return cloneValue(ls.value);
    }

    if (this.memoryStore.has(key)) {
      return cloneValue(this.memoryStore.get(key) as T);
    }

    return null;
  }

  async set<T>(key: VaultKey, value: T): Promise<void> {
    if (this.getIndexedDbFactory()) {
      try {
        await this.withIdbRetry(
          (db) =>
            new Promise<void>((resolve, reject) => {
              const tx = db.transaction(VAULT_STORE_NAME, "readwrite");
              const store = tx.objectStore(VAULT_STORE_NAME);
              const req = store.put(value, key);
              req.onerror = () => reject(req.error ?? new Error("IndexedDB put failed"));
              tx.oncomplete = () => resolve();
              tx.onerror = () => reject(tx.error ?? new Error("IndexedDB transaction failed"));
              tx.onabort = () => reject(tx.error ?? new Error("IndexedDB transaction aborted"));
            })
        );
        // Clear any stale fallback tier copies once IDB succeeds
        this.removeFromLocalStorage(key);
        this.memoryStore.delete(key);
        return;
      } catch {
        // Fall through to localStorage / memory fallback
      }
    }

    const storedInLs = this.writeToLocalStorage(key, value);
    if (storedInLs) {
      this.memoryStore.delete(key);
    } else {
      this.memoryStore.set(key, cloneValue(value));
    }
  }

  async remove(key: VaultKey): Promise<void> {
    if (this.getIndexedDbFactory()) {
      try {
        await this.withIdbRetry(
          (db) =>
            new Promise<void>((resolve, reject) => {
              const tx = db.transaction(VAULT_STORE_NAME, "readwrite");
              const store = tx.objectStore(VAULT_STORE_NAME);
              const req = store.delete(key);
              req.onerror = () => reject(req.error ?? new Error("IndexedDB delete failed"));
              tx.oncomplete = () => resolve();
              tx.onerror = () => reject(tx.error ?? new Error("IndexedDB transaction failed"));
              tx.onabort = () => reject(tx.error ?? new Error("IndexedDB transaction aborted"));
            })
        );
      } catch {
        // Continue clearing fallbacks
      }
    }

    this.removeFromLocalStorage(key);
    this.memoryStore.delete(key);
  }

  async loadVaultSnapshot(): Promise<CloudVaultSnapshot | null> {
    const raw = await this.get<unknown>(VAULT_KEYS.VAULT_SNAPSHOT);
    return deserializeVaultSnapshot(raw);
  }

  async saveVaultSnapshot(snapshot: CloudVaultSnapshot): Promise<void> {
    await this.set(VAULT_KEYS.VAULT_SNAPSHOT, serializeVaultSnapshot(snapshot));
  }

  private scopedSnapshotKey(scopeKey: string): string {
    const clean = scopeKey.trim();
    if (!clean || clean === "local") {
      return VAULT_KEYS.VAULT_SNAPSHOT;
    }
    return `${VAULT_KEYS.VAULT_SNAPSHOT}:${clean}`;
  }

  async loadScopedVaultSnapshot(scopeKey: string): Promise<CloudVaultSnapshot | null> {
    const key = this.scopedSnapshotKey(scopeKey);
    const raw = await this.get<unknown>(key);
    return deserializeVaultSnapshot(raw);
  }

  async saveScopedVaultSnapshot(scopeKey: string, snapshot: CloudVaultSnapshot): Promise<void> {
    const key = this.scopedSnapshotKey(scopeKey);
    await this.set(key, serializeVaultSnapshot(snapshot));
  }

  async clearScopedVaultSnapshot(scopeKey: string): Promise<void> {
    const key = this.scopedSnapshotKey(scopeKey);
    await this.remove(key);
  }

  async loadParentSettings(): Promise<ParentSettings> {
    const raw = await this.get<unknown>(VAULT_KEYS.PARENT_SETTINGS);
    return normalizeParentSettings(raw);
  }

  async saveParentSettings(settings: ParentSettings): Promise<void> {
    await this.set(VAULT_KEYS.PARENT_SETTINGS, normalizeParentSettings(settings));
  }

  async getOrCreateDeviceId(): Promise<string> {
    if (this.deviceIdPromise) {
      return this.deviceIdPromise;
    }
    this.deviceIdPromise = (async () => {
      const existing = await this.get<string>(VAULT_KEYS.DEVICE_ID);
      if (typeof existing === "string" && existing.trim().length > 0) {
        return existing.trim();
      }
      const nextId = generateDeviceId();
      await this.set(VAULT_KEYS.DEVICE_ID, nextId);
      return nextId;
    })();

    try {
      return await this.deviceIdPromise;
    } catch (err) {
      this.deviceIdPromise = null;
      throw err;
    }
  }

  async loadActiveTimerState<T>(): Promise<T | null> {
    return this.get<T>(VAULT_KEYS.ACTIVE_TIMER_STATE);
  }

  async saveActiveTimerState<T>(state: T | null): Promise<void> {
    if (state === null) {
      await this.remove(VAULT_KEYS.ACTIVE_TIMER_STATE);
      return;
    }
    await this.set(VAULT_KEYS.ACTIVE_TIMER_STATE, state);
  }

  async isInitialized(): Promise<boolean> {
    const flag = await this.get<boolean>(VAULT_KEYS.INITIALIZED_FLAG);
    return flag === true;
  }

  async markInitialized(): Promise<void> {
    await this.set(VAULT_KEYS.INITIALIZED_FLAG, true);
  }

  async reset(): Promise<void> {
    this.deviceIdPromise = null;
    this.memoryStore.clear();

    try {
      if (typeof globalThis.localStorage !== "undefined") {
        const prefix = `${this.dbName}:`;
        const keysToDelete: string[] = [];
        for (let i = 0; i < globalThis.localStorage.length; i++) {
          const k = globalThis.localStorage.key(i);
          if (k && k.startsWith(prefix)) keysToDelete.push(k);
        }
        for (const k of keysToDelete) {
          globalThis.localStorage.removeItem(k);
        }
      }
    } catch {
      // Ignore restricted storage errors
    }

    const pendingDb = this.dbPromise;
    this.dbPromise = null;
    if (pendingDb) {
      try {
        const db = await pendingDb;
        db.close();
      } catch {
        // Ignore close errors
      }
    }

    const factory = this.getIndexedDbFactory();
    if (factory && typeof factory.deleteDatabase === "function") {
      await new Promise<void>((resolve) => {
        try {
          const req = factory.deleteDatabase(this.dbName);
          req.onsuccess = () => resolve();
          req.onerror = () => resolve();
          req.onblocked = () => resolve();
        } catch {
          resolve();
        }
      });
    }
  }
}

export const vault = new IndexedDbVault(VAULT_DB_NAME);

export async function resetVaultForTests(): Promise<void> {
  await vault.reset();
}
