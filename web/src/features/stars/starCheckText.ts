import type { HeldLedgerEntry, OutboxEntry } from "@rootines/domain";

export interface StarCheckText {
  title: string;
  meta?: string;
  body: string;
  accept: string;
  reject: string;
}

const plural = (count: number, one: string) => `${count} ${one}${count === 1 ? "" : "s"}`;

function clock(millis: number): string {
  return new Date(millis).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
}

function day(millis: number, now: number): string {
  const startOfDay = (t: number) => new Date(t).setHours(0, 0, 0, 0);
  const daysAgo = Math.round((startOfDay(now) - startOfDay(millis)) / 86_400_000);
  if (daysAgo === 0) return "Today";
  if (daysAgo === 1) return "Yesterday";
  return new Date(millis).toLocaleDateString([], { month: "short", day: "numeric" });
}

/** Plain words for one held entry: what happened, where it came from, and what each choice does. */
export function describeHeld(
  entry: HeldLedgerEntry,
  childName: string,
  routineTitle: string,
  now: number
): StarCheckText {
  const phone = entry.recordedByName ? `${entry.recordedByName}’s phone` : "another phone";
  const title = `${childName} · ${routineTitle}`;
  const { startedAtMillis: start, finishedAtMillis: finish } = entry;
  const when = start && finish ? `${day(finish, now)}, ${clock(start)}–${clock(finish)} · ` : "";

  switch (entry.reason) {
    case "result_differs": {
      const [here, other] = entry.onTime ? ["on time", "late"] : ["late", "on time"];
      return {
        title,
        meta: `${when}from ${phone}`,
        body: `This run was already recorded as ${other}. ${
          phone[0]!.toUpperCase() + phone.slice(1)
        } says it was ${here}. Using it replaces the ${other} result.`,
        accept: `Use ${here}`,
        reject: `Keep ${other}`
      };
    }
    case "bad_time": {
      const saved = finish
        ? new Date(finish).toLocaleDateString([], { month: "short", day: "numeric", year: "numeric" })
        : "an unknown day";
      return {
        title,
        meta: `Saved as ${saved} · from ${phone}`,
        body: "The clock on that phone looks wrong, so Rootines can’t tell if this run was already counted.",
        accept: "Count it",
        reject: "Discard"
      };
    }
    case "legacy": {
      const { onTimeDelta: stars, totalDelta: runs } = entry;
      const trees = entry.groveEntries.length;
      const sign = (n: number) => (n > 0 ? `+${n}` : `−${-n}`);
      const parts = [
        stars ? `${sign(stars)} ★` : "",
        !stars && runs ? `${sign(runs)} ${Math.abs(runs) === 1 ? "run" : "runs"}` : "",
        trees ? plural(trees, "grown tree") : ""
      ].filter(Boolean);
      return {
        title: `${childName} · stars from one phone`,
        meta: `${parts.join(" · ")} · from ${phone}`,
        body: `These were saved only on ${phone} before the update. ${
          stars < 0 ? `Take them off ${childName}’s tree?` : `Add them to ${childName}’s tree?`
        }`,
        accept: stars > 0 ? `Add ${stars} ★` : stars < 0 ? `Remove ${-stars} ★` : "Add them",
        reject: "Discard"
      };
    }
    case "overlap":
      return {
        title,
        meta: `${when}from ${phone}`,
        body: `Another ${routineTitle} was already counted for the same time. Was this a second run?`,
        accept: "Count it",
        reject: "Discard"
      };
  }
}

/** Why a change from this phone will never count. There is nothing left to decide. */
export function describeNotice(entry: OutboxEntry): { title: string; body: string } {
  const name = entry.childName ?? "This child";
  if (entry.state === "discarded") {
    return {
      title: "That tree was already claimed",
      body: `${name}’s tree was claimed on another phone first. This second claim was dropped, and no stars were lost.`
    };
  }
  const what = {
    run: `the ${entry.routineTitle ?? "routine"} finish`,
    excuse: `the star for ${entry.routineTitle ?? "the routine"}`,
    adjust: "the star correction",
    redeem: "the tree claim",
    legacy: "the stars from this phone"
  }[entry.kind];
  if (/no longer exists/.test(entry.error ?? "")) {
    return {
      title: "A star change couldn’t be saved",
      body: `${name}’s profile was deleted on another phone, so ${what} wasn’t counted.`
    };
  }
  return {
    title: "A star change couldn’t be saved",
    body: `${what[0]!.toUpperCase()}${what.slice(1)} for ${name} wasn’t accepted${
      entry.error ? ` (${entry.error})` : ""
    }.`
  };
}
