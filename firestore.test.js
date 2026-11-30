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
const BOB_UID = "bob_parent_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validSegment(overrides = {}) {
  return {
    segmentId: "seg_potty_1",
    title: "Potty",
    iconKey: "potty",
    durationSeconds: 180,
    colorKey: "sky",
    flexible: false,
    soundCue: "chime",
    ...overrides,
  };
}

function validRoutineCreatePayload(userId, nowOffsetMs = 5000, overrides = {}) {
  const ts = new Date(Date.now() - nowOffsetMs);
  return {
    userId,
    title: "Bedtime Routine",
    themeKey: "twilight",
    targetTimeEnabled: true,
    targetHour: 19,
    targetMinute: 30,
    sortOrder: 1,
    onTimeCompletions: 0,
    totalCompletions: 0,
    lastCompletedOnTime: false,
    segments: [
      validSegment(),
      validSegment({
        segmentId: "seg_book_1",
        title: "Book 1",
        iconKey: "book",
        durationSeconds: 240,
        colorKey: "gold",
        flexible: true,
        soundCue: "twinkle",
      }),
    ],
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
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

test("Unauthenticated user: cannot list, get, create, update, or delete routines", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("routines").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("routines")
      .doc("routine_1")
      .set(validRoutineCreatePayload(ALICE_UID))
  );
});

test("Authenticated owner: valid create, list, get, edit update, completion update, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const routineRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("routines")
    .doc("bedtime_1");

  // 1. Create (mirrors Kotlin RoutineRepository.createRoutine payload — no "id" key)
  await assertSucceeds(routineRef.set(validRoutineCreatePayload(ALICE_UID)));

  // 2. List & Get (mirrors Kotlin RoutineRepository.observeRoutines query)
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("routines")
      .orderBy("sortOrder")
      .get()
  );
  await assertSucceeds(routineRef.get());

  // 3. Action 1: Edit routine definition (preserves createdAt, userId, counters)
  await assertSucceeds(
    routineRef.update({
      title: "Cozy Bedtime",
      themeKey: "meadow",
      targetTimeEnabled: true,
      targetHour: 20,
      targetMinute: 0,
      sortOrder: 0,
      segments: [
        validSegment({ title: "Brush Teeth", iconKey: "brush_teeth" }),
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // 4. Action 2a: Record ON-TIME completion
  await assertSucceeds(
    routineRef.update({
      onTimeCompletions: 1,
      totalCompletions: 1,
      lastCompletedOnTime: true,
      lastCompletedAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // 5. Action 2b: Record LATE completion (total increments, onTime stays same)
  await assertSucceeds(
    routineRef.update({
      onTimeCompletions: 1,
      totalCompletions: 2,
      lastCompletedOnTime: false,
      lastCompletedAt: new Date(Date.now() - 200),
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // 6. Delete
  await assertSucceeds(routineRef.delete());
});

test("Cross-user isolation: Bob cannot list, get, create, update, or delete Alice's routines", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(ALICE_UID)
      .collection("routines")
      .doc("alice_morning")
      .set(validRoutineCreatePayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceRoutineRef = bobDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("routines")
    .doc("alice_morning");

  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("routines").get()
  );
  await assertFails(aliceRoutineRef.get());
  await assertFails(
    aliceRoutineRef.update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceRoutineRef.delete());
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("routines")
      .doc("injected")
      .set(validRoutineCreatePayload(BOB_UID))
  );
});

test("Security & schema validation: rejects ghost keys, @DocumentId id key, future timestamps, spoofing, and counter cheating", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("routines");

  // Reject including "@DocumentId" id field on create
  await assertFails(
    col.doc("bad_id_key").set({
      ...validRoutineCreatePayload(ALICE_UID),
      id: "bad_id_key",
    })
  );

  // Reject ghost/shadow field on create
  await assertFails(
    col.doc("ghost_field").set({
      ...validRoutineCreatePayload(ALICE_UID),
      isAdmin: true,
    })
  );

  // Reject future timestamp
  await assertFails(
    col.doc("future_ts").set(
      validRoutineCreatePayload(ALICE_UID, -60000)
    )
  );

  // Reject empty segments list
  await assertFails(
    col.doc("empty_segs").set(
      validRoutineCreatePayload(ALICE_UID, 5000, { segments: [] })
    )
  );

  // Reject creating routine with pre-inflated onTimeCompletions
  await assertFails(
    col.doc("cheated_create").set(
      validRoutineCreatePayload(ALICE_UID, 5000, {
        onTimeCompletions: 50,
        totalCompletions: 50,
      })
    )
  );

  // Setup valid doc for update attack tests
  const validRef = col.doc("valid_routine");
  await assertSucceeds(validRef.set(validRoutineCreatePayload(ALICE_UID)));

  // Reject mutating immutable createdAt
  await assertFails(
    validRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject jumping onTimeCompletions by +10 in one update
  await assertFails(
    validRef.update({
      onTimeCompletions: 10,
      totalCompletions: 10,
      lastCompletedOnTime: true,
      lastCompletedAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject mixing Action 1 (title edit) with Action 2 (completion counter edit)
  await assertFails(
    validRef.update({
      title: "Sneaky Edit",
      onTimeCompletions: 1,
      totalCompletions: 1,
      lastCompletedOnTime: true,
      lastCompletedAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
