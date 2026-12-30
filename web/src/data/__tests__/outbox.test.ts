import "fake-indexeddb/auto";
import { beforeEach, afterEach, describe, expect, it, vi } from "vitest";
import type { OutboxEntry } from "@rootines/domain";
import { Outbox } from "../outbox";

const run = (runId: string, onTime = true): OutboxEntry => ({
  id: `run:${runId}`,
  state: "pending",
  kind: "run",
  childId: "c1",
  routineId: "r1",
  runId,
  onTime,
  startedAtMillis: 1,
  finishedAtMillis: 2
});

let name = 0;
let dbName = "";

describe("Outbox (AC-RL13)", () => {
  beforeEach(() => {
    dbName = `outbox_test_${name++}`;
  });
  afterEach(() => vi.restoreAllMocks());

  it("keeps entries in order across a reopen", async () => {
    const first = new Outbox(dbName);
    for (const id of ["b", "a", "c"]) expect(await first.add("hh", run(id))).toBe(true);
    const ids = (await new Outbox(dbName).list("hh")).map((e) => e.id);
    expect(ids).toEqual(["run:b", "run:a", "run:c"]);
  });

  it("loses nothing when two tabs write at once", async () => {
    const tabs = [new Outbox(dbName), new Outbox(dbName)];
    await Promise.all(Array.from({ length: 20 }, (_, i) => tabs[i % 2]!.add("hh", run(`r${i}`))));
    expect(await new Outbox(dbName).list("hh")).toHaveLength(20);
  });

  it("does not add the same entry twice, and keeps households apart", async () => {
    const outbox = new Outbox(dbName);
    await outbox.add("hh", run("a", true));
    await outbox.add("hh", run("a", false));
    await outbox.add("other", run("b"));
    const list = await outbox.list("hh");
    expect(list).toEqual([run("a", true)]);
    await outbox.clear("hh");
    expect(await outbox.list("hh")).toEqual([]);
    expect(await outbox.list("other")).toHaveLength(1);
  });

  it("updates and removes entries without changing their order", async () => {
    const outbox = new Outbox(dbName);
    for (const id of ["a", "b", "c"]) await outbox.add("hh", run(id));
    await outbox.update("hh", { ...run("b"), state: "refused", error: "gone" });
    await outbox.remove("hh", ["run:a"]);
    expect((await outbox.list("hh")).map((e) => [e.id, e.state])).toEqual([
      ["run:b", "refused"],
      ["run:c", "pending"]
    ]);
  });

  it("keeps the order when an earlier entry could not be saved at first", async () => {
    const outbox = new Outbox(dbName);
    const blocked = vi.spyOn(indexedDB, "open").mockImplementation(() => {
      throw new Error("storage full");
    });
    expect(await outbox.add("hh", run("first"))).toBe(false);
    blocked.mockRestore();
    expect(await outbox.add("hh", run("second"))).toBe(true);
    expect((await outbox.list("hh")).map((e) => e.id)).toEqual(["run:first", "run:second"]);
    // Both are now safe on disk
    expect(await new Outbox(dbName).list("hh")).toHaveLength(2);
  });

  it("reports when the browser cannot save, but still offers the entry for sending", async () => {
    vi.spyOn(indexedDB, "open").mockImplementation(() => {
      throw new Error("storage blocked");
    });
    const outbox = new Outbox(dbName);
    expect(await outbox.add("hh", run("a"))).toBe(false);
    expect(await outbox.list("hh")).toEqual([run("a")]);
    await outbox.remove("hh", ["run:a"]);
    expect(await outbox.list("hh")).toEqual([]);
  });
});
