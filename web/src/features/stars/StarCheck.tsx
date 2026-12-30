import { useEffect, useRef, useState } from "react";
import type { HeldLedgerEntry } from "@rootines/domain";
import { ModalSheet } from "../../components/ModalSheet";
import { useRoutineStore } from "../../data/routineStore";
import { ParentGateModal } from "../parents/ParentGateModal";
import { describeHeld, describeNotice } from "./starCheckText";
import "../../components/shared.css";
import "./stars.css";

type View = "closed" | "gate" | "sheet";

/**
 * Star changes the ledger cannot settle alone (docs/features/run-log.md): one calm card on Home,
 * and a sheet behind the Parent Gate where a grown-up decides. Renders nothing when all is well.
 */
export function StarCheck() {
  const {
    children,
    routines,
    parentSettings,
    heldEntries,
    outboxNotices,
    unsentChangesAtRisk,
    resolveHeldEntry,
    dismissOutboxNotice
  } = useRoutineStore();
  const [view, setView] = useState<View>("closed");
  const [busyId, setBusyId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [lastChildId, setLastChildId] = useState<string | null>(null);
  const statusRef = useRef<HTMLDivElement | null>(null);

  const waiting = heldEntries.length + outboxNotices.length;
  const nameOf = (childId: string) => children.find((c) => c.id === childId)?.name ?? "Your child";
  const lastChild = children.find((c) => c.id === lastChildId);
  const isSaving = [...heldEntries, ...outboxNotices].some((e) => e.id === busyId);

  // The tapped button disappears with its item, so move focus to what changed
  const previousWaiting = useRef(waiting);
  useEffect(() => {
    if (view === "sheet" && waiting < previousWaiting.current) statusRef.current?.focus();
    previousWaiting.current = waiting;
  }, [view, waiting]);

  const decide = async (id: string, childId: string, save: () => Promise<void>) => {
    if (busyId) return;
    setBusyId(id);
    setError(null);
    setLastChildId(childId);
    try {
      await save();
    } catch {
      setLastChildId(null);
      setError("Couldn’t save your choice. Check your connection and try again.");
    } finally {
      setBusyId(null);
    }
  };

  const close = () => {
    setView("closed");
    setError(null);
    setLastChildId(null);
  };

  const only: HeldLedgerEntry | undefined = waiting === 1 ? heldEntries[0] : undefined;
  const cardTitle =
    heldEntries.length === 0
      ? "A note for a grown-up"
      : only?.kind === "run"
        ? "1 finish needs a grown-up"
        : `${waiting} ${waiting === 1 ? "thing needs" : "things need"} a grown-up`;
  const cardBody =
    heldEntries.length === 0
      ? "A star change from this phone couldn’t be kept."
      : only?.kind === "run"
        ? `${nameOf(only.childId)}’s stars are safe. One finish isn’t counted yet.`
        : waiting === 1
          ? "Your stars are safe. This isn’t counted yet."
          : "Your stars are safe. These aren’t counted yet.";

  return (
    <>
      {unsentChangesAtRisk ? (
        <section className="star-check-card" aria-label="Unsent stars">
          <span className="star-check-star" aria-hidden="true">
            ★
          </span>
          <div className="star-check-text">
            <h2 className="star-check-title">Keep Rootines open</h2>
            <p className="card-copy">
              This browser can’t store your newest stars. They will be sent as soon as you’re online.
            </p>
          </div>
        </section>
      ) : null}

      {waiting > 0 ? (
        <section className="star-check-card" aria-label="Stars to check" data-testid="star-check-card">
          <span className="star-check-star" aria-hidden="true">
            ★
          </span>
          <div className="star-check-text">
            <h2 className="star-check-title">{cardTitle}</h2>
            <p className="card-copy">{cardBody}</p>
          </div>
          <button
            type="button"
            className="secondary-button star-check-open"
            onClick={() => setView(parentSettings.requireParentGate ? "gate" : "sheet")}
          >
            Check stars
          </button>
        </section>
      ) : null}

      <ParentGateModal
        isOpen={view === "gate"}
        description="Solve this quick math check to review stars."
        onClose={close}
        onPassed={() => setView("sheet")}
      />

      <ModalSheet
        isOpen={view === "sheet"}
        title="Check stars"
        onClose={close}
        testId="star-check-sheet"
      >
        <div ref={statusRef} className="star-check-status" role="status" tabIndex={-1}>
          {waiting === 0 ? (
            <div className="inline-alert inline-alert--success">
              <span aria-hidden="true">✓</span>
              <span>
                {`All checked.${
                  lastChild ? ` ${lastChild.name} has ${lastChild.onTimeCompletions} ★.` : ""
                }`}
              </span>
            </div>
          ) : lastChildId ? (
            <p className="card-copy">
              {isSaving ? "Saving…" : `Saved. ${waiting} left to check.`}
            </p>
          ) : null}
        </div>

        {error ? (
          <div className="inline-alert inline-alert--error" role="alert">
            <span aria-hidden="true">!</span>
            <span>{error}</span>
          </div>
        ) : null}

        {heldEntries.map((entry) => {
          const text = describeHeld(
            entry,
            nameOf(entry.childId),
            routines.find((r) => r.id === entry.routineId)?.title ?? "Deleted routine",
            Date.now()
          );
          const choose = (accept: boolean) =>
            void decide(entry.id, entry.childId, () => resolveHeldEntry(entry.id, accept));
          return (
            <article key={entry.id} className="star-check-item">
              <h3 className="star-check-title">{text.title}</h3>
              <p className="star-check-meta">{text.meta}</p>
              <p className="card-copy">{text.body}</p>
              <div className="star-check-actions">
                <button
                  type="button"
                  className="primary-button"
                  disabled={busyId !== null}
                  onClick={() => choose(true)}
                >
                  {text.accept}
                  <span className="visually-hidden">: {text.title}</span>
                </button>
                <button
                  type="button"
                  className="secondary-button"
                  disabled={busyId !== null}
                  onClick={() => choose(false)}
                >
                  {text.reject}
                  <span className="visually-hidden">: {text.title}</span>
                </button>
              </div>
            </article>
          );
        })}

        {outboxNotices.map((entry) => {
          const text = describeNotice(entry);
          return (
            <article key={entry.id} className="star-check-item">
              <h3 className="star-check-title">{text.title}</h3>
              <p className="card-copy">{text.body}</p>
              <div className="star-check-actions">
                <button
                  type="button"
                  className="secondary-button"
                  disabled={busyId !== null}
                  onClick={() =>
                    void decide(entry.id, entry.childId, () => dismissOutboxNotice(entry.id))
                  }
                >
                  OK, got it
                  <span className="visually-hidden">: {text.title}</span>
                </button>
              </div>
            </article>
          );
        })}

        {waiting === 0 ? (
          <button type="button" className="primary-button" onClick={close}>
            Back to Home
          </button>
        ) : null}
      </ModalSheet>
    </>
  );
}
