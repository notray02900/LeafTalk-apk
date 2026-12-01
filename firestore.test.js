const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const CHARLIE_UID = "charlie_uid_789";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

test("Unauthenticated users cannot read or write any LeafTalk collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("publicProfiles").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("leafIds").doc("LEAF-829451").get());
  await assertFails(unauthDb.collection("calls").where("participantIds", "array-contains", ALICE_UID).get());
  await assertFails(unauthDb.collection("callHistory").where("userId", "==", ALICE_UID).get());
});

test("User profile creation, atomic LeafTalk ID & username reservation, and PII isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("leafIds").doc("LEAF-829451").set({
      uid: ALICE_UID,
      leafId: "LEAF-829451",
      createdAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("usernames").doc("alice_leaf").set({
      uid: ALICE_UID,
      usernameLower: "alice_leaf",
      leafId: "LEAF-829451",
      createdAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      leafId: "LEAF-829451",
      username: "alice_leaf",
      displayName: "Alice Green",
      avatarUrl: "preset:emerald",
      bio: "SIM-free calling!",
      allowCallsFromAnyone: true,
      notificationsEnabled: true,
      themeMode: "SYSTEM",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("publicProfiles").doc(ALICE_UID).set({
      uid: ALICE_UID,
      leafId: "LEAF-829451",
      username: "alice_leaf",
      usernameLower: "alice_leaf",
      displayName: "Alice Green",
      avatarUrl: "preset:emerald",
      bio: "SIM-free calling!",
      onlineStatus: "ONLINE",
      lastSeenAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob can resolve Alice's LeafTalk ID & public profile, but CANNOT read Alice's private /users doc
  await assertSucceeds(bobDb.collection("leafIds").doc("LEAF-829451").get());
  await assertSucceeds(bobDb.collection("publicProfiles").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("publicProfiles").get());

  // Bob cannot claim Alice's LeafTalk ID or username
  await assertFails(
    bobDb.collection("leafIds").doc("LEAF-829451").set({
      uid: BOB_UID,
      leafId: "LEAF-829451",
      createdAt: now,
    })
  );
  await assertFails(
    bobDb.collection("usernames").doc("alice_leaf").set({
      uid: BOB_UID,
      usernameLower: "alice_leaf",
      leafId: "LEAF-111222",
      createdAt: now,
    })
  );

  // Alice can update displayName/bio/themeMode, but CANNOT mutate leafId or createdAt or inject ghost field
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Updated",
      themeMode: "DARK",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      leafId: "LEAF-999999",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("WebRTC call signaling lifecycle, participant isolation, ICE candidates, and terminal state lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  const created = new Date(Date.now() - 5000);
  const expires = new Date(Date.now() + 60000);
  const callId = "call_abc_123";

  // Alice creates a VIDEO call to Bob
  await assertSucceeds(
    aliceDb.collection("calls").doc(callId).set({
      callerId: ALICE_UID,
      receiverId: BOB_UID,
      participantIds: [ALICE_UID, BOB_UID],
      callerName: "Alice Green",
      callerLeafId: "LEAF-829451",
      callerAvatarUrl: "",
      receiverName: "Bob Woods",
      receiverLeafId: "LEAF-445566",
      receiverAvatarUrl: "",
      callType: "VIDEO",
      status: "RINGING",
      sdpOffer: "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n",
      durationSeconds: 0,
      createdAt: created,
      expiresAt: expires,
      updatedAt: created,
    })
  );

  // Participant-filtered query succeeds for Alice and Bob; unfiltered fails; Charlie cannot read or join
  await assertSucceeds(aliceDb.collection("calls").where("participantIds", "array-contains", ALICE_UID).get());
  await assertSucceeds(bobDb.collection("calls").where("participantIds", "array-contains", BOB_UID).get());
  await assertFails(aliceDb.collection("calls").get());
  await assertFails(charlieDb.collection("calls").doc(callId).get());
  await assertFails(
    charlieDb.collection("calls").doc(callId).update({
      status: "CONNECTED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Caller writes caller ICE candidate; Receiver cannot write to callerCandidates
  await assertSucceeds(
    aliceDb.collection("calls").doc(callId).collection("callerCandidates").doc("cand_1").set({
      participantIds: [ALICE_UID, BOB_UID],
      senderId: ALICE_UID,
      sdpMid: "0",
      sdpMLineIndex: 0,
      candidate: "candidate:1 1 UDP 2122252543 192.168.1.2 54321 typ host",
      createdAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("calls").doc(callId).collection("callerCandidates").doc("cand_spoof").set({
      participantIds: [ALICE_UID, BOB_UID],
      senderId: BOB_UID,
      sdpMid: "0",
      sdpMLineIndex: 0,
      candidate: "candidate:spoof",
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Bob accepts and sends SDP answer + receiver ICE candidate
  await assertSucceeds(
    bobDb.collection("calls").doc(callId).update({
      status: "CONNECTING",
      sdpAnswer: "v=0\r\no=- 456 2 IN IP4 127.0.0.1\r\n",
      acceptedAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    bobDb.collection("calls").doc(callId).collection("receiverCandidates").doc("cand_2").set({
      participantIds: [ALICE_UID, BOB_UID],
      senderId: BOB_UID,
      sdpMid: "0",
      sdpMLineIndex: 0,
      candidate: "candidate:2 1 UDP 2122252543 10.0.0.5 12345 typ host",
      createdAt: new Date(Date.now() - 500),
    })
  );

  // Participant-filtered ICE candidate query succeeds for Bob; Charlie denied on unfiltered or Alice-targeted queries
  await assertSucceeds(
    bobDb.collection("calls").doc(callId).collection("callerCandidates")
      .where("participantIds", "array-contains", BOB_UID).get()
  );
  await assertFails(
    charlieDb.collection("calls").doc(callId).collection("callerCandidates").get()
  );
  await assertFails(
    charlieDb.collection("calls").doc(callId).collection("callerCandidates")
      .where("participantIds", "array-contains", ALICE_UID).get()
  );

  // End call -> terminal state locked against re-opening
  await assertSucceeds(
    aliceDb.collection("calls").doc(callId).update({
      status: "ENDED",
      durationSeconds: 42,
      endedAt: new Date(Date.now() - 200),
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    bobDb.collection("calls").doc(callId).update({
      status: "CONNECTED",
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("Blocked users prevent call initiation and call history is strictly per-user isolated", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  // Bob blocks Alice
  await assertSucceeds(
    bobDb.collection("blockedUsers").doc(`${BOB_UID}_${ALICE_UID}`).set({
      blockerId: BOB_UID,
      blockedId: ALICE_UID,
      blockedDisplayName: "Alice Green",
      blockedLeafId: "LEAF-829451",
      createdAt: now,
    })
  );

  // Alice's call attempt to Bob is rejected by Firestore security rule
  await assertFails(
    aliceDb.collection("calls").doc("blocked_call_1").set({
      callerId: ALICE_UID,
      receiverId: BOB_UID,
      participantIds: [ALICE_UID, BOB_UID],
      callerName: "Alice Green",
      callerLeafId: "LEAF-829451",
      receiverName: "Bob Woods",
      receiverLeafId: "LEAF-445566",
      callType: "VOICE",
      status: "RINGING",
      durationSeconds: 0,
      createdAt: now,
      expiresAt: new Date(Date.now() + 60000),
      updatedAt: now,
    })
  );

  // Alice writes her own callHistory record; Bob cannot read or delete it
  await assertSucceeds(
    aliceDb.collection("callHistory").doc(`${ALICE_UID}_call_1`).set({
      userId: ALICE_UID,
      callId: "call_1",
      otherUserId: BOB_UID,
      otherDisplayName: "Bob Woods",
      otherLeafId: "LEAF-445566",
      direction: "OUTGOING",
      callType: "VOICE",
      outcome: "MISSED",
      duration: 0,
      timestamp: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(aliceDb.collection("callHistory").where("userId", "==", ALICE_UID).get());
  await assertFails(bobDb.collection("callHistory").doc(`${ALICE_UID}_call_1`).get());
  await assertFails(bobDb.collection("callHistory").doc(`${ALICE_UID}_call_1`).delete());
  await assertSucceeds(aliceDb.collection("callHistory").doc(`${ALICE_UID}_call_1`).delete());
});
