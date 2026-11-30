const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const crypto = require("node:crypto");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const CHARLIE_UID = "charlie_uid_789";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function sha256Hex(str) {
  return crypto.createHash("sha256").update(str).digest("hex");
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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("chats").get());
  await assertFails(unauth.collection("calls").get());
  await assertFails(unauth.collection("deletion_tombstones").get());
});

test("User account is strictly owner-isolated and rejects shadow/spoofed writes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 2000);

  const validUser = {
    userId: ALICE_UID,
    displayName: "Alice",
    phoneNumber: "+15550101001",
    phoneVerified: true,
    email: "alice@gmail.com",
    emailVerified: true,
    activeDeviceId: "dev_alice_1",
    activeDeviceName: "Pixel 9",
    publicKeyBase64: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    readReceiptsEnabled: true,
    showLastSeen: true,
    deletionPolicy: "ON_LOGOUT",
    screenshotAlertDelete: true,
    biometricLockEnabled: false,
    notificationsEnabled: true,
    notificationPreviewEnabled: false,
    createdAt: past,
    updatedAt: past,
  };

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(validUser));

  // Cross-user read/write must fail
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hacked" }));

  // Shadow ghost field must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...validUser,
      isAdmin: true,
    })
  );

  // Valid partial update of device lock succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      activeDeviceId: "dev_alice_2",
      activeDeviceName: "Pixel 10",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Mutating immutable userId or createdAt fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("Directory prevents scraping (list) while allowing exact SHA-256 phone lookup (get)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 2000);
  const aliceHash = sha256Hex("+15550101001");

  await assertSucceeds(
    aliceDb.collection("directory").doc(aliceHash).set({
      userId: ALICE_UID,
      phoneHash: aliceHash,
      displayName: "Alice",
      publicKeyBase64: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      online: true,
      lastSeen: past,
      showLastSeen: true,
      readReceiptsEnabled: true,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Bob can look up Alice by exact hash
  await assertSucceeds(bobDb.collection("directory").doc(aliceHash).get());

  // Bob CANNOT dump the entire directory
  await assertFails(bobDb.collection("directory").get());

  // Alice CAN list her own directory entry
  await assertSucceeds(
    aliceDb.collection("directory").where("userId", "==", ALICE_UID).get()
  );
});

test("Chat threads, E2EE messages, receipt updates, and third-party isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const past = new Date(Date.now() - 3000);
  const chatId = `${ALICE_UID}_${BOB_UID}`;

  const chatPayload = {
    participantUids: [ALICE_UID, BOB_UID],
    uidA: ALICE_UID,
    uidB: BOB_UID,
    uidAName: "Alice",
    uidBName: "Bob",
    uidAPublicKey: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    uidBPublicKey: "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
    lastMessageCiphertext: "ZW5jcnlwdGVkSGk=",
    lastMessageNonce: "bm9uY2UxMjM0NTY=",
    lastMessageSenderId: ALICE_UID,
    lastMessageStatus: "SENT",
    lastMessagePreviewType: "TEXT",
    firstMessagePendingReply: true,
    firstMessageId: "msg_1",
    createdAt: past,
    updatedAt: past,
  };

  await assertSucceeds(aliceDb.collection("chats").doc(chatId).set(chatPayload));

  const msgPayload = {
    chatId,
    senderId: ALICE_UID,
    recipientId: BOB_UID,
    participantUids: [ALICE_UID, BOB_UID],
    messageType: "TEXT",
    ciphertextBase64: "ZW5jcnlwdGVkSGk=",
    nonceBase64: "bm9uY2UxMjM0NTY=",
    status: "SENT",
    greetingFiveSecRule: true,
    deletedForAll: false,
    createdAt: past,
    updatedAt: past,
  };

  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").set(msgPayload)
  );

  // Filtered participant queries succeed for Alice & Bob
  await assertSucceeds(
    bobDb.collection("chats").where("participantUids", "array-contains", BOB_UID).get()
  );
  await assertSucceeds(
    bobDb
      .collection("chats")
      .doc(chatId)
      .collection("messages")
      .where("participantUids", "array-contains", BOB_UID)
      .get()
  );

  // Unfiltered query fails
  await assertFails(bobDb.collection("chats").get());

  // Bob (recipient) can mark DELIVERED -> READ
  await assertSucceeds(
    bobDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").update({
      status: "READ",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Charlie (outsider) cannot read or write chat or message
  await assertFails(charlieDb.collection("chats").doc(chatId).get());
  await assertFails(
    charlieDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").get()
  );
});

test("Deletion tombstones and WebRTC call terminal-state locking", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const past = new Date(Date.now() - 2000);
  const chatId = `${ALICE_UID}_${BOB_UID}`;

  // Alice creates logout deletion tombstone for offline Bob
  await assertSucceeds(
    aliceDb.collection("deletion_tombstones").doc("tomb_1").set({
      senderId: ALICE_UID,
      targetUid: BOB_UID,
      participantUids: [ALICE_UID, BOB_UID],
      chatId,
      reason: "LOGOUT",
      createdAt: past,
    })
  );

  // Bob queries tombstones and deletes once applied
  await assertSucceeds(
    bobDb
      .collection("deletion_tombstones")
      .where("participantUids", "array-contains", BOB_UID)
      .get()
  );
  await assertSucceeds(bobDb.collection("deletion_tombstones").doc("tomb_1").delete());

  // WebRTC call signaling + terminal lock
  await assertSucceeds(
    aliceDb.collection("calls").doc("call_1").set({
      callerId: ALICE_UID,
      calleeId: BOB_UID,
      callerName: "Alice",
      calleeName: "Bob",
      participantUids: [ALICE_UID, BOB_UID],
      callType: "VIDEO",
      requestedQuality: "1000p",
      status: "RINGING",
      offerSdp: "v=0...",
      answerSdp: "",
      qualityWarning: "",
      createdAt: past,
      updatedAt: past,
    })
  );

  // Bob accepts
  await assertSucceeds(
    bobDb.collection("calls").doc("call_1").update({
      status: "ACCEPTED",
      answerSdp: "v=0...",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Alice ends call (terminal state)
  await assertSucceeds(
    aliceDb.collection("calls").doc("call_1").update({
      status: "ENDED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Post-terminal mutation must be rejected
  await assertFails(
    bobDb.collection("calls").doc("call_1").update({
      status: "ACCEPTED",
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Charlie cannot eavesdrop on call
  await assertFails(charlieDb.collection("calls").doc("call_1").get());
});
