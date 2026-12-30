import { describe, expect, it, vi } from "vitest";
import type { SupabaseClient } from "@supabase/supabase-js";
import { DefaultRoutines, createDefaultChild, type OutboxEntry } from "@rootines/domain";
import { LedgerRefusedError, createSupabaseAdapter } from "../supabaseAdapter";

const HH = "hh_1";
const PROGRESS_COLUMNS = [
  "on_time_completions",
  "total_completions",
  "progress_revision",
  "star_adjustment_history",
  "tree_grove_history",
  "last_completed_on_time",
  "child_on_time_counts",
  "child_total_counts"
];

function adapterWithRpc(result: { data?: unknown; error?: unknown }) {
  const rpc = vi.fn(async (_name: string, _args: Record<string, unknown>) => ({
    data: result.data ?? null,
    error: result.error ?? null
  }));
  const adapter = createSupabaseAdapter("https://x.supabase.co", "k", {
    client: { rpc } as unknown as SupabaseClient
  });
  return { rpc, adapter };
}

/** Records every table write; an insert reports a conflict when `rowExists`. */
function adapterWithTables(rowExists: boolean) {
  const writes: Array<{ op: string; table: string; row: Record<string, unknown> }> = [];
  const from = (table: string) => ({
    upsert(row: Record<string, unknown>, options: { ignoreDuplicates?: boolean }) {
      expect(options.ignoreDuplicates).toBe(true);
      writes.push({ op: "insert", table, row });
      return { select: async () => ({ data: rowExists ? [] : [{ id: row.id }], error: null }) };
    },
    update(row: Record<string, unknown>) {
      writes.push({ op: "update", table, row });
      const chain = { eq: () => chain, then: (ok: (v: unknown) => void) => ok({ error: null }) };
      return chain;
    }
  });
  const adapter = createSupabaseAdapter("https://x.supabase.co", "k", {
    client: { from } as unknown as SupabaseClient
  });
  return { writes, adapter };
}

const base = { state: "pending" as const, childId: "c1" };
const runEntry: OutboxEntry = {
  ...base,
  id: "run:a",
  kind: "run",
  routineId: "r1",
  runId: "a",
  onTime: true,
  startedAtMillis: 1_000,
  finishedAtMillis: 61_000
};

describe("star ledger adapter", () => {
  it("sends a run corrected to server time and returns the stored state", async () => {
    const { rpc, adapter } = adapterWithRpc({ data: { id: "run:a:1", state: "held" } });
    const state = await adapter.submitOutboxEntry(HH, runEntry, { offsetMillis: 500, calibrated: false });
    expect(state).toBe("held");
    expect(rpc).toHaveBeenCalledWith("record_run", {
      p_household_id: HH,
      p_run_id: "a",
      p_child_id: "c1",
      p_routine_id: "r1",
      p_on_time: true,
      p_started_at: "1970-01-01T00:00:01.500Z",
      p_finished_at: "1970-01-01T00:01:01.500Z",
      p_clock_calibrated: false
    });
  });

  it("maps every other change to its ledger function", async () => {
    const entries: OutboxEntry[] = [
      { ...base, id: "e", kind: "excuse", routineId: "r1", runId: "a", excused: true },
      { ...base, id: "adj", kind: "adjust", onTimeDelta: -2, totalDelta: 0, historyEntry: "h" },
      {
        ...base, id: "rd", kind: "redeem", treeNumber: 3, seenOnTime: 4, seenTotal: 5,
        groveEntry: "g", keepIncentive: true, historyEntry: "h"
      },
      { ...base, id: "lg", kind: "legacy", onTimeDelta: 1, totalDelta: 2, groveEntries: ["g"] }
    ];
    const { rpc, adapter } = adapterWithRpc({ data: { state: "counted" } });
    for (const e of entries) await adapter.submitOutboxEntry(HH, e, { offsetMillis: 0, calibrated: true });
    expect(rpc.mock.calls).toEqual([
      ["set_run_excused", { p_household_id: HH, p_run_id: "a", p_excused: true }],
      ["adjust_stars", {
        p_household_id: HH, p_entry_id: "adj", p_child_id: "c1", p_on_time_delta: -2,
        p_total_delta: 0, p_history_entry: "h"
      }],
      ["redeem_tree", {
        p_household_id: HH, p_entry_id: "rd", p_child_id: "c1", p_tree_number: 3,
        p_seen_on_time: 4, p_seen_total: 5, p_grove_entry: "g", p_keep_incentive: true,
        p_history_entry: "h"
      }],
      ["record_legacy", {
        p_household_id: HH, p_entry_id: "lg", p_child_id: "c1", p_on_time_delta: 1,
        p_total_delta: 2, p_grove_entries: ["g"]
      }]
    ]);
  });

  it("AC-RL10: tells a refusal by the server apart from a connection or session problem", async () => {
    const attempt = (error: unknown) =>
      adapterWithRpc({ error })
        .adapter.submitOutboxEntry(HH, runEntry, { offsetMillis: 0, calibrated: true })
        .then(() => null, (e: unknown) => e);
    for (const code of ["P0001", "P0002", "23514", "22P02"]) {
      expect(await attempt({ code, message: "no" }), code).toBeInstanceOf(LedgerRefusedError);
    }
    for (const code of ["", undefined, "PGRST301", "PGRST202", "42501", "40001", "57014"]) {
      const err = await attempt({ code, message: "later" });
      expect(err, String(code)).toBeInstanceOf(Error);
      expect(err, String(code)).not.toBeInstanceOf(LedgerRefusedError);
    }
  });

  it("AC-RL5: reads everything, with held entries, from one snapshot call", async () => {
    const { rpc, adapter } = adapterWithRpc({
      data: {
        children: [{
          id: "c1", household_id: HH, name: "Maya", avatar_icon_key: "star", color_key: "mint",
          sort_order: 0, on_time_completions: 2, total_completions: 3, progress_revision: 1,
          star_adjustment_history: [], tree_number: 4
        }],
        routines: [], custom_icons: [], delete_register: [], active_sessions: [],
        held: [{
          id: "run:a:0", kind: "run", state: "held", hold_reason: "result_differs", child_id: "c1",
          routine_id: "r1", run_id: "a", on_time: false, on_time_delta: 0, total_delta: 1,
          grove_entries: [], started_at: "2026-12-29T07:00:00+00:00",
          finished_at: "2026-12-29T07:20:00+00:00", recorded_by_name: "Dad",
          created_at: "2026-12-29T07:21:00+00:00"
        }]
      }
    });
    const snapshot = await adapter.pullHouseholdSnapshot(HH);
    expect(rpc).toHaveBeenCalledTimes(1);
    expect(rpc).toHaveBeenCalledWith("get_household_snapshot", { p_household_id: HH });
    expect(snapshot.children[0]).toMatchObject({ onTimeCompletions: 2, treeNumber: 4 });
    expect(snapshot.held).toEqual([{
      id: "run:a:0", kind: "run", reason: "result_differs", childId: "c1", routineId: "r1",
      runId: "a", onTime: false, onTimeDelta: 0, totalDelta: 1, groveEntries: [],
      startedAtMillis: Date.UTC(2026, 11, 29, 7), finishedAtMillis: Date.UTC(2026, 11, 29, 7, 20),
      recordedByName: "Dad", createdAtMillis: Date.UTC(2026, 11, 29, 7, 21)
    }]);
  });

  it("AC-RL6: sends a parent's decision", async () => {
    const { rpc, adapter } = adapterWithRpc({ data: { state: "counted" } });
    await adapter.resolveHeldEntry(HH, "run:a:0", true);
    expect(rpc).toHaveBeenCalledWith("resolve_entry", {
      p_household_id: HH, p_entry_id: "run:a:0", p_accept: true
    });
  });

  it("AC-RL9: never uploads a progress field for an item the server already has", async () => {
    const child = { ...createDefaultChild(HH), onTimeCompletions: 9, totalCompletions: 9 };
    const routine = { ...DefaultRoutines.morningPreschool(HH, "u"), onTimeCompletions: 9, totalCompletions: 9 };
    const { writes, adapter } = adapterWithTables(true);
    await adapter.upsertChild(child);
    await adapter.upsertRoutine(routine);
    expect(writes.map((w) => w.op)).toEqual(["update", "update"]);

    // A "new" item another phone created first must not overwrite its counters either
    await adapter.upsertChild(child, { isNew: true });
    expect(writes.slice(2).map((w) => w.op)).toEqual(["insert", "update"]);

    for (const write of writes.filter((w) => w.op === "update")) {
      expect(Object.keys(write.row).filter((k) => PROGRESS_COLUMNS.includes(k))).toEqual([]);
      expect(write.row).toHaveProperty("sort_order");
    }
  });

  it("sends opening stars once when an item is new to the server", async () => {
    const { writes, adapter } = adapterWithTables(false);
    await adapter.upsertChild({ ...createDefaultChild(HH), onTimeCompletions: 9, totalCompletions: 9 }, { isNew: true });
    expect(writes).toHaveLength(1);
    expect(writes[0]).toMatchObject({ op: "insert", row: { on_time_completions: 9 } });
    expect(writes[0]!.row).not.toHaveProperty("tree_number");
  });
});
