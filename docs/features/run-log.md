# Run Log and Star Ledger

Status: **Approved.** Design and delivery order: [`docs/plans/star-ledger.md`](../plans/star-ledger.md).

## Overview
Every star change is written once to the household's star ledger, and the server adds up the stars. Sending the same finish twice never earns a second star, any phone can join or leave at any time and see the same stars, and two finishes that cannot both be true are shown to a parent instead of being silently merged.

## User Stories
- *As a parent*, I want stars to be the same on every family phone, so that nobody argues with the tree.
- *As a caregiver*, I want to pick up any phone, even one that was off all week, and see the current state.
- *As a parent*, I want to be told when an old offline finish clashes with another, so that I decide what counts.
- *As a parent*, I want to correct stars or claim a tree while offline without erasing stars earned on another phone.

## Behavior Guide
- **One run, one star:** Finishing a run on two phones, watching it on a second phone, or retrying after a bad connection counts once.
- **Offline:** A change made offline shows right away on that phone, waits there, and is sent when the app is opened or reconnects. Two different runs finished on two offline phones both count.
- **Joining:** A phone that joins or reinstalls reads the current stars and anything waiting for a decision.
- **Leaving:** Sent changes stay with the household. Signing out keeps unsent changes for next time. Leaving a household, or switching to another, sends them first and warns if it cannot. After switching anyway, they stay on that phone until it returns to the old household.
- **Clashes:** A run is held, and earns nothing yet, when the same child already has a counted run of the same routine whose time overlaps it, when the same run was already counted with a different result, or when its clock time makes no sense.
- **Stars found on one phone:** After updating or first signing in, stars that existed only on that phone are listed for a parent to accept.
- **Failing loud:** Held items show one card on Home of every family phone, under the child names. **Check stars**, behind the Parent Gate if it is on, lists each item with what happened, which phone it came from, and two choices such as **Count it** or **Discard**. The first decision wins and the card clears everywhere. Deciding needs a connection; without one, the item stays and the app says so.
- **Refused changes:** A change the server refuses stays visible, on the phone that made it, until a parent dismisses it.
- **Full or blocked storage:** If the browser cannot save an unsent star, Home asks the parent to keep the app open until it is sent.
- **Checking for updates:** The bottom of Parents Corner shows the app version, so each phone can be compared.
- **Manual changes:** A Parents Corner adjustment adds or subtracts the difference from what the parent saw, never below zero. A tree claim removes the stars the parent saw; stars that arrive later count toward the new tree. A second claim of the same tree is dropped with a notice.
- **Backup import:** Restores names and settings. It does not change the stars of a child or routine that already exists.
- **Not covered:** Signed-out use keeps today's behavior. There is no run history screen. Changes on a phone that is lost, wiped or cleared before sending are gone.
- **Older app versions** can no longer change stars or star history. The change is refused with "This version of Rootines is out of date. Close and reopen the app to update." Editing names and settings, and adding a new child or routine, still work; an edit sent from a phone whose star totals are behind is refused the same way.

## Acceptance Criteria
- **AC-RL1:** Given a sent run, when it is sent again from any phone, including a watching phone or after a discard, then nothing changes.
- **AC-RL2:** Given offline phones with different, non-overlapping runs, when they reconnect, then all count on child and routine totals, including two children on one routine.
- **AC-RL3:** Given a counted run, when an overlapping run of the same child and routine arrives, then it is held and stars do not change.
- **AC-RL4:** Given a counted run, when the same run arrives with a different result, then it is held. Two online phones finishing together raise no false alert.
- **AC-RL5:** Given a held item, when any member syncs, then they see it.
- **AC-RL6:** Given a held item, when a parent decides, then a different result replaces the counted run, an overlap or found stars are added, and later decisions change nothing.
- **AC-RL7:** Given unsent changes, when the parent signs out they are kept, and when they leave the household they are sent first or the parent is warned.
- **AC-RL8:** Given a newly joined phone, when it first syncs, then its stars and held items match the other phones.
- **AC-RL9:** Given an offline adjustment or tree claim, when it is sent, then no other phone's run is erased; a second claim of the same tree is discarded with a notice.
- **AC-RL10:** Given a change the server refuses, then it stays visible until a parent dismisses it.
- **AC-RL11:** Given lockout is on, when an outdated app writes stars, then it fails with a visible error.
- **AC-RL12:** Given existing data, when the server is upgraded, then no child or routine counter changes.
- **AC-RL13:** Given unsent changes, when the app is closed and reopened offline or two tabs are open, then none are lost; if the browser cannot save them, the parent is told.
- **AC-RL14:** Given a deleted child or routine, when it is restored, then it keeps its counts, once.
- **AC-RL15:** Excusing a star and undoing it can be repeated safely.
- **AC-RL16:** Given a tree claim that included a run later held or replaced, then no hidden star debt remains.
- **AC-RL17:** A change the server has accepted never shows twice on the phone that sent it.
- **AC-RL18:** While old and new apps are both in use, each counter equals its opening balance plus counted entries.
- **AC-RL19:** The phone's existing data is intact after the update and after a rollback.
- **AC-RL20:** A direct write to the ledger by a member is refused.
- **AC-RL21:** Given lockout is on, when a phone edits a name or setting without changing progress, or adds a new child or routine, then it succeeds; a direct change to any progress field, including opening balances and the tree number, is refused.
- **AC-RL22:** Given lockout must be rolled back, when the rollback script runs, then older apps can write stars again and every counter still equals its opening balance plus counted entries.
