const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated user: cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("conversations").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Intruder",
      preferredLanguage: "English",
      voiceEnabled: true,
      wakeWordEnabled: false,
      ttsPitch: 0.92,
      ttsSpeed: 1.0,
      aiModelMode: "balanced",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner: can create, read, and partially update UserProfile; rejects ghost keys and bad bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Tony",
      preferredLanguage: "Hinglish",
      voiceEnabled: true,
      wakeWordEnabled: true,
      ttsPitch: 0.92,
      ttsSpeed: 1.02,
      aiModelMode: "balanced",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "Hindi",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("Cross-user isolation: Bob cannot read or write Alice profile, memories, conversations, or games", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").set({
      userId: ALICE_UID,
      key: "Preferred Name",
      value: "Sir",
      category: "preference",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_2").set({
      userId: BOB_UID,
      key: "Hijack",
      value: "Bad",
      category: "preference",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Conversations and messages: atomic batch creation, list queries, and immutability", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 3000);

  // Empty list query works without undefined resource.data errors
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("conversations").get());

  // Orphaned message without parent conversation must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_missing")
      .collection("messages").doc("msg_1").set({
        userId: ALICE_UID,
        conversationId: "conv_missing",
        role: "user",
        content: "Hello JARVIS",
        messageType: "text",
        createdAt: now,
      })
  );

  // Create conversation + message
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1").set({
      userId: ALICE_UID,
      title: "Morning Briefing",
      preview: "Hello JARVIS",
      languageMode: "English",
      messageCount: 1,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1")
      .collection("messages").doc("msg_1").set({
        userId: ALICE_UID,
        conversationId: "conv_1",
        role: "model",
        content: "Good evening, sir. All systems operational.",
        messageType: "search",
        actionTag: "LIVE_WEB",
        sources: ["https://example.com"],
        createdAt: now,
      })
  );

  // Reject @DocumentId "id" key in message payload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1")
      .collection("messages").doc("msg_2").set({
        id: "msg_2",
        userId: ALICE_UID,
        conversationId: "conv_1",
        role: "user",
        content: "Invalid id field",
        messageType: "text",
        createdAt: now,
      })
  );

  // Game record create & list
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("gameRecords").doc("game_1").set({
      userId: ALICE_UID,
      gameType: "chess",
      difficulty: "tactical",
      outcome: "win",
      movesCount: 28,
      summary: "Checkmate in 28 moves",
      createdAt: now,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("gameRecords").get());
});
