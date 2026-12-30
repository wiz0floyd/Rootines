import type { OutboxEntry } from "@rootines/domain";

export const OUTBOX_DB_NAME = "rootines_outbox_v1";
const STORE = "entries";
const BY_ORDER = "by_scope_seq";

interface OutboxRecord {
  scope: string;
  id: string;
  seq: number;
  entry: OutboxEntry;
}

function requestResult<T>(request: IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error("Outbox request failed"));
  });
}

/**
 * Star changes this phone has not sent yet, per signed-in household (docs/plans/star-ledger.md).
 *
 * Kept in its own database so the vault never needs a version upgrade. Unlike the vault, a failed
 * save is reported instead of hidden: the entry then lives in memory only, until sent.
 */
export class Outbox {
  private dbPromise: Promise<IDBDatabase> | null = null;
  private unsaved = new Map<string, OutboxEntry[]>();

  constructor(readonly dbName: string = OUTBOX_DB_NAME) {}

  private open(): Promise<IDBDatabase> {
    this.dbPromise ??= new Promise<IDBDatabase>((resolve, reject) => {
      const request = globalThis.indexedDB.open(this.dbName, 1);
      request.onupgradeneeded = () => {
        const store = request.result.createObjectStore(STORE, { keyPath: ["scope", "id"] });
        store.createIndex(BY_ORDER, ["scope", "seq"]);
      };
      request.onsuccess = () => {
        const db = request.result;
        const forget = () => {
          this.dbPromise = null;
        };
        db.onversionchange = () => {
          db.close();
          forget();
        };
        db.onclose = forget;
        resolve(db);
      };
      request.onerror = () => reject(request.error ?? new Error("Outbox could not be opened"));
      request.onblocked = () => reject(new Error("Outbox is blocked by another tab"));
    }).catch((err) => {
      this.dbPromise = null;
      throw err;
    });
    return this.dbPromise;
  }

  private async transact<T>(
    mode: IDBTransactionMode,
    work: (store: IDBObjectStore) => Promise<T>
  ): Promise<T> {
    const db = await this.open();
    const tx = db.transaction(STORE, mode);
    const done = new Promise<void>((resolve, reject) => {
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error ?? new Error("Outbox write failed"));
      tx.onabort = () => reject(tx.error ?? new Error("Outbox write aborted"));
    });
    const [result] = await Promise.all([work(tx.objectStore(STORE)), done]);
    return result;
  }

  private scopeRange(scope: string): IDBKeyRange {
    return IDBKeyRange.bound([scope, 0], [scope, Number.MAX_SAFE_INTEGER]);
  }

  /**
   * Adds an entry unless its ID is already there, along with any earlier ones that could not be
   * saved, so the order holds. Resolves false if the browser still cannot save them.
   */
  async add(scope: string, entry: OutboxEntry): Promise<boolean> {
    const memory = this.unsaved.get(scope) ?? [];
    const unsaved = memory.some((e) => e.id === entry.id) ? memory : [...memory, entry];
    this.unsaved.set(scope, unsaved);
    try {
      await this.transact("readwrite", async (store) => {
        const last = await requestResult(
          store.index(BY_ORDER).openCursor(this.scopeRange(scope), "prev")
        );
        let seq = (last?.value as OutboxRecord | undefined)?.seq ?? 0;
        for (const item of unsaved) {
          if (await requestResult(store.get([scope, item.id]))) continue;
          seq += 1;
          await requestResult(
            store.put({ scope, id: item.id, seq, entry: item } satisfies OutboxRecord)
          );
        }
      });
      const saved = new Set(unsaved.map((e) => e.id));
      this.unsaved.set(
        scope,
        (this.unsaved.get(scope) ?? []).filter((e) => !saved.has(e.id))
      );
      return true;
    } catch {
      return false;
    }
  }

  /** Everything for this household, oldest first. */
  async list(scope: string): Promise<OutboxEntry[]> {
    const memory = this.unsaved.get(scope) ?? [];
    try {
      const records = (await this.transact("readonly", (store) =>
        requestResult(store.index(BY_ORDER).getAll(this.scopeRange(scope)))
      )) as OutboxRecord[];
      // An entry is in both places only while it is being saved
      const stored = new Set(records.map((r) => r.id));
      return [...records.map((r) => r.entry), ...memory.filter((e) => !stored.has(e.id))];
    } catch {
      return [...memory];
    }
  }

  async update(scope: string, entry: OutboxEntry): Promise<void> {
    const memory = this.unsaved.get(scope);
    if (memory?.some((e) => e.id === entry.id)) {
      this.unsaved.set(scope, memory.map((e) => (e.id === entry.id ? entry : e)));
      return;
    }
    await this.transact("readwrite", async (store) => {
      const existing = (await requestResult(store.get([scope, entry.id]))) as
        | OutboxRecord
        | undefined;
      if (existing) await requestResult(store.put({ ...existing, entry }));
    });
  }

  async remove(scope: string, ids: readonly string[]): Promise<void> {
    if (ids.length === 0) return;
    const memory = this.unsaved.get(scope);
    if (memory) this.unsaved.set(scope, memory.filter((e) => !ids.includes(e.id)));
    try {
      await this.transact("readwrite", async (store) => {
        await Promise.all(ids.map((id) => requestResult(store.delete([scope, id]))));
      });
    } catch {
      // Sending again is harmless, and the vault remembers which entries it already includes
    }
  }

  async clear(scope: string): Promise<void> {
    await this.remove(scope, (await this.list(scope)).map((e) => e.id));
  }

  /** One tab at a time sends and re-reads, so no tab counts another's change twice. */
  withLock<T>(scope: string, work: () => Promise<T>): Promise<T> {
    const locks = globalThis.navigator?.locks;
    return locks ? locks.request(`${this.dbName}:${scope}`, work) as Promise<T> : work();
  }

  async reset(): Promise<void> {
    this.unsaved.clear();
    const open = this.dbPromise;
    this.dbPromise = null;
    (await open?.catch(() => null))?.close();
    await new Promise<void>((resolve) => {
      const request = globalThis.indexedDB.deleteDatabase(this.dbName);
      request.onsuccess = request.onerror = request.onblocked = () => resolve();
    });
  }
}

export const outbox = new Outbox();
