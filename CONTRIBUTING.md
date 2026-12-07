# Contributing & Development Workflow

All feature development in **Rootines** follows two strict rules: **Clear & Testable Acceptance Criteria** before starting, and **Test-Driven Development (TDD)** with a committed failing test before any feature implementation begins.

---

## 1. Acceptance Criteria Gate (Definition of Ready)

**A task cannot begin if its acceptance criteria (AC) are not clear and testable.**

Before writing any test or production code, confirm that every criterion:
- Describes concrete, observable behavior (inputs, user actions, and expected outputs or UI state).
- Has an unambiguous pass/fail condition that can be asserted in an automated test.
- Covers key edge cases where applicable.

If any requirement is vague or untestable, pause and clarify the AC before starting work.

### Recommended AC Format

```markdown
### Acceptance Criteria
- **AC1**: Given <initial state>, when <action>, then <verifiable result>.
- **AC2**: Given <edge case>, when <action>, then <verifiable result>.
```

---

## 2. Test-Driven Development (Red → Green → Refactor)

Every feature or behavioral bug fix must follow this exact sequence:

1. **Red — Write & Commit/Snapshot Failing AC Tests First**
   - Write automated test(s) in `app/src/test/` that directly verify each Acceptance Criterion.
   - Run the test suite to confirm the new test(s) **fail for the expected reason** (missing behavior, not a syntax or unrelated setup error).
   - **Commit locally or finish the turn to create a workspace snapshot** (no remote push required) with the failing test(s) before writing any feature implementation code.
     ```text
     test(<scope>): add failing AC tests for <feature>
     ```

2. **Green — Implement the Feature**
   - Write the minimal production code required to satisfy the Acceptance Criteria.
   - Run the full test suite and verify all new and existing tests pass.
     ```text
     feat(<scope>): implement <feature>
     ```

3. **Refactor — Clean Up While Staying Green**
   - Improve readability, structure, and modularity without changing behavior.
   - Re-run the full test suite to guarantee everything remains green.

---

## 3. Testing Stack & Commands

- **Domain, ViewModel & Codec Unit Tests**: JUnit 4 + `kotlinx-coroutines-test` under `app/src/test/java/com/example/`.
- **Android & Compose UI Tests (CUJs)**: Robolectric (`@RunWith(RobolectricTestRunner::class)`, `@Config(sdk = [36])`) with Compose UI testing (`waitForIdle()` and `Modifier.testTag(...)`).
- **Firestore Security Rules**: `firestore.test.js` whenever `firestore.rules` changes.

Run the local unit and Robolectric test suite:

```bash
gradle :app:testDebugUnitTest
```

---

## 4. Feature Checklist

- [ ] Acceptance criteria are clear, unambiguous, and testable.
- [ ] Failing test(s) covering the AC were written, verified failing, and committed before feature code.
- [ ] Feature implementation passes all new AC tests.
- [ ] Full test suite (`gradle :app:testDebugUnitTest`) passes with zero regressions.
