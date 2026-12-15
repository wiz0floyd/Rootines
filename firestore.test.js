const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_parent_123";
const BOB_UID = "bob_partner_456";
const EVE_UID = "eve_outsider_789";

const HH_ID = "hh_alice_parent_123";
const JOIN_CODE = "TREE7K";
const CHILD_A = "child_maya";
const CHILD_B = "child_leo";
const ROUTINE_1 = "routine_bedtime";
const ICON_1 = "drw_cookie1";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
}

function validSegment(overrides = {}) {
  return {
    segmentId: "seg_potty_1",
    title: "Potty",
    iconKey: "potty",
    durationSeconds: 180,
    colorKey: "sky",
    flexible: false,
    soundCue: "chime",
    flexUnitCount: 1,
    flexUnitSeconds: 0,
    ...overrides,
  };
}

function validUserProfile(userId, householdId = HH_ID, overrides = {}) {
  const ts = pastDate();
  return {
    userId,
    activeHouseholdId: householdId,
    displayName: "Alice",
    liveSyncEnabled: true,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function validHousehold(ownerId = ALICE_UID, overrides = {}) {
  const ts = pastDate();
  return {
    ownerId,
    name: "Our Family",
    joinCode: JOIN_CODE,
    memberUids: [ownerId],
    memberNames: { [ownerId]: "Alice" },
    proLiveSyncEnabled: true,
    childIds: [],
    routineIds: [],
    iconIds: [],
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function validInvite(householdId = HH_ID, ownerId = ALICE_UID, overrides = {}) {
  const ts = pastDate();
  return {
    householdId,
    ownerId,
    householdName: "Our Family",
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function validChild(householdId = HH_ID, memberUids = [ALICE_UID], overrides = {}) {
  const ts = pastDate();
  return {
    householdId,
    memberUids,
    name: "Maya",
    avatarIconKey: "sprout",
    colorKey: "mint",
    sortOrder: 0,
    onTimeCompletions: 0,
    totalCompletions: 0,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function validHouseholdRoutine(householdId = HH_ID, memberUids = [ALICE_UID], overrides = {}) {
  const ts = pastDate();
  return {
    householdId,
    memberUids,
    userId: ALICE_UID,
    title: "Bedtime Routine",
    themeKey: "twilight",
    targetTimeEnabled: true,
    targetHour: 19,
    targetMinute: 30,
    sortOrder: 0,
    oneTime: false,
    assignedChildIds: [CHILD_A],
    onTimeCompletions: 0,
    totalCompletions: 0,
    lastCompletedOnTime: false,
    childOnTimeCounts: {},
    childTotalCounts: {},
    segments: [validSegment()],
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function validHouseholdIcon(householdId = HH_ID, memberUids = [ALICE_UID], overrides = {}) {
  const ts = pastDate();
  return {
    householdId,
    memberUids,
    userId: ALICE_UID,
    label: "Cookie",
    strokesData: "tangerine|m|0.200,0.300;0.500,0.500",
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function validActiveSession(householdId = HH_ID, memberUids = [ALICE_UID], childId = CHILD_A, overrides = {}) {
  const ts = pastDate();
  const now = Date.now();
  return {
    householdId,
    memberUids,
    childId,
    childName: "Maya",
    routine: {
      id: ROUTINE_1,
      title: "Bedtime Routine",
      themeKey: "twilight",
      oneTime: false,
      targetTimeEnabled: true,
      targetHour: 19,
      targetMinute: 30,
      segments: [validSegment()],
    },
    status: "running",
    currentSegmentIndex: 0,
    currentSegmentActiveItemCount: 1,
    totalMillisInSegment: 180000,
    segmentEndEpochMillis: now + 180000,
    pausedRemainingMillis: 180000,
    pausedOvertimeMillis: 0,
    routineStartEpochMillis: now - 1000,
    totalPausedMillis: 0,
    effectiveTargetEpochMillis: 0,
    completedSegmentIds: [],
    skippedSegmentIds: [],
    savedProgressBySegmentId: {},
    segmentOvertimeMillisById: {},
    finishedOnTime: false,
    hasLiveRoutineChanges: false,
    updatedByDeviceId: "dev_phone_1",
    updatedByName: "Alice",
    revision: 1,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

async function seedHouseholdWithData(aliceDb) {
  const batch = aliceDb.batch();
  const hhRef = aliceDb.collection("households").doc(HH_ID);
  const invRef = aliceDb.collection("householdInvites").doc(JOIN_CODE);
  const childRef = hhRef.collection("children").doc(CHILD_A);
  const routineRef = hhRef.collection("routines").doc(ROUTINE_1);
  const iconRef = hhRef.collection("customIcons").doc(ICON_1);

  batch.set(hhRef, validHousehold(ALICE_UID, {
    childIds: [CHILD_A],
    routineIds: [ROUTINE_1],
    iconIds: [ICON_1],
  }));
  batch.set(invRef, validInvite(HH_ID, ALICE_UID));
  batch.set(childRef, validChild(HH_ID, [ALICE_UID]));
  batch.set(routineRef, validHouseholdRoutine(HH_ID, [ALICE_UID]));
  batch.set(iconRef, validHouseholdIcon(HH_ID, [ALICE_UID]));
  await assertSucceeds(batch.commit());
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users are denied across all collections", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("households").doc(HH_ID).get());
  await assertFails(unauth.collection("householdInvites").doc(JOIN_CODE).get());
  await assertFails(unauth.collection("householdInvites").get());
  await assertFails(unauth.collection("households").doc(HH_ID).collection("routines").get());
  await assertFails(unauth.collection("households").doc(HH_ID).collection("children").get());
  await assertFails(unauth.collection("households").doc(HH_ID).collection("activeSessions").get());
});

test("UserProfile: owner CRUD succeeds; cross-user read/write and list fail", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(alice.collection("users").doc(ALICE_UID).set(validUserProfile(ALICE_UID)));
  await assertSucceeds(alice.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      displayName: "Mom",
      liveSyncEnabled: false,
      updatedAt: pastDate(1000),
    })
  );

  // Cross-user and list denied
  await assertFails(bob.collection("users").doc(ALICE_UID).get());
  await assertFails(alice.collection("users").get());
  // Shadow field denied
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(500),
    })
  );
});

test("Household bootstrap batch, member queries, child/routine updates, and completions succeed", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  await seedHouseholdWithData(alice);

  // Filtered queries matching Kotlin repository (no composite index needed)
  await assertSucceeds(
    alice.collection("households").where("memberUids", "array-contains", ALICE_UID).get()
  );
  await assertSucceeds(
    alice.collection("households").doc(HH_ID).collection("children")
      .where("memberUids", "array-contains", ALICE_UID).get()
  );
  await assertSucceeds(
    alice.collection("households").doc(HH_ID).collection("routines")
      .where("memberUids", "array-contains", ALICE_UID).get()
  );
  await assertSucceeds(
    alice.collection("households").doc(HH_ID).collection("customIcons")
      .where("memberUids", "array-contains", ALICE_UID).get()
  );

  // Unfiltered list queries MUST fail
  await assertFails(alice.collection("households").get());
  await assertFails(alice.collection("households").doc(HH_ID).collection("routines").get());
  await assertFails(alice.collection("householdInvites").get());

  // Increment child tree + routine completion
  await assertSucceeds(
    alice.collection("households").doc(HH_ID).collection("children").doc(CHILD_A).update({
      onTimeCompletions: 1,
      totalCompletions: 1,
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    alice.collection("households").doc(HH_ID).collection("routines").doc(ROUTINE_1).update({
      onTimeCompletions: 1,
      totalCompletions: 1,
      lastCompletedOnTime: true,
      lastCompletedAt: pastDate(1000),
      childOnTimeCounts: { [CHILD_A]: 1 },
      childTotalCounts: { [CHILD_A]: 1 },
      updatedAt: pastDate(1000),
    })
  );
});

test("Household join by 6-char invite code grants instant access to partner, while outsider is blocked", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const eve = testEnv.authenticatedContext(EVE_UID).firestore();

  await seedHouseholdWithData(alice);

  // Before joining, Bob cannot read household, routine, or list household subcollections
  await assertFails(bob.collection("households").doc(HH_ID).get());
  await assertFails(
    bob.collection("households").doc(HH_ID).collection("routines").doc(ROUTINE_1).get()
  );
  await assertFails(
    bob.collection("households").doc(HH_ID).collection("routines")
      .where("memberUids", "array-contains", BOB_UID).get()
  );

  // Bob looks up exact join code (valid)
  const inviteSnap = await assertSucceeds(bob.collection("householdInvites").doc(JOIN_CODE).get());
  if (!inviteSnap.exists || inviteSnap.data().householdId !== HH_ID) {
    throw new Error("Expected valid invite lookup");
  }

  // Bob joins the household by appending ONLY himself
  await assertSucceeds(
    bob.collection("households").doc(HH_ID).update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      updatedAt: pastDate(1000),
    })
  );

  // Bob syncs memberUids on existing child, routine, and icon docs even if Alice is offline
  const hhRef = bob.collection("households").doc(HH_ID);
  await assertSucceeds(
    hhRef.collection("children").doc(CHILD_A).update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: pastDate(900),
    })
  );
  await assertSucceeds(
    hhRef.collection("routines").doc(ROUTINE_1).update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: pastDate(900),
    })
  );
  await assertSucceeds(
    hhRef.collection("customIcons").doc(ICON_1).update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: pastDate(900),
    })
  );

  // Now Bob can read all household data!
  await assertSucceeds(
    hhRef.collection("routines").where("memberUids", "array-contains", BOB_UID).get()
  );

  // Eve (outsider) still cannot read household or routines or tamper with membership
  await assertFails(eve.collection("households").doc(HH_ID).get());
  await assertFails(
    eve.collection("households").doc(HH_ID).collection("routines").doc(ROUTINE_1).get()
  );
  await assertFails(
    eve.collection("households").doc(HH_ID).collection("routines").doc(ROUTINE_1).update({
      memberUids: [ALICE_UID, BOB_UID, EVE_UID],
      updatedAt: pastDate(500),
    })
  );

  // If Alice deletes the invite code, Eve cannot join the household even knowing HH_ID
  await assertSucceeds(alice.collection("householdInvites").doc(JOIN_CODE).delete());
  await assertFails(
    eve.collection("households").doc(HH_ID).update({
      memberUids: [ALICE_UID, BOB_UID, EVE_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob", [EVE_UID]: "Eve" },
      updatedAt: pastDate(400),
    })
  );
});

test("Pro Live Routine Sync: simultaneous sessions per child, cross-caregiver updates, and terminal lock", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const eve = testEnv.authenticatedContext(EVE_UID).firestore();

  await seedHouseholdWithData(alice);
  // Bob joins
  await assertSucceeds(
    bob.collection("households").doc(HH_ID).update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      updatedAt: pastDate(1000),
    })
  );

  const sessions = alice.collection("households").doc(HH_ID).collection("activeSessions");
  const bobSessions = bob.collection("households").doc(HH_ID).collection("activeSessions");

  // Alice starts routine for Maya and Bob starts routine for Leo simultaneously
  await assertSucceeds(
    sessions.doc(CHILD_A).set(validActiveSession(HH_ID, [ALICE_UID, BOB_UID], CHILD_A))
  );
  await assertSucceeds(
    bobSessions.doc(CHILD_B).set(
      validActiveSession(HH_ID, [ALICE_UID, BOB_UID], CHILD_B, {
        childName: "Leo",
        updatedByDeviceId: "dev_tablet_2",
        updatedByName: "Bob",
      })
    )
  );

  // Both caregivers list all active sessions
  await assertSucceeds(
    bobSessions.where("memberUids", "array-contains", BOB_UID).get()
  );

  // Bob pauses Maya's live routine from his tablet
  await assertSucceeds(
    bobSessions.doc(CHILD_A).update({
      status: "paused",
      pausedRemainingMillis: 120000,
      updatedByDeviceId: "dev_tablet_2",
      updatedByName: "Bob",
      revision: 2,
      updatedAt: pastDate(800),
    })
  );

  // Bob finishes Maya's routine
  await assertSucceeds(
    bobSessions.doc(CHILD_A).update({
      status: "finished",
      finishedOnTime: true,
      revision: 3,
      updatedAt: pastDate(700),
    })
  );

  // Terminal state lock: cannot tweak a finished session in place without starting a new run
  await assertFails(
    bobSessions.doc(CHILD_A).update({
      status: "paused",
      revision: 4,
      updatedAt: pastDate(600),
    })
  );

  // Starting a fresh run with a newer routineStartEpochMillis succeeds
  await assertSucceeds(
    bobSessions.doc(CHILD_A).update({
      status: "running",
      routineStartEpochMillis: Date.now() + 5000,
      finishedOnTime: false,
      revision: 4,
      runId: "run_fresh_1",
      watermarkEpochMillis: Date.now() + 5000,
      publishedAtClientEpochMillis: Date.now(),
      serverClockCalibrated: true,
      updatedAt: pastDate(500),
    })
  );

  // AC-LTS8: Regressing watermarkEpochMillis is rejected even if revision increases
  await assertFails(
    bobSessions.doc(CHILD_A).update({
      status: "paused",
      revision: 5,
      watermarkEpochMillis: Date.now() + 1000,
      updatedAt: pastDate(450),
    })
  );

  // Advancing watermarkEpochMillis monotonically succeeds
  const advancedWatermark = Date.now() + 9000;
  await assertSucceeds(
    bobSessions.doc(CHILD_A).update({
      status: "finished",
      finishedOnTime: true,
      revision: 5,
      watermarkEpochMillis: advancedWatermark,
      updatedAt: pastDate(400),
    })
  );

  // Starting a fresh run with a new runId & higher watermark succeeds even if raw routineStartEpochMillis is skewed earlier
  await assertSucceeds(
    bobSessions.doc(CHILD_A).update({
      status: "running",
      routineStartEpochMillis: Date.now() - 30000,
      finishedOnTime: false,
      revision: 6,
      runId: "run_fresh_2",
      watermarkEpochMillis: advancedWatermark + 1000,
      publishedAtClientEpochMillis: Date.now() - 30000,
      serverClockCalibrated: true,
      updatedAt: pastDate(350),
    })
  );

  // Outsider Eve is completely blocked
  await assertFails(
    eve.collection("households").doc(HH_ID).collection("activeSessions").doc(CHILD_A).get()
  );
});

test("Security negative bounds: future timestamp, oversized ID, shadow fields rejected", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  await seedHouseholdWithData(alice);

  const futureTs = new Date(Date.now() + 120000);
  await assertFails(
    alice.collection("households").doc(HH_ID).collection("children").doc("child_future").set(
      validChild(HH_ID, [ALICE_UID], { createdAt: futureTs, updatedAt: futureTs })
    )
  );

  await assertFails(
    alice.collection("households").doc(HH_ID).collection("routines").doc("bad id with spaces").set(
      validHouseholdRoutine(HH_ID, [ALICE_UID])
    )
  );

  await assertFails(
    alice.collection("households").doc(HH_ID).collection("routines").doc("routine_ghost").set(
      validHouseholdRoutine(HH_ID, [ALICE_UID], { ghostField: "injected" })
    )
  );
});

test("AC5.3: Routine iconKey passes validation on create, update, legacy routine, and live session; invalid iconKey is denied", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const eve = testEnv.authenticatedContext(EVE_UID).firestore();
  await seedHouseholdWithData(alice);

  const routines = alice.collection("households").doc(HH_ID).collection("routines");

  // Creating a routine with built-in, emoji, or custom sketch iconKey succeeds
  await assertSucceeds(
    routines.doc("routine_with_icon").set(
      validHouseholdRoutine(HH_ID, [ALICE_UID], {
        title: "Morning Preschool",
        iconKey: "car",
      })
    )
  );
  await assertSucceeds(
    routines.doc("routine_with_emoji").set(
      validHouseholdRoutine(HH_ID, [ALICE_UID], {
        title: "Dino Adventure",
        iconKey: "emoji_🦕",
      })
    )
  );
  await assertSucceeds(
    routines.doc("routine_with_sketch").set(
      validHouseholdRoutine(HH_ID, [ALICE_UID], {
        title: "Drawn Routine",
        iconKey: "sketch_drw_cookie1",
      })
    )
  );

  // Updating an existing routine's iconKey succeeds
  await assertSucceeds(
    routines.doc(ROUTINE_1).update({
      iconKey: "sleep",
      updatedAt: pastDate(500),
    })
  );

  // Backward compatibility: creating a routine without iconKey still succeeds
  await assertSucceeds(
    routines.doc("routine_legacy_no_icon").set(
      validHouseholdRoutine(HH_ID, [ALICE_UID], {
        title: "Legacy No Icon",
      })
    )
  );

  // Invalid iconKey (empty string, >40 chars, non-string) MUST be denied
  await assertFails(
    routines.doc("routine_empty_icon").set(
      validHouseholdRoutine(HH_ID, [ALICE_UID], { iconKey: "" })
    )
  );
  await assertFails(
    routines.doc("routine_long_icon").set(
      validHouseholdRoutine(HH_ID, [ALICE_UID], { iconKey: "a".repeat(41) })
    )
  );
  await assertFails(
    routines.doc("routine_num_icon").set(
      validHouseholdRoutine(HH_ID, [ALICE_UID], { iconKey: 12345 })
    )
  );
  await assertFails(
    routines.doc(ROUTINE_1).update({
      iconKey: "",
      updatedAt: pastDate(400),
    })
  );

  // Live active session with valid routine.iconKey succeeds; invalid routine.iconKey denied
  const sessions = alice.collection("households").doc(HH_ID).collection("activeSessions");
  const validSession = validActiveSession(HH_ID, [ALICE_UID], CHILD_A);
  validSession.routine.iconKey = "sleep";
  await assertSucceeds(sessions.doc(CHILD_A).set(validSession));

  const invalidSession = validActiveSession(HH_ID, [ALICE_UID], CHILD_B);
  invalidSession.routine.iconKey = "x".repeat(41);
  await assertFails(sessions.doc(CHILD_B).set(invalidSession));

  // Outsider cannot write routine with iconKey
  await assertFails(
    eve.collection("households").doc(HH_ID).collection("routines").doc("routine_eve").set(
      validHouseholdRoutine(HH_ID, [ALICE_UID], { iconKey: "star" })
    )
  );
});

test("Child tree progress restore on backup import: monotonic restore succeeds; decreasing or invalid delta denied", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const eve = testEnv.authenticatedContext(EVE_UID).firestore();
  await seedHouseholdWithData(alice);
  const childRef = alice.collection("households").doc(HH_ID).collection("children").doc(CHILD_A);

  // Household member restores child profile + tree progress monotonically (0 -> 14 onTime, 18 total)
  await assertSucceeds(
    childRef.update({
      name: "Maya",
      avatarIconKey: "flower",
      colorKey: "lavender",
      sortOrder: 0,
      onTimeCompletions: 14,
      totalCompletions: 18,
      updatedAt: pastDate(900),
    })
  );

  // Subsequent normal +1 completion still succeeds
  await assertSucceeds(
    childRef.update({
      onTimeCompletions: 15,
      totalCompletions: 19,
      updatedAt: pastDate(800),
    })
  );

  // Decreasing progress is denied
  await assertFails(
    childRef.update({
      onTimeCompletions: 10,
      totalCompletions: 15,
      updatedAt: pastDate(700),
    })
  );

  // Inflating onTime delta faster than total delta is denied (total +1, onTime +2)
  await assertFails(
    childRef.update({
      onTimeCompletions: 17,
      totalCompletions: 20,
      updatedAt: pastDate(600),
    })
  );

  // Outsider cannot restore child progress
  await assertFails(
    eve.collection("households").doc(HH_ID).collection("children").doc(CHILD_A).update({
      onTimeCompletions: 20,
      totalCompletions: 25,
      updatedAt: pastDate(500),
    })
  );
});

test("Non-destructive cloud deletes: direct un-registered deletes fail; atomic Cloud Delete Register deletes succeed", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const eve = testEnv.authenticatedContext(EVE_UID).firestore();
  await seedHouseholdWithData(alice);

  const hhRef = alice.collection("households").doc(HH_ID);
  const childRef = hhRef.collection("children").doc(CHILD_A);
  const routineRef = hhRef.collection("routines").doc(ROUTINE_1);
  const iconRef = hhRef.collection("customIcons").doc(ICON_1);
  const delReg = hhRef.collection("deleteRegister");

  // 1. Direct deletes WITHOUT an explicit deleteRegister tombstone MUST be denied
  await assertFails(childRef.delete());
  await assertFails(routineRef.delete());
  await assertFails(iconRef.delete());

  // 2. Unfiltered list on deleteRegister MUST fail; filtered by memberUids MUST succeed
  await assertFails(delReg.get());
  await assertSucceeds(delReg.where("memberUids", "array-contains", ALICE_UID).get());

  // 3. Invalid deleteRegister payloads (mismatched doc ID or spoofed deletedByUid) MUST fail
  const ts = pastDate(1000);
  await assertFails(
    delReg.doc("routine_wrong_id").set({
      householdId: HH_ID,
      memberUids: [ALICE_UID],
      entityType: "routine",
      entityId: ROUTINE_1,
      deletedByUid: ALICE_UID,
      deletedAtEpochMillis: Date.now(),
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    delReg.doc(`routine_${ROUTINE_1}`).set({
      householdId: HH_ID,
      memberUids: [ALICE_UID],
      entityType: "routine",
      entityId: ROUTINE_1,
      deletedByUid: BOB_UID, // spoofed!
      deletedAtEpochMillis: Date.now(),
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 4. Outsider Eve cannot write to deleteRegister or delete anything
  await assertFails(
    eve.collection("households").doc(HH_ID).collection("deleteRegister").doc(`routine_${ROUTINE_1}`).set({
      householdId: HH_ID,
      memberUids: [ALICE_UID, EVE_UID],
      entityType: "routine",
      entityId: ROUTINE_1,
      deletedByUid: EVE_UID,
      deletedAtEpochMillis: Date.now(),
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // 5. Atomic explicit delete batches (deleteRegister + doc delete) MUST succeed for child, routine, and icon
  const routineDelBatch = alice.batch();
  routineDelBatch.set(delReg.doc(`routine_${ROUTINE_1}`), {
    householdId: HH_ID,
    memberUids: [ALICE_UID],
    entityType: "routine",
    entityId: ROUTINE_1,
    deletedByUid: ALICE_UID,
    deletedAtEpochMillis: Date.now(),
    createdAt: ts,
    updatedAt: ts,
  });
  routineDelBatch.delete(routineRef);
  await assertSucceeds(routineDelBatch.commit());

  const childDelBatch = alice.batch();
  childDelBatch.set(delReg.doc(`child_${CHILD_A}`), {
    householdId: HH_ID,
    memberUids: [ALICE_UID],
    entityType: "child",
    entityId: CHILD_A,
    deletedByUid: ALICE_UID,
    deletedAtEpochMillis: Date.now(),
    createdAt: ts,
    updatedAt: ts,
  });
  childDelBatch.delete(childRef);
  await assertSucceeds(childDelBatch.commit());

  const iconDelBatch = alice.batch();
  iconDelBatch.set(delReg.doc(`icon_${ICON_1}`), {
    householdId: HH_ID,
    memberUids: [ALICE_UID],
    entityType: "icon",
    entityId: ICON_1,
    deletedByUid: ALICE_UID,
    deletedAtEpochMillis: Date.now(),
    createdAt: ts,
    updatedAt: ts,
  });
  iconDelBatch.delete(iconRef);
  await assertSucceeds(iconDelBatch.commit());

  // 6. Outsider cannot delete a tombstone; household member can clear a stale tombstone when reviving an ID
  await assertFails(
    eve.collection("households").doc(HH_ID).collection("deleteRegister").doc(`icon_${ICON_1}`).delete()
  );
  await assertSucceeds(delReg.doc(`icon_${ICON_1}`).delete());
});

test("Monotonic routine progress reconciliation: multi-step increase succeeds; decreasing or invalid delta denied", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  await seedHouseholdWithData(alice);
  const routineRef = alice.collection("households").doc(HH_ID).collection("routines").doc(ROUTINE_1);

  // Reconcile higher offline progress monotonically (0 -> 5 onTime, 7 total)
  await assertSucceeds(
    routineRef.update({
      onTimeCompletions: 5,
      totalCompletions: 7,
      lastCompletedOnTime: true,
      childOnTimeCounts: { [CHILD_A]: 5 },
      childTotalCounts: { [CHILD_A]: 7 },
      updatedAt: pastDate(900),
    })
  );

  // Decreasing routine completions is denied
  await assertFails(
    routineRef.update({
      onTimeCompletions: 3,
      totalCompletions: 5,
      lastCompletedOnTime: true,
      updatedAt: pastDate(800),
    })
  );

  // Inflating onTime faster than total is denied (total +1, onTime +2)
  await assertFails(
    routineRef.update({
      onTimeCompletions: 7,
      totalCompletions: 8,
      lastCompletedOnTime: true,
      updatedAt: pastDate(700),
    })
  );
});

test("Household leave: atomic batch removes departing member cleanly and immediately revokes all subcollection access", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();

  await seedHouseholdWithData(alice);

  const bobHhRef = bob.collection("households").doc(HH_ID);
  const tsJoin = pastDate(4000);
  // Bob joins Alice's household
  await assertSucceeds(
    bobHhRef.update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      updatedAt: tsJoin,
    })
  );

  // Sync memberUids to child, routine, and icon so Bob has full access
  await assertSucceeds(
    bobHhRef.collection("children").doc(CHILD_A).update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: pastDate(3500),
    })
  );
  await assertSucceeds(
    bobHhRef.collection("routines").doc(ROUTINE_1).update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: pastDate(3500),
    })
  );
  await assertSucceeds(
    bobHhRef.collection("customIcons").doc(ICON_1).update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: pastDate(3500),
    })
  );

  // Verify Bob can read before leaving
  await assertSucceeds(bobHhRef.collection("routines").doc(ROUTINE_1).get());

  // Bob leaves atomically in a single batch removing himself from household and subcollections
  const leaveBatch = bob.batch();
  const tsLeave = pastDate(2000);
  leaveBatch.update(bobHhRef, {
    memberUids: [ALICE_UID],
    memberNames: { [ALICE_UID]: "Alice" },
    updatedAt: tsLeave,
  });
  leaveBatch.update(bobHhRef.collection("children").doc(CHILD_A), {
    memberUids: [ALICE_UID],
    updatedAt: tsLeave,
  });
  leaveBatch.update(bobHhRef.collection("routines").doc(ROUTINE_1), {
    memberUids: [ALICE_UID],
    updatedAt: tsLeave,
  });
  // Intentionally leave ICON_1 with stale memberUids to prove live isHouseholdMember check still blocks Bob!
  await assertSucceeds(leaveBatch.commit());

  // Bob is immediately denied get, list, update, and delete on ALL subcollections (even ICON_1 with stale memberUids)
  await assertFails(bobHhRef.get());
  await assertFails(bobHhRef.collection("children").doc(CHILD_A).get());
  await assertFails(bobHhRef.collection("routines").doc(ROUTINE_1).get());
  await assertFails(bobHhRef.collection("customIcons").doc(ICON_1).get());
  await assertFails(
    bobHhRef.collection("customIcons").where("memberUids", "array-contains", BOB_UID).get()
  );
  await assertFails(
    bobHhRef.collection("customIcons").doc(ICON_1).update({
      label: "Stolen",
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(bobHhRef.collection("customIcons").doc(ICON_1).delete());
});

test("Missing subcollection doc get (resource == null) succeeds for household members and fails for outsiders", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const eve = testEnv.authenticatedContext(EVE_UID).firestore();

  await seedHouseholdWithData(alice);

  const aliceHh = alice.collection("households").doc(HH_ID);
  const eveHh = eve.collection("households").doc(HH_ID);

  // Member reading missing docs returns exists === false without PERMISSION_DENIED
  const missingChecks = [
    aliceHh.collection("children").doc("child_missing").get(),
    aliceHh.collection("routines").doc("routine_missing").get(),
    aliceHh.collection("customIcons").doc("icon_missing").get(),
    aliceHh.collection("deleteRegister").doc("routine_missing").get(),
    aliceHh.collection("activeSessions").doc("child_missing").get(),
  ];
  for (const promise of missingChecks) {
    const snap = await assertSucceeds(promise);
    if (snap.exists) {
      throw new Error("Expected missing document snap.exists === false");
    }
  }

  // User reading own not-yet-created personal household hh_{uid} succeeds
  const eveOwnHh = await assertSucceeds(eve.collection("households").doc(`hh_${EVE_UID}`).get());
  if (eveOwnHh.exists) {
    throw new Error("Expected uncreated personal household to not exist yet");
  }

  // Outsider Eve is strictly denied even for missing docs in Alice's household
  await assertFails(eveHh.collection("children").doc("child_missing").get());
  await assertFails(eveHh.collection("routines").doc("routine_missing").get());
  await assertFails(eveHh.collection("customIcons").doc("icon_missing").get());
  await assertFails(eveHh.collection("deleteRegister").doc("routine_missing").get());
  await assertFails(eveHh.collection("activeSessions").doc("child_missing").get());
});

test("DeleteRegister re-delete by newly joined partner atomically repairs memberUids and advances timestamp", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();

  await seedHouseholdWithData(alice);

  const aliceHh = alice.collection("households").doc(HH_ID);
  const delDocId = `routine_${ROUTINE_1}`;
  const firstDeleteMs = Date.now() - 10_000;
  const ts1 = pastDate(5000);

  // Alice deletes ROUTINE_1 while solo (tombstone has memberUids: [ALICE_UID])
  const delBatch1 = alice.batch();
  delBatch1.set(aliceHh.collection("deleteRegister").doc(delDocId), {
    householdId: HH_ID,
    memberUids: [ALICE_UID],
    entityType: "routine",
    entityId: ROUTINE_1,
    deletedByUid: ALICE_UID,
    deletedAtEpochMillis: firstDeleteMs,
    createdAt: ts1,
    updatedAt: ts1,
  });
  delBatch1.delete(aliceHh.collection("routines").doc(ROUTINE_1));
  await assertSucceeds(delBatch1.commit());

  // Bob joins the household and re-creates ROUTINE_1
  const bobHh = bob.collection("households").doc(HH_ID);
  await assertSucceeds(
    bobHh.update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      updatedAt: pastDate(3000),
    })
  );
  await assertSucceeds(
    bobHh.collection("routines").doc(ROUTINE_1).set(
      validHouseholdRoutine(HH_ID, [ALICE_UID, BOB_UID], { userId: BOB_UID })
    )
  );

  // Bob re-deletes ROUTINE_1, updating the existing deleteRegister tombstone and repairing memberUids in one batch
  const delBatch2 = bob.batch();
  delBatch2.update(bobHh.collection("deleteRegister").doc(delDocId), {
    memberUids: [ALICE_UID, BOB_UID],
    deletedByUid: BOB_UID,
    deletedAtEpochMillis: firstDeleteMs + 5000,
    updatedAt: pastDate(1000),
  });
  delBatch2.delete(bobHh.collection("routines").doc(ROUTINE_1));
  await assertSucceeds(delBatch2.commit());

  // Bob can read the updated tombstone
  const snap = await assertSucceeds(bobHh.collection("deleteRegister").doc(delDocId).get());
  if (!snap.exists || snap.data().deletedByUid !== BOB_UID) {
    throw new Error("Expected updated deleteRegister tombstone by Bob");
  }
});

test("Household routine allows valid targetDays and startReminder fields and rejects invalid values", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  await seedHouseholdWithData(alice);

  const routineRef = alice.collection("households").doc(HH_ID).collection("routines").doc(ROUTINE_1);
  await assertSucceeds(
    routineRef.update({
      targetDays: [1, 2, 3, 4, 5],
      startReminderEnabled: true,
      startReminderMinutesBefore: 10,
      updatedAt: pastDate(1000),
    })
  );

  // Reject out-of-range day (> 7)
  await assertFails(
    routineRef.update({
      targetDays: [8],
      updatedAt: pastDate(500),
    })
  );

  // Reject out-of-range lead time (> 120)
  await assertFails(
    routineRef.update({
      startReminderMinutesBefore: 180,
      updatedAt: pastDate(400),
    })
  );
});

test("ChildProfile allows explicit parent star adjustments only when progressRevision strictly increases", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  await seedHouseholdWithData(alice);

  const childRef = alice.collection("households").doc(HH_ID).collection("children").doc(CHILD_A);

  // Normal monotonic increment (late morning: 0 onTime, 1 total)
  await assertSucceeds(
    childRef.update({
      totalCompletions: 1,
      updatedAt: pastDate(3000),
    })
  );

  // Decreasing or excusing without incrementing progressRevision must FAIL
  await assertFails(
    childRef.update({
      onTimeCompletions: 1,
      totalCompletions: 1,
      updatedAt: pastDate(2500),
    })
  );

  // Excusing the late run (+1 star without inflating totalCompletions) WITH progressRevision = 1 SUCCEEDS
  await assertSucceeds(
    childRef.update({
      onTimeCompletions: 1,
      totalCompletions: 1,
      progressRevision: 1,
      starAdjustmentHistory: ["1700000000000|1|1|outside_factor|Alice"],
      updatedAt: pastDate(2000),
    })
  );

  // Decreasing stars (1 -> 0) WITHOUT increasing progressRevision must FAIL
  await assertFails(
    childRef.update({
      onTimeCompletions: 0,
      totalCompletions: 1,
      progressRevision: 1,
      updatedAt: pastDate(1500),
    })
  );

  // Decreasing stars (1 -> 0) or resetting tree (0 / 0) WITH progressRevision = 2 SUCCEEDS
  await assertSucceeds(
    childRef.update({
      onTimeCompletions: 0,
      totalCompletions: 0,
      progressRevision: 2,
      starAdjustmentHistory: [
        "1700000005000|-1|0|tree_reset|Alice",
        "1700000000000|1|1|outside_factor|Alice",
      ],
      updatedAt: pastDate(1000),
    })
  );

  // Invalid invariant (onTimeCompletions > totalCompletions) must FAIL even with higher progressRevision
  await assertFails(
    childRef.update({
      onTimeCompletions: 5,
      totalCompletions: 3,
      progressRevision: 3,
      updatedAt: pastDate(500),
    })
  );
});




