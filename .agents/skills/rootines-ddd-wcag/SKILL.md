---
name: rootines-ddd-wcag
description: >-
  Use when designing, planning, or implementing any user-facing feature or UI
  change in Rootines. Runs the feature workflow in order: mock-up and expert
  review, user approval, product spec, failing tests, implementation,
  verification, and pull request.
---

# Rootines Feature Workflow

Follow these steps in order. `AGENTS.md` holds the project facts and the rules each step must meet; keep them there, not here.

## 1. Mock up and get approval (UI changes only)
1. Find the relevant code and read the live source files.
2. Build the mock-up:
   - Addition to an existing screen: build it from the real app. Run `pnpm build`, write a change file exporting `open(page)`, `change()`, `states` and `apply(state)`, then run `node .agents/skills/rootines-ddd-wcag/capture-mockup.mjs <change.mjs> <output folder>`.
   - New screen: copy [`mockup-template.html`](mockup-template.html) to a scratch folder and fill in the parts marked `EDIT`. Keep its page shell: the mock-up fills the screen on phones and sits in a `360px` frame on desktop.
3. Review the mock-up against every rule in `AGENTS.md` section 2, and fix what fails.
4. Present the mock-up and a recommendation, then **wait for explicit user approval** before editing production UI code.

## 2. Write the spec
1. Create or update `docs/features/<feature>.md` using the structure in `AGENTS.md` section 1.
2. Update `README.md` if user-facing capabilities changed.
3. Commit the docs (`docs: ...`) before writing tests or production code.

## 3. Write failing tests (functional changes only)
Skip for minor edits that don't change behavior, unless one breaks an existing test (`AGENTS.md` section 3).

1. Write tests for each acceptance criterion at the levels listed in `AGENTS.md` section 3.
2. If a synced model changes, also work through the checklist in `AGENTS.md` section 4.
3. Run the tests and confirm they fail for the expected reason.

## 4. Implement and verify
1. Write the minimal clean code that passes every acceptance criterion.
2. Run the verification suite in `AGENTS.md` section 3, building before the browser tests.
3. For UI changes, compare the built app with the approved mock-up in all 4 themes.

## 5. Open the pull request
1. Put what changed, the verified test counts, deploy steps, and any open checks in the description.
2. Close related issues with `Closes #N`.
