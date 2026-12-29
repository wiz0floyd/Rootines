# Run Log

Status: **Draft — awaiting approval** (acceptance criteria and alert mock-up)

## Overview
Every finished routine is written once to the household's run log. Sending the same finish twice never earns a second star, any phone can join or leave at any time and see the same stars, and two finishes that cannot both be true are shown to a parent instead of being silently merged.

## User Stories
- *As a parent*, I want stars to be the same on every family phone, so that nobody argues with the tree.
- *As a caregiver*, I want to pick up any phone, even one that was off all week, and see the current state.
- *As a parent*, I want to be told when an old offline finish clashes with another, so that I decide what counts.

## Behavior Guide
- **One run, one entry:** Each run has an ID that all phones watching it share. Finishing it on two phones, or retrying after a bad connection, counts once.
- **Offline finishes:** A finish made offline shows right away on that phone, waits there, and is sent when the phone reconnects. Two different runs finished on two offline phones both count.
- **Joining:** A phone that joins or reinstalls reads the current stars and any runs waiting for a decision.
- **Leaving:** Sent runs stay with the household. Leaving or signing out with unsent finishes warns first, because they would be lost.
- **Clashes:** A run is held, and earns nothing yet, when (a) the same child already has a counted run of the same routine whose time overlaps it, or (b) the same run was already counted with a different result (on time or late).
- **Failing loud:** Held runs show an alert on Home of every family phone, with both versions (who, when, on time or late). A grown-up, behind the Parent Gate if it is on, picks **Count it** or **Discard**. The first decision wins and the alert clears everywhere.
- **Upload failures:** A finish the server refuses for any other reason stays on the phone and is reported in the alert area. It is never dropped silently.
- **Not covered:** One-time routines and signed-out use keep today's behavior. Manual star adjustments are unchanged. Stars earned before this feature stay as they are.
- **Older app versions** still write star counters directly, so the guarantees hold once every phone has updated.

## Acceptance Criteria
- **AC-RL1:** Given a counted run, when the same run ID and result is sent again from any phone, then stars do not change.
- **AC-RL2:** Given two offline phones that each finish a different, non-overlapping run, when both reconnect, then both count.
- **AC-RL3:** Given a counted run, when an overlapping run of the same child and routine arrives, then it is held and stars do not change.
- **AC-RL4:** Given a counted run, when the same run ID arrives with a different result, then it is held and stars do not change.
- **AC-RL5:** Given a held run, when any member of the household syncs, then the alert shows both versions.
- **AC-RL6:** Given a held run, when a parent picks Count it or Discard, then stars update at most once, the alert clears on all phones, and a later decision on the same run changes nothing.
- **AC-RL7:** Given unsent finishes, when the parent signs out or leaves the household, then they are warned and must confirm.
- **AC-RL8:** Given a newly joined phone, when it first syncs, then its stars and held runs match the other phones.
